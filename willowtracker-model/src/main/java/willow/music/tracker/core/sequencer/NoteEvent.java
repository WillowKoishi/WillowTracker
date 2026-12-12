package willow.music.tracker.core.sequencer;

import willow.music.tracker.core.instrument.ParamValidation;

import java.util.List;
import java.util.Objects;

/**
 * Immutable musical note event within a reusable {@link Pattern}.
 */
public record NoteEvent(
        long tickOffset,
        Type type,
        int noteId,
        int midiNote,
        float velocity,
        int microtimingFrames,
        String instrumentId,
        List<PitchChange> pitchChanges) {

    /** Relative tick and FC pitch controls. Period slide uses signed Amiga period units per two ticks. */
    public record PitchChange(long tickOffset, int semitones, int periodSlide) {
        public PitchChange {
            ParamValidation.requireRange("pitch tick", tickOffset, 0L, Long.MAX_VALUE / 4);
            ParamValidation.requireRange("pitch semitones", semitones, -127, 127);
            ParamValidation.requireRange("period slide", periodSlide, -31, 31);
        }
    }

    public static final int MAX_PITCH_CHANGES = 16384;

    public NoteEvent(long tickOffset, Type type, int noteId, int midiNote, float velocity,
                     int microtimingFrames, String instrumentId) {
        this(tickOffset, type, noteId, midiNote, velocity, microtimingFrames, instrumentId, List.of());
    }

    public NoteEvent(long tickOffset, Type type, int noteId, int midiNote, float velocity, int microtimingFrames) {
        this(tickOffset, type, noteId, midiNote, velocity, microtimingFrames, null);
    }

    public enum Type {
        NOTE_OFF(0),
        NOTE_ON(1);

        private final int sortOrder;

        Type(int sortOrder) {
            this.sortOrder = sortOrder;
        }

        public int sortOrder() {
            return sortOrder;
        }
    }

    public NoteEvent {
        ParamValidation.requireRange("tickOffset", tickOffset, 0L, Long.MAX_VALUE / 2);
        Objects.requireNonNull(type, "type");
        ParamValidation.requireRange("noteId", noteId, 0, Integer.MAX_VALUE);
        ParamValidation.requireRange("midiNote", midiNote, 0, 127);
        ParamValidation.requireFiniteInRange("velocity", velocity, 0.0f, 1.0f);
        ParamValidation.requireRange("microtimingFrames", microtimingFrames, -48_000, 48_000);
        if (instrumentId != null && (instrumentId.isBlank() || type != Type.NOTE_ON)) {
            throw new IllegalArgumentException("instrumentId must be nonblank and belong to NOTE_ON");
        }
        pitchChanges = List.copyOf(pitchChanges);
        if (!pitchChanges.isEmpty() && (type != Type.NOTE_ON || pitchChanges.size() > MAX_PITCH_CHANGES)) {
            throw new IllegalArgumentException("Invalid note pitch commands");
        }
        long previous = -1;
        for (PitchChange change : pitchChanges) {
            if (change.tickOffset() <= previous) throw new IllegalArgumentException("Pitch commands must be ordered");
            previous = change.tickOffset();
        }
    }

    public static NoteEvent noteOn(long tickOffset, int midiNote, float velocity) {
        return new NoteEvent(tickOffset, Type.NOTE_ON, 0, midiNote, velocity, 0);
    }

    public static NoteEvent noteOn(long tickOffset, int noteId, int midiNote, float velocity) {
        return new NoteEvent(tickOffset, Type.NOTE_ON, noteId, midiNote, velocity, 0);
    }

    public static NoteEvent noteOn(long tickOffset, int noteId, int midiNote, float velocity, int microtimingFrames) {
        return new NoteEvent(tickOffset, Type.NOTE_ON, noteId, midiNote, velocity, microtimingFrames);
    }

    public static NoteEvent noteOff(long tickOffset, int midiNote) {
        return new NoteEvent(tickOffset, Type.NOTE_OFF, 0, midiNote, 0.0f, 0);
    }

    public static NoteEvent noteOff(long tickOffset, int noteId, int midiNote) {
        return new NoteEvent(tickOffset, Type.NOTE_OFF, noteId, midiNote, 0.0f, 0);
    }

    public static NoteEvent noteOff(long tickOffset, int noteId, int midiNote, int microtimingFrames) {
        return new NoteEvent(tickOffset, Type.NOTE_OFF, noteId, midiNote, 0.0f, microtimingFrames);
    }
}
