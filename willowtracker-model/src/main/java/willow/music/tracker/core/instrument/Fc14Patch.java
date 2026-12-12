package willow.music.tracker.core.instrument;

import java.util.List;
import java.util.Objects;

/** Future Composer 1.4 instrument backed by a shared bank of signed 8-bit waves and scripts. */
public record Fc14Patch(Bank bank, int instrument) {
    public static final int SCRIPT_BYTES = 64;
    public static final int MAX_SCRIPT_BYTES = 256 * SCRIPT_BYTES;
    public static final int WAVE_COUNT = 90;
    public static final int MAX_WAVE_BYTES = 131072;

    public Fc14Patch {
        Objects.requireNonNull(bank);
        ParamValidation.requireRange("FC14 instrument", instrument, 0, bank.instrumentCount() - 1);
    }

    public record Wave(byte[] pcm, int loopStart, int loopLength) {
        public Wave {
            pcm = pcm.clone();
            if (pcm.length > MAX_WAVE_BYTES || loopStart < 0 || loopLength < 0
                    || loopLength == 1 || (loopLength > 0 && (long) loopStart + loopLength > pcm.length)) {
                throw new IllegalArgumentException("Invalid FC14 wave or loop");
            }
        }
        @Override public byte[] pcm() { return pcm.clone(); }
        public int length() { return loops() ? loopStart + loopLength : pcm.length; }
        public boolean loops() { return loopLength > 0; }
        public float sample(int index) { return pcm[index] / 128f; }
    }

    public static final class Bank {
        private final byte[] frequency;
        private final byte[] volume;
        private final List<Wave> waves;

        public Bank(byte[] frequency, byte[] volume, List<Wave> waves) {
            for (byte[] script : new byte[][]{frequency, volume}) {
                if (script.length == 0 || script.length > MAX_SCRIPT_BYTES || script.length % SCRIPT_BYTES != 0) {
                    throw new IllegalArgumentException("Invalid FC14 script section");
                }
            }
            if (waves.size() != WAVE_COUNT) throw new IllegalArgumentException("Invalid FC14 wave count");
            this.frequency = frequency.clone();
            this.volume = volume.clone();
            this.waves = List.copyOf(waves);
        }

        public int instrumentCount() { return volume.length / SCRIPT_BYTES; }
        public byte[] frequencyScripts() { return frequency.clone(); }
        public byte[] volumeScripts() { return volume.clone(); }
        public List<Wave> waves() { return waves; }
        public int frequencyAt(int at, int fallback) {
            return at >= 0 && at < frequency.length ? frequency[at] & 255 : fallback;
        }
        public int volumeAt(int at, int fallback) {
            return at >= 0 && at < volume.length ? volume[at] & 255 : fallback;
        }
        public Wave wave(int index) { return index >= 0 && index < waves.size() ? waves.get(index) : null; }
    }
}
