package willow.music.tracker.core.sequencer;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Load-time compiled flat primitive event timeline enabling zero-allocation,
 * sample-accurate real-time sequencing and drift-free looping.
 */
public final class CompiledTimeline {

    public static final byte TYPE_NOTE_OFF = 0;
    public static final byte TYPE_NOTE_ON = 1;

    private final TempoMap.Compiled tempoMap;
    private final int eventCount;
    private final long[] eventFrames;
    private final long[] eventTicks;
    private final int[] trackIndices;
    private final byte[] eventTypes;
    private final int[] noteIds;
    private final int[] midiNotes;
    private final float[] velocities;

    private final long songEndFrame;
    private final boolean loopEnabled;
    private final long loopStartTick;
    private final long loopEndTick;
    private final double exactLoopStartFrame;
    private final double exactLoopEndFrame;
    private final double exactLoopLengthFrames;
    private final long loopStartFrame;
    private final long loopEndFrame;
    private final int loopStartEventIndex;
    private final int loopEndEventIndex;

    private record RawEvent(
            long frame,
            long tick,
            int trackIndex,
            byte type,
            int noteId,
            int midiNote,
            float velocity,
            int seqOrder) {
    }

    private CompiledTimeline(
            TempoMap.Compiled tempoMap,
            List<RawEvent> sorted,
            long songEndFrame,
            boolean loopEnabled,
            long loopStartTick,
            long loopEndTick,
            double exactLoopStartFrame,
            double exactLoopEndFrame) {
        this.tempoMap = tempoMap;
        this.eventCount = sorted.size();
        this.eventFrames = new long[eventCount];
        this.eventTicks = new long[eventCount];
        this.trackIndices = new int[eventCount];
        this.eventTypes = new byte[eventCount];
        this.noteIds = new int[eventCount];
        this.midiNotes = new int[eventCount];
        this.velocities = new float[eventCount];

        for (int i = 0; i < eventCount; i++) {
            RawEvent e = sorted.get(i);
            this.eventFrames[i] = e.frame;
            this.eventTicks[i] = e.tick;
            this.trackIndices[i] = e.trackIndex;
            this.eventTypes[i] = e.type;
            this.noteIds[i] = e.noteId;
            this.midiNotes[i] = e.midiNote;
            this.velocities[i] = e.velocity;
        }

        this.songEndFrame = songEndFrame;
        this.loopEnabled = loopEnabled;
        this.loopStartTick = loopStartTick;
        this.loopEndTick = loopEndTick;
        this.exactLoopStartFrame = exactLoopStartFrame;
        this.exactLoopEndFrame = exactLoopEndFrame;
        this.exactLoopLengthFrames = loopEnabled ? (exactLoopEndFrame - exactLoopStartFrame) : 0.0;
        this.loopStartFrame = Math.round(exactLoopStartFrame);
        this.loopEndFrame = Math.round(exactLoopEndFrame);

        if (loopEnabled) {
            this.loopStartEventIndex = lowerBoundByFrame(this.loopStartFrame);
            this.loopEndEventIndex = lowerBoundByFrame(this.loopEndFrame);
        } else {
            this.loopStartEventIndex = 0;
            this.loopEndEventIndex = eventCount;
        }
    }

    public static CompiledTimeline compile(ModuleData module, int sampleRate) {
        TempoMap.Compiled compiledTempo = module.tempoMap().compile(sampleRate, module.ppq());
        List<RawEvent> raw = new ArrayList<>();
        int seqOrder = 0;

        for (ArrangementEntry entry : module.arrangement()) {
            Pattern pattern = module.patterns().get(entry.patternId());
            long patLen = pattern.lengthTicks();
            for (int rep = 0; rep < entry.repeatCount(); rep++) {
                long baseTick = entry.startTick() + patLen * rep;
                for (NoteEvent ne : pattern.events()) {
                    long absTick = baseTick + ne.tickOffset();
                    long frame = Math.max(0L, compiledTempo.tickToFrame(absTick) + ne.microtimingFrames());
                    byte type = ne.type() == NoteEvent.Type.NOTE_ON ? TYPE_NOTE_ON : TYPE_NOTE_OFF;
                    raw.add(new RawEvent(
                            frame, absTick, entry.trackIndex(), type,
                            ne.noteId(), ne.midiNote(), ne.velocity(), seqOrder++));
                }
            }
        }

        // NOTE_OFF strictly precedes NOTE_ON at the same sample frame for clean retriggering.
        raw.sort(Comparator
                .comparingLong(RawEvent::frame)
                .thenComparingInt(RawEvent::type)
                .thenComparingInt(RawEvent::trackIndex)
                .thenComparingInt(RawEvent::seqOrder));

        long songEndFrame = compiledTempo.tickToFrame(module.lengthTicks());
        double exactLoopStart = module.loopEnabled() ? compiledTempo.tickToExactFrame(module.loopStartTick()) : 0.0;
        double exactLoopEnd = module.loopEnabled() ? compiledTempo.tickToExactFrame(module.loopEndTick()) : 0.0;

        return new CompiledTimeline(
                compiledTempo,
                raw,
                songEndFrame,
                module.loopEnabled(),
                module.loopStartTick(),
                module.loopEndTick(),
                exactLoopStart,
                exactLoopEnd);
    }

    public int lowerBoundByFrame(long targetFrame) {
        int lo = 0;
        int hi = eventCount;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (eventFrames[mid] < targetFrame) {
                lo = mid + 1;
            } else {
                hi = mid;
            }
        }
        return lo;
    }

    public TempoMap.Compiled tempoMap() {
        return tempoMap;
    }

    public int eventCount() {
        return eventCount;
    }

    public long eventFrame(int index) {
        return eventFrames[index];
    }

    public long eventTick(int index) {
        return eventTicks[index];
    }

    public int trackIndex(int index) {
        return trackIndices[index];
    }

    public byte eventType(int index) {
        return eventTypes[index];
    }

    public int noteId(int index) {
        return noteIds[index];
    }

    public int midiNote(int index) {
        return midiNotes[index];
    }

    public float velocity(int index) {
        return velocities[index];
    }

    public long songEndFrame() {
        return songEndFrame;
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

    public double exactLoopStartFrame() {
        return exactLoopStartFrame;
    }

    public double exactLoopEndFrame() {
        return exactLoopEndFrame;
    }

    public double exactLoopLengthFrames() {
        return exactLoopLengthFrames;
    }

    public long loopStartFrame() {
        return loopStartFrame;
    }

    public long loopEndFrame() {
        return loopEndFrame;
    }

    public int loopStartEventIndex() {
        return loopStartEventIndex;
    }

    public int loopEndEventIndex() {
        return loopEndEventIndex;
    }
}
