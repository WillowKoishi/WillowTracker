package willow.music.tracker.codec;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Reads FC14's sequence, scripts and original signed 8-bit waveforms. */
public final class Fc14Reader {
    private Fc14Reader() { }

    public record Channel(int pattern, int noteTranspose, int instrumentTranspose) { }
    public record Order(List<Channel> channels, int speed) {
        public Order { channels = List.copyOf(channels); }
    }
    public record Sample(byte[] pcm, int loopStart, int loopLength) {
        public Sample { pcm = pcm.clone(); }
        @Override public byte[] pcm() { return pcm.clone(); }
    }
    public record Module(List<Order> orders, byte[] patterns, byte[] frequencyScripts,
                         byte[] volumeScripts, List<Sample> samples, List<Sample> waveforms) {
        public Module {
            orders = List.copyOf(orders);
            patterns = patterns.clone();
            frequencyScripts = frequencyScripts.clone();
            volumeScripts = volumeScripts.clone();
            samples = List.copyOf(samples);
            waveforms = List.copyOf(waveforms);
        }
        @Override public byte[] patterns() { return patterns.clone(); }
        @Override public byte[] frequencyScripts() { return frequencyScripts.clone(); }
        @Override public byte[] volumeScripts() { return volumeScripts.clone(); }
    }

    public static Module read(byte[] data) {
        if (data == null || data.length < 180 || data[0] != 'F' || data[1] != 'C'
                || data[2] != '1' || data[3] != '4') throw new IllegalArgumentException("Not an FC14 module");
        int sequenceLength = u32(data, 4), patternOffset = u32(data, 8), patternLength = u32(data, 12);
        int frequencyOffset = u32(data, 16), frequencyLength = u32(data, 20);
        int volumeOffset = u32(data, 24), volumeLength = u32(data, 28);
        int sampleOffset = u32(data, 32), waveformOffset = u32(data, 36);
        if (sequenceLength < 13 || sequenceLength / 13 > 256 || sequenceLength % 13 > 1
                || patternLength == 0 || patternLength % 64 != 0 || patternLength > 16384
                || frequencyLength == 0 || frequencyLength % 64 != 0 || frequencyLength > 16384
                || volumeLength == 0 || volumeLength % 64 != 0 || volumeLength > 16384)
            throw new IllegalArgumentException("Invalid FC14 section size");
        check(data, 180, sequenceLength);
        check(data, patternOffset, patternLength);
        check(data, frequencyOffset, frequencyLength);
        check(data, volumeOffset, volumeLength);
        List<Order> orders = new ArrayList<>();
        for (int i = 0; i < sequenceLength / 13; i++) {
            int pos = 180 + i * 13;
            List<Channel> channels = new ArrayList<>(4);
            for (int c = 0; c < 4; c++) {
                int p = pos + c * 3;
                int pattern = data[p] & 255;
                if (pattern >= patternLength / 64) throw new IllegalArgumentException("FC14 pattern index out of range");
                channels.add(new Channel(pattern, data[p + 1], data[p + 2]));
            }
            orders.add(new Order(channels, data[pos + 12] & 255));
        }
        List<Sample> samples = new ArrayList<>(10);
        int pos = sampleOffset;
        for (int i = 0; i < 10; i++) {
            int p = 40 + i * 6, words = u16(data, p), loopStart = u16(data, p + 2), loopLength = u16(data, p + 4) * 2;
            int length = words == 0 ? 0 : words * 2 + 2;
            check(data, pos, length);
            if (length >= 4 && data[pos] == 'S' && data[pos + 1] == 'S' && data[pos + 2] == 'M' && data[pos + 3] == 'P')
                throw new IllegalArgumentException("FC14 SSMP multisamples are not supported yet");
            samples.add(new Sample(Arrays.copyOfRange(data, pos, pos + length), loopStart, loopLength));
            pos += length;
        }
        List<Sample> waves = new ArrayList<>(80);
        pos = waveformOffset;
        for (int i = 0; i < 80; i++) {
            int length = (data[100 + i] & 255) * 2;
            check(data, pos, length);
            waves.add(new Sample(Arrays.copyOfRange(data, pos, pos + length), 0, length));
            pos += length;
        }
        return new Module(orders, Arrays.copyOfRange(data, patternOffset, patternOffset + patternLength),
                Arrays.copyOfRange(data, frequencyOffset, frequencyOffset + frequencyLength),
                Arrays.copyOfRange(data, volumeOffset, volumeOffset + volumeLength), samples, waves);
    }
    private static int u16(byte[] b, int p) { return (b[p] & 255) << 8 | b[p + 1] & 255; }
    private static int u32(byte[] b, int p) {
        long n = ((long) (b[p] & 255) << 24) | ((long) (b[p + 1] & 255) << 16) | ((long) (b[p + 2] & 255) << 8) | (b[p + 3] & 255L);
        if (n > Integer.MAX_VALUE) throw new IllegalArgumentException("FC14 offset too large");
        return (int) n;
    }
    private static void check(byte[] b, int p, int len) {
        if (p < 0 || len < 0 || p > b.length || len > b.length - p) throw new IllegalArgumentException("Truncated FC14 section");
    }
}
