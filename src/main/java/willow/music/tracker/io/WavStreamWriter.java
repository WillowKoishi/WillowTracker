package willow.music.tracker.io;

import java.io.*;
import java.nio.*;
import java.nio.file.*;

/** Bounded-memory offline 48/44.1 kHz stereo IEEE float WAV writer. No normalization or clipping. */
public final class WavStreamWriter implements AutoCloseable {
    private final OutputStream output;
    private final ByteBuffer bytes;
    private final long expectedFrames;
    private long writtenFrames;
    public WavStreamWriter(Path path, int sampleRate, long frames, int blockFrames) throws IOException {
        if (sampleRate < 8000 || sampleRate > 192000 || frames < 0 || frames * 8 > 0xffff_ffffL - 36 || blockFrames < 1) {
            throw new IllegalArgumentException("Invalid WAV dimensions");
        }
        Files.createDirectories(path.toAbsolutePath().getParent());
        expectedFrames = frames;
        ByteBuffer header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
        header.putInt(0x46464952).putInt((int) (36 + frames*8)).putInt(0x45564157)
                .putInt(0x20746d66).putInt(16).putShort((short)3).putShort((short)2)
                .putInt(sampleRate).putInt(sampleRate*8).putShort((short)8).putShort((short)32)
                .putInt(0x61746164).putInt((int)(frames*8));
        output = new BufferedOutputStream(Files.newOutputStream(path),65536);
        output.write(header.array());
        bytes = ByteBuffer.allocate(blockFrames*8).order(ByteOrder.LITTLE_ENDIAN);
    }
    public void write(float[] left, float[] right, int frames) throws IOException {
        if (frames < 0 || frames > left.length || frames > right.length || frames*8 > bytes.capacity() || writtenFrames+frames > expectedFrames) {
            throw new IllegalArgumentException("Invalid WAV block");
        }
        bytes.clear();
        for (int i=0;i<frames;i++) {
            if (!Float.isFinite(left[i]) || !Float.isFinite(right[i])) throw new IOException("Non-finite audio sample");
            bytes.putFloat(left[i]).putFloat(right[i]);
        }
        output.write(bytes.array(),0,frames*8);
        writtenFrames += frames;
    }
    public void close() throws IOException {
        output.close();
        if (writtenFrames != expectedFrames) throw new IOException("Incomplete WAV: " + writtenFrames + "/" + expectedFrames + " frames");
    }
}
