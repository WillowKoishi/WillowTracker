package willow.music.tracker.core.sequencer;

import willow.music.tracker.core.synth.Fc14VoiceState;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Load-time compiled flat primitive event timeline enabling zero-allocation,
 * sample-accurate real-time sequencing, drift-free looping, and {@code O(log C)}
 * sparse state-checkpoint long-distance seeking (ADR-003).
 */
public final class CompiledTimeline {

    public static final byte TYPE_NOTE_OFF = 0;
    public static final byte TYPE_NOTE_ON = 1;
    /** Sparse checkpoint stride in events for fast long-distance seeking. */
    public static final int CHECKPOINT_EVENT_STRIDE = 128;

    private final TempoMap.Compiled tempoMap;
    private final int eventCount;
    private final long[] eventFrames;
    private final long[] eventTicks;
    private final int[] trackIndices;
    private final byte[] eventTypes;
    private final int[] noteIds;
    private final int[] midiNotes;
    private final float[] velocities;
    private final String[] instrumentIds;
    private final Fc14VoiceState.PitchChange[][] pitchChanges;

    // Precomputed sparse seek checkpoints (compact CSR-style flattened primitive arrays)
    private final int checkpointCount;
    private final int[] checkpointEventIndices;
    private final int[] cpNoteOffsets; // length = checkpointCount + 1
    private final int[] cpTrack;
    private final int[] cpNoteId;
    private final int[] cpMidi;
    private final float[] cpVel;
    private final long[] cpStartFrame;
    private final int[] cpOrdinal;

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
            String instrumentId,
            Fc14VoiceState.PitchChange[] pitchChanges,
            int seqOrder) {
    }

    private record ActiveNoteSnap(
            int trackIndex,
            int noteId,
            int midiNote,
            float velocity,
            long startFrame,
            int ordinal) {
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
        this.instrumentIds = new String[eventCount];
        this.pitchChanges = new Fc14VoiceState.PitchChange[eventCount][];

        for (int i = 0; i < eventCount; i++) {
            RawEvent e = sorted.get(i);
            this.eventFrames[i] = e.frame;
            this.eventTicks[i] = e.tick;
            this.trackIndices[i] = e.trackIndex;
            this.eventTypes[i] = e.type;
            this.noteIds[i] = e.noteId;
            this.midiNotes[i] = e.midiNote;
            this.velocities[i] = e.velocity;
            this.instrumentIds[i] = e.instrumentId;
            this.pitchChanges[i] = e.pitchChanges;
        }

        // Build sparse seek checkpoints every CHECKPOINT_EVENT_STRIDE events at load time.
        int numCps = (eventCount / CHECKPOINT_EVENT_STRIDE) + 1;
        this.checkpointCount = numCps;
        this.checkpointEventIndices = new int[numCps];
        this.cpNoteOffsets = new int[numCps + 1];

        List<ActiveNoteSnap> active = new ArrayList<>(64);
        List<ActiveNoteSnap> allSnaps = new ArrayList<>(numCps * 16);
        int cpIdx = 0;
        for (int i = 0; i <= eventCount; i++) {
            if (i % CHECKPOINT_EVENT_STRIDE == 0) {
                this.checkpointEventIndices[cpIdx] = i;
                this.cpNoteOffsets[cpIdx] = allSnaps.size();
                allSnaps.addAll(active);
                cpIdx++;
            }
            if (i == eventCount) {
                break;
            }
            byte type = eventTypes[i];
            int trk = trackIndices[i];
            int nid = noteIds[i];
            int midi = midiNotes[i];
            if (type == TYPE_NOTE_ON) {
                active.add(new ActiveNoteSnap(trk, nid, midi, velocities[i], eventFrames[i], i));
            } else {
                for (int j = 0; j < active.size(); j++) {
                    ActiveNoteSnap a = active.get(j);
                    boolean match = (nid > 0)
                            ? (a.trackIndex == trk && a.noteId == nid)
                            : (a.trackIndex == trk && a.midiNote == midi);
                    if (match) {
                        active.remove(j);
                        break;
                    }
                }
            }
        }
        this.cpNoteOffsets[numCps] = allSnaps.size();

        int totalSnaps = allSnaps.size();
        this.cpTrack = new int[totalSnaps];
        this.cpNoteId = new int[totalSnaps];
        this.cpMidi = new int[totalSnaps];
        this.cpVel = new float[totalSnaps];
        this.cpStartFrame = new long[totalSnaps];
        this.cpOrdinal = new int[totalSnaps];
        for (int k = 0; k < totalSnaps; k++) {
            ActiveNoteSnap s = allSnaps.get(k);
            this.cpTrack[k] = s.trackIndex;
            this.cpNoteId[k] = s.noteId;
            this.cpMidi[k] = s.midiNote;
            this.cpVel[k] = s.velocity;
            this.cpStartFrame[k] = s.startFrame;
            this.cpOrdinal[k] = s.ordinal;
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
                            ne.noteId(), ne.midiNote(), ne.velocity(), ne.instrumentId(),
                            compilePitchChanges(ne, compiledTempo, absTick, frame), seqOrder++));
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

    private static Fc14VoiceState.PitchChange[] compilePitchChanges(NoteEvent event,
            TempoMap.Compiled tempo, long tick, long frame) {
        if (event.pitchChanges().isEmpty()) return Fc14VoiceState.NO_PITCH_CHANGES;
        var changes = new Fc14VoiceState.PitchChange[event.pitchChanges().size()];
        for (int i = 0; i < changes.length; i++) {
            NoteEvent.PitchChange change = event.pitchChanges().get(i);
            long at = tempo.tickToFrame(Math.addExact(tick, change.tickOffset())) + event.microtimingFrames();
            changes[i] = new Fc14VoiceState.PitchChange(Math.max(0, at - frame),
                    change.semitones(), change.periodSlide());
        }
        return changes;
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

    /**
     * Returns the index of the latest checkpoint whose event cursor is {@code <= targetEventCursor}.
     */
    public int checkpointIndexForEventCursor(int targetEventCursor) {
        int cp = Math.max(0, targetEventCursor / CHECKPOINT_EVENT_STRIDE);
        return Math.min(checkpointCount - 1, cp);
    }

    public int checkpointCount() {
        return checkpointCount;
    }

    public int checkpointEventIndex(int cpIdx) {
        return checkpointEventIndices[cpIdx];
    }

    public int checkpointNoteStart(int cpIdx) {
        return cpNoteOffsets[cpIdx];
    }

    public int checkpointNoteEnd(int cpIdx) {
        return cpNoteOffsets[cpIdx + 1];
    }

    public int cpTrack(int snapIdx) { return cpTrack[snapIdx]; }
    public int cpNoteId(int snapIdx) { return cpNoteId[snapIdx]; }
    public int cpMidi(int snapIdx) { return cpMidi[snapIdx]; }
    public float cpVel(int snapIdx) { return cpVel[snapIdx]; }
    public long cpStartFrame(int snapIdx) { return cpStartFrame[snapIdx]; }
    public int cpOrdinal(int snapIdx) { return cpOrdinal[snapIdx]; }

    public TempoMap.Compiled tempoMap() { return tempoMap; }
    public int eventCount() { return eventCount; }
    public long eventFrame(int index) { return eventFrames[index]; }
    public long eventTick(int index) { return eventTicks[index]; }
    public int trackIndex(int index) { return trackIndices[index]; }
    public byte eventType(int index) { return eventTypes[index]; }
    public int noteId(int index) { return noteIds[index]; }
    public int midiNote(int index) { return midiNotes[index]; }
    public float velocity(int index) { return velocities[index]; }
    public String instrumentId(int index) { return instrumentIds[index]; }
    public Fc14VoiceState.PitchChange[] pitchChanges(int index) { return pitchChanges[index]; }
    public long songEndFrame() { return songEndFrame; }
    public boolean loopEnabled() { return loopEnabled; }
    public long loopStartTick() { return loopStartTick; }
    public long loopEndTick() { return loopEndTick; }
    public double exactLoopStartFrame() { return exactLoopStartFrame; }
    public double exactLoopEndFrame() { return exactLoopEndFrame; }
    public double exactLoopLengthFrames() { return exactLoopLengthFrames; }
    public long loopStartFrame() { return loopStartFrame; }
    public long loopEndFrame() { return loopEndFrame; }
    public int loopStartEventIndex() { return loopStartEventIndex; }
    public int loopEndEventIndex() { return loopEndEventIndex; }
}
