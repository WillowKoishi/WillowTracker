package willow.music.tracker.codec;

import willow.music.tracker.core.instrument.Fc14Patch;
import willow.music.tracker.core.instrument.InstrumentDef;
import willow.music.tracker.core.sequencer.ArrangementEntry;
import willow.music.tracker.core.sequencer.BusDef;
import willow.music.tracker.core.sequencer.ModuleData;
import willow.music.tracker.core.sequencer.NoteEvent;
import willow.music.tracker.core.sequencer.Pattern;
import willow.music.tracker.core.sequencer.TrackDef;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Imports Future Composer's four physical voices into editable WTK tracks. */
public final class Fc14Importer {
    private static final int CHANNELS = 4;
    private static final int ROWS = 32;
    private static final int TICKS_PER_FC_TICK = 60;
    // At 187.5 BPM and 960 PPQ, one FC tick is 20 ms and four ticks make a grid row.
    private static final double BPM = 187.5;
    private static final float PAN = 0.5903345f; // Equal-power mixer gives the Amiga L/R ratio of 3:1.

    private Fc14Importer() { }

    public static ModuleData importModule(byte[] data, String title) {
        Fc14Reader.Module source = Fc14Reader.read(data);
        List<Fc14Patch.Wave> waves = new ArrayList<>(Fc14Patch.WAVE_COUNT);
        for (Fc14Reader.Sample sample : source.samples()) {
            int length = sample.loopLength() > 2 ? sample.loopLength() : 0;
            waves.add(new Fc14Patch.Wave(sample.pcm(), length == 0 ? 0 : sample.loopStart(), length));
        }
        for (Fc14Reader.Sample wave : source.waveforms()) {
            waves.add(new Fc14Patch.Wave(wave.pcm(), 0, wave.loopLength()));
        }
        Fc14Patch.Bank bank = new Fc14Patch.Bank(source.frequencyScripts(), source.volumeScripts(), waves);
        ModuleData.Builder song = ModuleData.builder(title).ppq(960).bpm(BPM);
        for (int i = 0; i < bank.instrumentCount(); i++) {
            song.addInstrument(InstrumentDef.builder(instrumentId(i))
                    .name(String.format(Locale.ROOT, "FC14 %02X", i))
                    .gain(0.6f).fc14Patch(new Fc14Patch(bank, i)).build());
        }

        byte[] patterns = source.patterns();
        List<Channel> channels = new ArrayList<>(CHANNELS);
        for (int c = 0; c < CHANNELS; c++) channels.add(new Channel());
        long tick = 0;
        int speed = 3;
        for (Fc14Reader.Order order : source.orders()) {
            if (order.speed() != 0) speed = order.speed();
            int rows = rowCount(order, patterns);
            for (int row = 0; row < rows; row++) {
                for (int c = 0; c < CHANNELS; c++) {
                    Fc14Reader.Channel entry = order.channels().get(c);
                    int offset = (entry.pattern() * ROWS + row) * 2;
                    channels.get(c).readRow(patterns, offset, entry, row == 0, tick, bank.instrumentCount());
                }
                tick += (long) speed * TICKS_PER_FC_TICK;
            }
        }
        long length = tick;
        for (int c = 0; c < CHANNELS; c++) {
            String name = "FC14 声部 " + (c + 1);
            String patternId = "fc14_voice_" + (c + 1);
            Channel channel = channels.get(c);
            channel.endNote(length);
            song.addBus(BusDef.of(c, name));
            song.addTrack(new TrackDef(c, name, name, instrumentId(channel.firstInstrument),
                    1f, c == 0 || c == 3 ? -PAN : PAN, 1));
            // Keep each voice's note pairs together so editing a note does not lose its release.
            Pattern.Builder pattern = Pattern.builder(patternId, length).name(name);
            channel.events.forEach(pattern::addEvent);
            song.addPattern(pattern.build());
            song.addArrangement(ArrangementEntry.of(c, patternId, 0));
        }
        return song.lengthTicks(length).loop(0, length).resetOnLoop(true).build();
    }

    private static String instrumentId(int index) { return "fc14_" + index; }
    private static int midi(int fcNote) { return (fcNote + 36) & 127; }

    private static int rowCount(Fc14Reader.Order order, byte[] patterns) {
        int rows = ROWS;
        for (Fc14Reader.Channel channel : order.channels()) {
            int start = channel.pattern() * ROWS * 2;
            for (int row = 0; row < rows; row++) {
                if (patterns[start + row * 2] == 0x49) { rows = Math.max(1, row); break; }
            }
        }
        return rows;
    }

    private static final class Channel {
        final List<NoteEvent> events = new ArrayList<>();
        final List<NoteEvent.PitchChange> changes = new ArrayList<>();
        int noteId, rawNote, transpose, startMidi, currentMidi, instrument, firstInstrument, slide;
        long start;
        boolean held;

        void readRow(byte[] patterns, int offset, Fc14Reader.Channel entry, boolean orderStart,
                     long tick, int instrumentCount) {
            int note = patterns[offset] & 255;
            int command = patterns[offset + 1] & 255;
            if (note > 0 && note != 0x49) {
                endNote(tick);
                int index = (command & 63) + entry.instrumentTranspose();
                if (index < 0 || index >= instrumentCount) {
                    throw new IllegalArgumentException("FC14 note references missing instrument " + index);
                }
                instrument = index;
                if (++noteId == 1) firstInstrument = index;
                start = tick;
                rawNote = note;
                startMidi = currentMidi = midi(rawNote + entry.noteTranspose());
                held = true;
            }
            boolean transposed = held && orderStart && note == 0 && transpose != entry.noteTranspose();
            if (transposed) currentMidi = midi(rawNote + entry.noteTranspose());
            transpose = entry.noteTranspose();
            int previousSlide = slide;
            if ((command & 128) != 0) {
                int value = offset + 3 < patterns.length ? patterns[offset + 3] & 255 : 0;
                slide = value > 31 ? -(value & 31) : value;
            } else if ((command & 64) != 0) {
                slide = 0;
            }
            if (held && (transposed || previousSlide != slide || (start == tick && slide != 0))) {
                changes.add(new NoteEvent.PitchChange(tick - start, currentMidi - startMidi, slide));
            }
        }

        void endNote(long tick) {
            if (!held) return;
            events.add(new NoteEvent(start, NoteEvent.Type.NOTE_ON, noteId, startMidi, 1f, 0,
                    instrumentId(instrument), changes));
            events.add(NoteEvent.noteOff(tick, noteId, startMidi));
            changes.clear();
            held = false;
        }
    }
}
