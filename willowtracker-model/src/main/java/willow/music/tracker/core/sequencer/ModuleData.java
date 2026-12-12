package willow.music.tracker.core.sequencer;

import willow.music.tracker.core.automation.AutomationCurve;
import willow.music.tracker.core.dsp.EffectSpec;
import willow.music.tracker.core.instrument.InstrumentDef;
import willow.music.tracker.core.instrument.ParamValidation;
import willow.music.tracker.core.instrument.SynthType;
import willow.music.tracker.model.ModelDefaults;
import willow.music.tracker.model.ModuleMetadata;
import willow.music.tracker.model.ParameterSpec;
import willow.music.tracker.model.ParameterTarget;
import willow.music.tracker.model.ProceduralAssetSpec;
import willow.music.tracker.model.RenderIntent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Pure immutable song module combining metadata, render intent, procedural assets,
 * instruments, buses, tracks, reusable patterns, arrangement, automation, and tempo map.
 */
public final class ModuleData {

    private final String title;
    private final ModuleMetadata metadata;
    private final RenderIntent renderIntent;
    private final int ppq;
    private final TempoMap tempoMap;
    private final List<BusDef> buses;
    private final List<TrackDef> tracks;
    private final Map<String, InstrumentDef> instruments;
    private final Map<String, ProceduralAssetSpec> proceduralAssets;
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
        this.metadata = builder.metadata != null ? builder.metadata : ModuleMetadata.EMPTY;
        this.renderIntent = builder.renderIntent != null ? builder.renderIntent : RenderIntent.DEFAULT;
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
        this.proceduralAssets = Map.copyOf(builder.proceduralAssets);
        this.patterns = Map.copyOf(builder.patterns);
        this.arrangement = List.copyOf(builder.arrangement);
        this.automations = List.copyOf(builder.automations);

        // Validate sampler procedural asset references
        for (InstrumentDef inst : instruments.values()) {
            if (inst.synthType() == SynthType.SAMPLER && inst.samplerPatch().isProcedural()) {
                String assetId = inst.samplerPatch().proceduralAssetId();
                if (!proceduralAssets.containsKey(assetId)) {
                    throw new IllegalArgumentException(
                            "Instrument " + inst.id() + " references unknown procedural asset: " + assetId);
                }
            }
        }

        for (Pattern pattern : patterns.values()) {
            for (NoteEvent event : pattern.events()) {
                if (event.instrumentId() != null && !instruments.containsKey(event.instrumentId())) {
                    throw new IllegalArgumentException("Unknown note instrument: " + event.instrumentId());
                }
            }
        }

        // Validate bus names, IDs, & indices uniqueness
        Map<String, Integer> busNameMap = new LinkedHashMap<>();
        Map<String, Integer> busIdMap = new LinkedHashMap<>();
        for (int i = 0; i < buses.size(); i++) {
            BusDef bus = buses.get(i);
            if (bus.index() != i) {
                throw new IllegalArgumentException("Bus index must be sequential 0..N-1, expected " + i + " got " + bus.index());
            }
            if (busNameMap.put(bus.name(), i) != null) {
                throw new IllegalArgumentException("Duplicate bus name: " + bus.name());
            }
            if (busIdMap.put(bus.id(), i) != null) {
                throw new IllegalArgumentException("Duplicate bus id: " + bus.id());
            }
        }

        // Validate tracks reference existing buses and instruments, and have unique stable IDs
        Map<String, Integer> trackIdMap = new LinkedHashMap<>();
        for (int i = 0; i < tracks.size(); i++) {
            TrackDef track = tracks.get(i);
            if (track.index() != i) {
                throw new IllegalArgumentException("Track index must be sequential 0..N-1, expected " + i + " got " + track.index());
            }
            if (trackIdMap.put(track.id(), i) != null) {
                throw new IllegalArgumentException("Duplicate track id: " + track.id());
            }
            if (!busNameMap.containsKey(track.busName()) && !busIdMap.containsKey(track.busName())) {
                throw new IllegalArgumentException("Track " + track.name() + " references unknown bus: " + track.busName());
            }
            if (!instruments.containsKey(track.instrumentId())) {
                throw new IllegalArgumentException(
                        "Track " + track.name() + " references unknown instrument: " + track.instrumentId());
            }
        }

        // Validate automation targets (both legacy index-based and M3 stable ID-based)
        for (AutomationCurve curve : automations) {
            if (curve.hasStableTarget()) {
                validateStableAutomationTarget(curve.stableTarget(), trackIdMap, busIdMap, busNameMap);
            } else {
                AutomationCurve.TargetType tt = curve.targetType();
                if (tt == AutomationCurve.TargetType.BUS_GAIN || tt == AutomationCurve.TargetType.BUS_WIDTH) {
                    if (curve.targetIndex() >= buses.size()) {
                        throw new IllegalArgumentException("Automation references invalid busIndex: " + curve.targetIndex());
                    }
                } else if (tt == AutomationCurve.TargetType.EFFECT_WET) {
                    throw new IllegalArgumentException("EFFECT_WET automation requires a stable ParameterTarget");
                } else {
                    if (curve.targetIndex() >= tracks.size()) {
                        throw new IllegalArgumentException("Automation references invalid trackIndex: " + curve.targetIndex());
                    }
                }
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

    private void validateStableAutomationTarget(
            ParameterTarget target,
            Map<String, Integer> trackIdMap,
            Map<String, Integer> busIdMap,
            Map<String, Integer> busNameMap) {
        switch (target.scope()) {
            case TRACK -> {
                if (!trackIdMap.containsKey(target.targetId())) {
                    throw new IllegalArgumentException("Automation references unknown trackId: " + target.targetId());
                }
            }
            case BUS -> {
                if (!busIdMap.containsKey(target.targetId()) && !busNameMap.containsKey(target.targetId())) {
                    throw new IllegalArgumentException("Automation references unknown busId: " + target.targetId());
                }
            }
            case EFFECT -> {
                Integer busIdx = busIdMap.getOrDefault(target.targetId(), busNameMap.get(target.targetId()));
                if (busIdx == null) {
                    throw new IllegalArgumentException("Effect automation references unknown busId: " + target.targetId());
                }
                BusDef bus = buses.get(busIdx);
                boolean found = false;
                for (int i = 0; i < bus.effectSpecs().size(); i++) {
                    EffectSpec fx = bus.effectSpecs().get(i);
                    String effectiveId = fx.id().isEmpty() ? ("fx_" + i) : fx.id();
                    if (effectiveId.equals(target.effectId())) {
                        if (!fx.kind().supportsWetModulation()) {
                            throw new IllegalArgumentException("Effect " + fx.kind() + " does not support wet automation");
                        }
                        found = true;
                        break;
                    }
                }
                if (!found) {
                    throw new IllegalArgumentException("Effect automation references unknown effectId: "
                            + target.effectId() + " on bus " + target.targetId());
                }
            }
            case VOICE, MASTER -> throw new IllegalArgumentException(
                    "Unsupported automation scope: " + target.scope());
        }
    }

    public static Builder builder(String title) {
        return new Builder(title);
    }

    public String title() { return title; }
    public ModuleMetadata metadata() { return metadata; }
    public RenderIntent renderIntent() { return renderIntent; }
    public int ppq() { return ppq; }
    public TempoMap tempoMap() { return tempoMap; }
    public List<BusDef> buses() { return buses; }
    public List<TrackDef> tracks() { return tracks; }
    public Map<String, InstrumentDef> instruments() { return instruments; }
    public Map<String, ProceduralAssetSpec> proceduralAssets() { return proceduralAssets; }
    public Map<String, Pattern> patterns() { return patterns; }
    public List<ArrangementEntry> arrangement() { return arrangement; }
    public List<AutomationCurve> automations() { return automations; }
    public long lengthTicks() { return lengthTicks; }
    public boolean loopEnabled() { return loopEnabled; }
    public long loopStartTick() { return loopStartTick; }
    public long loopEndTick() { return loopEndTick; }
    public boolean resetOnLoop() { return resetOnLoop; }

    public int resolveTrackIndexById(String trackId) {
        for (int i = 0; i < tracks.size(); i++) {
            if (tracks.get(i).id().equals(trackId)) return i;
        }
        return -1;
    }

    public int resolveBusIndexByIdOrName(String busIdOrName) {
        for (int i = 0; i < buses.size(); i++) {
            if (buses.get(i).id().equals(busIdOrName)) return i;
        }
        for (int i = 0; i < buses.size(); i++) {
            if (buses.get(i).name().equals(busIdOrName)) return i;
        }
        return -1;
    }

    public int resolveEffectIndexById(int busIndex, String effectId) {
        if (busIndex < 0 || busIndex >= buses.size()) return -1;
        List<EffectSpec> specs = buses.get(busIndex).effectSpecs();
        for (int i = 0; i < specs.size(); i++) {
            String effectiveId = specs.get(i).id().isEmpty() ? ("fx_" + i) : specs.get(i).id();
            if (effectiveId.equals(effectId)) return i;
        }
        return -1;
    }

    public static final class Builder {
        private final String title;
        private ModuleMetadata metadata = ModuleMetadata.EMPTY;
        private RenderIntent renderIntent = RenderIntent.DEFAULT;
        private int ppq = ModelDefaults.DEFAULT_PPQ;
        private TempoMap tempoMap = TempoMap.constant(120.0);
        private final List<BusDef> buses = new ArrayList<>();
        private final List<TrackDef> tracks = new ArrayList<>();
        private final Map<String, InstrumentDef> instruments = new LinkedHashMap<>();
        private final Map<String, ProceduralAssetSpec> proceduralAssets = new LinkedHashMap<>();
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

        public Builder metadata(ModuleMetadata metadata) {
            this.metadata = metadata;
            return this;
        }

        public Builder renderIntent(RenderIntent renderIntent) {
            this.renderIntent = renderIntent;
            return this;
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

        public Builder addProceduralAsset(ProceduralAssetSpec spec) {
            Objects.requireNonNull(spec, "spec");
            this.proceduralAssets.put(spec.id(), spec);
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

        public Builder resetOnLoop(boolean reset) {
            this.resetOnLoop = reset;
            return this;
        }

        public ModuleData build() {
            return new ModuleData(this);
        }
    }
}
