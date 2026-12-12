package willow.music.tracker.core.sequencer;

import willow.music.tracker.core.instrument.ParamValidation;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Reusable immutable pattern of sparse {@link NoteEvent}s referenced by arrangement entries.
 */
public final class Pattern {

    private static final Comparator<NoteEvent> EVENT_ORDER = Comparator
            .comparingLong(NoteEvent::tickOffset)
            .thenComparingInt(NoteEvent::microtimingFrames)
            .thenComparingInt(e -> e.type().sortOrder())
            .thenComparingInt(NoteEvent::midiNote)
            .thenComparingInt(NoteEvent::noteId);

    private final String id;
    private final String name;
    private final long lengthTicks;
    private final List<NoteEvent> events;

    private Pattern(String id, String name, long lengthTicks, List<NoteEvent> events) {
        this.id = ParamValidation.requireNonBlank("id", id);
        this.name = ParamValidation.requireNonBlank("name", name);
        this.lengthTicks = ParamValidation.requireRange("lengthTicks", lengthTicks, 1L, Long.MAX_VALUE / 4);
        List<NoteEvent> copy = new ArrayList<>(events);
        for (NoteEvent event : copy) {
            if (event.tickOffset() > lengthTicks) {
                throw new IllegalArgumentException(
                        "Event tickOffset " + event.tickOffset() + " exceeds pattern lengthTicks " + lengthTicks);
            }
        }
        copy.sort(EVENT_ORDER);
        this.events = List.copyOf(copy);
    }

    public static Builder builder(String id, long lengthTicks) {
        return new Builder(id, lengthTicks);
    }

    public String id() {
        return id;
    }

    public String name() {
        return name;
    }

    public long lengthTicks() {
        return lengthTicks;
    }

    public List<NoteEvent> events() {
        return events;
    }

    public static final class Builder {
        private final String id;
        private String name;
        private final long lengthTicks;
        private final List<NoteEvent> events = new ArrayList<>();

        private Builder(String id, long lengthTicks) {
            this.id = id;
            this.name = id;
            this.lengthTicks = lengthTicks;
        }

        public Builder name(String name) {
            this.name = name;
            return this;
        }

        public Builder addEvent(NoteEvent event) {
            this.events.add(event);
            return this;
        }

        /**
         * Convenience helper adding both NOTE_ON at {@code startTick} and NOTE_OFF at {@code startTick + durationTicks}.
         */
        public Builder addNote(long startTick, long durationTicks, int midiNote, float velocity) {
            return addNote(startTick, durationTicks, 0, midiNote, velocity);
        }

        public Builder addNote(long startTick, long durationTicks, int noteId, int midiNote, float velocity) {
            ParamValidation.requireRange("durationTicks", durationTicks, 1L, lengthTicks);
            long endTick = Math.min(lengthTicks, startTick + durationTicks);
            events.add(NoteEvent.noteOn(startTick, noteId, midiNote, velocity));
            events.add(NoteEvent.noteOff(endTick, noteId, midiNote));
            return this;
        }

        public Pattern build() {
            return new Pattern(id, name, lengthTicks, events);
        }
    }
}
