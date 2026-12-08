package willow.music.tracker.core.sequencer;

import willow.music.tracker.api.EngineConfig;
import willow.music.tracker.core.automation.AutomationCurve;
import willow.music.tracker.core.instrument.InstrumentDef;
import willow.music.tracker.core.instrument.ParamValidation;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable song module combining instruments, buses, tracks, reusable patterns, arrangement, and tempo map.
 */
public final class ModuleData {

    private final String title;
    private final int ppq;
    private final TempoMap tempoMap;
    private final List<BusDef> buses;
    private final List<TrackDef> tracks;
    private final Map<String, InstrumentDef> instruments;
    private final Map<String, Pattern> patterns;
    private final List<ArrangementEntry> arrangement;
    private final List<AutomationCurve> automations;
    private final long lengthTicks;
    private final boolean loopEnabled;
    private final long loopStartTick;
    private final long loopEndTick;
    private final boolean resetOnLoop;

    private ModuleData(Builder builder) {
        this.title = ParamValidation.requireNonBlank("title", builder.title);
        this.ppq = ParamValidation.requireRange("ppq", builder.ppq, 24, 3840);
        this.tempoMap = Objects.requireNonNull(builder.tempoMap, "tempoMap");
        if (builder.buses.isEmpty()) {
            throw new IllegalArgumentException("ModuleData must define at least one bus");
        }
        if (builder.tracks.isEmpty()) {
            throw new IllegalArgumentException("ModuleData must define at least one track");
        }
        this.buses = List.copyOf(builder.buses);
        this.tracks = List.copyOf(builder.tracks);
        this.instruments = Map.copyOf(builder.instruments);
        this.patterns = Map.copyOf(builder.patterns);
        this.arrangement = List.copyOf(builder.arrangement);
        this.automations = List.copyOf(builder.automations);

        for (Pattern pattern : patterns.values()) {
            for (NoteEvent event : pattern.events()) {
                if (event.instrumentId() != null && !instruments.containsKey(event.instrumentId())) {
                    throw new IllegalArgumentException("Unknown note instrument: " + event.instrumentId());
                }
            }
        }

        // Validate bus names & indices uniqueness
        Map<String, Integer> busMap = new LinkedHashMap<>();
        for (int i = 0; i < buses.size(); i++) {
            BusDef bus = buses.get(i);
            if (bus.index() != i) {
                throw new IllegalArgumentException("Bus index must be sequential 0..N-1, expected " + i + " got " + bus.index());
            }
            if (busMap.put(bus.name(), i) != null) {
                throw new IllegalArgumentException("Duplicate bus name: " + bus.name());
            }
        }

        // Validate tracks reference existing buses and instruments
        for (int i = 0; i < tracks.size(); i++) {
            TrackDef track = tracks.get(i);
            if (track.index() != i) {
                throw new IllegalArgumentException("Track index must be sequential 0..N-1, expected " + i + " got " + track.index());
            }
            if (!busMap.containsKey(track.busName())) {
                throw new IllegalArgumentException("Track " + track.name() + " references unknown bus: " + track.busName());
            }
            if (!instruments.containsKey(track.instrumentId())) {
                throw new IllegalArgumentException(
                        "Track " + track.name() + " references unknown instrument: " + track.instrumentId());
            }
        }

        // Validate automation targets
        for (AutomationCurve curve : automations) {
            if (curve.targetType() != AutomationCurve.TargetType.BUS_GAIN && curve.targetType() != AutomationCurve.TargetType.BUS_WIDTH
                    && curve.targetIndex() >= tracks.size()) {
                throw new IllegalArgumentException("Automation references invalid trackIndex: " + curve.targetIndex());
            }
            if ((curve.targetType() == AutomationCurve.TargetType.BUS_GAIN || curve.targetType() == AutomationCurve.TargetType.BUS_WIDTH)
                    && curve.targetIndex() >= buses.size()) {
                throw new IllegalArgumentException("Automation references invalid busIndex: " + curve.targetIndex());
            }
        }

        // Validate arrangement references and compute natural song length
        long maxArrangementEnd = 0L;
        for (ArrangementEntry entry : arrangement) {
            if (entry.trackIndex() >= tracks.size()) {
                throw new IllegalArgumentException("ArrangementEntry references invalid trackIndex: " + entry.trackIndex());
            }
            Pattern pat = patterns.get(entry.patternId());
            if (pat == null) {
                throw new IllegalArgumentException("ArrangementEntry references unknown pattern: " + entry.patternId());
            }
            long entryEnd = entry.startTick() + pat.lengthTicks() * entry.repeatCount();
            if (entryEnd > maxArrangementEnd) {
                maxArrangementEnd = entryEnd;
            }
        }

        this.lengthTicks = builder.lengthTicks > 0 ? builder.lengthTicks : Math.max(1L, maxArrangementEnd);
        this.loopEnabled = builder.loopEnabled;
        this.loopStartTick = builder.loopStartTick;
        this.loopEndTick = builder.loopEndTick > 0 ? builder.loopEndTick : this.lengthTicks;
        this.resetOnLoop = builder.resetOnLoop;

        if (this.loopEnabled) {
            if (this.loopStartTick < 0 || this.loopEndTick <= this.loopStartTick) {
                throw new IllegalArgumentException(
                        "Invalid loop range [" + this.loopStartTick + ", " + this.loopEndTick + ")");
            }
        }
    }

    public static Builder builder(String title) {
        return new Builder(title);
    }

    public String title() {
        return title;
    }

    public int ppq() {
        return ppq;
    }

    public TempoMap tempoMap() {
        return tempoMap;
    }

    public List<BusDef> buses() {
        return buses;
    }

    public List<TrackDef> tracks() {
        return tracks;
    }

    public Map<String, InstrumentDef> instruments() {
        return instruments;
    }

    public Map<String, Pattern> patterns() {
        return patterns;
    }

    public List<ArrangementEntry> arrangement() {
        return arrangement;
    }

    public List<AutomationCurve> automations() {
        return automations;
    }

    public long lengthTicks() {
        return lengthTicks;
    }

    public boolean loopEnabled() {
        return loopEnabled;
    }

    public long loopStartTick() {
        return loopStartTick;
    }

    public long loopEndTick() {
        return loopEndTick;
    }
    public boolean resetOnLoop() { return resetOnLoop; }

    public static final class Builder {
        private final String title;
        private int ppq = EngineConfig.DEFAULT_PPQ;
        private TempoMap tempoMap = TempoMap.constant(120.0);
        private final List<BusDef> buses = new ArrayList<>();
        private final List<TrackDef> tracks = new ArrayList<>();
        private final Map<String, InstrumentDef> instruments = new LinkedHashMap<>();
        private final Map<String, Pattern> patterns = new LinkedHashMap<>();
        private final List<ArrangementEntry> arrangement = new ArrayList<>();
        private final List<AutomationCurve> automations = new ArrayList<>();
        private long lengthTicks = 0L;
        private boolean loopEnabled = false;
        private long loopStartTick = 0L;
        private long loopEndTick = 0L;
        private boolean resetOnLoop;

        private Builder(String title) {
            this.title = title;
        }

        public Builder ppq(int ppq) {
            this.ppq = ppq;
            return this;
        }

        public Builder tempoMap(TempoMap tempoMap) {
            this.tempoMap = tempoMap;
            return this;
        }

        public Builder bpm(double bpm) {
            this.tempoMap = TempoMap.constant(bpm);
            return this;
        }

        public Builder addBus(BusDef bus) {
            this.buses.add(bus);
            return this;
        }

        public Builder addTrack(TrackDef track) {
            this.tracks.add(track);
            return this;
        }

        public Builder addInstrument(InstrumentDef instrument) {
            this.instruments.put(instrument.id(), instrument);
            return this;
        }

        public Builder addPattern(Pattern pattern) {
            this.patterns.put(pattern.id(), pattern);
            return this;
        }

        public Builder addArrangement(ArrangementEntry entry) {
            this.arrangement.add(entry);
            return this;
        }

        public Builder addAutomation(AutomationCurve curve) {
            this.automations.add(Objects.requireNonNull(curve, "curve"));
            return this;
        }

        public Builder lengthTicks(long lengthTicks) {
            this.lengthTicks = lengthTicks;
            return this;
        }

        public Builder loop(long startTick, long endTick) {
            this.loopEnabled = true;
            this.loopStartTick = startTick;
            this.loopEndTick = endTick;
            return this;
        }
        public Builder resetOnLoop(boolean reset) { resetOnLoop=reset;return this; }

        public ModuleData build() {
            return new ModuleData(this);
        }
    }
}
