package willow.music.tracker.io;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Zero-dependency offline Stereo WAV writer (16-bit PCM and 32-bit IEEE Float)
 * for demos, sound-design auditioning, and verification artifacts.
 */
public final class WavWriter {

    private WavWriter() {
    }

    /**
     * Writes planar stereo float buffers as a standard 16-bit PCM stereo WAV file.
     */
    public static void writePcm16(Path outputPath, float[] left, float[] right, int frames, int sampleRate)
            throws IOException {
        validateInputs(left, right, frames, sampleRate);
        if (outputPath.getParent() != null) {
            Files.createDirectories(outputPath.getParent());
        }
        int numChannels = 2;
        int bitsPerSample = 16;
        int blockAlign = numChannels * (bitsPerSample / 8);
        int byteRate = sampleRate * blockAlign;
        int dataSize = frames * blockAlign;
        int riffChunkSize = 36 + dataSize;

        ByteBuffer header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
        header.put(new byte[]{'R', 'I', 'F', 'F'});
        header.putInt(riffChunkSize);
        header.put(new byte[]{'W', 'A', 'V', 'E'});
        header.put(new byte[]{'f', 'm', 't', ' '});
        header.putInt(16); // PCM fmt chunk size
        header.putShort((short) 1); // AudioFormat = PCM
        header.putShort((short) numChannels);
        header.putInt(sampleRate);
        header.putInt(byteRate);
        header.putShort((short) blockAlign);
        header.putShort((short) bitsPerSample);
        header.put(new byte[]{'d', 'a', 't', 'a'});
        header.putInt(dataSize);

        try (OutputStream out = new BufferedOutputStream(Files.newOutputStream(outputPath), 65536)) {
            out.write(header.array());
            byte[] frameBytes = new byte[4];
            for (int i = 0; i < frames; i++) {
                short l = floatToPcm16(left[i]);
                short r = floatToPcm16(right[i]);
                frameBytes[0] = (byte) (l & 0xFF);
                frameBytes[1] = (byte) ((l >>> 8) & 0xFF);
                frameBytes[2] = (byte) (r & 0xFF);
                frameBytes[3] = (byte) ((r >>> 8) & 0xFF);
                out.write(frameBytes);
            }
        }
    }

    /**
     * Writes planar stereo float buffers as a 32-bit IEEE Float stereo WAV file.
     */
    public static void writeFloat32(Path outputPath, float[] left, float[] right, int frames, int sampleRate)
            throws IOException {
        validateInputs(left, right, frames, sampleRate);
        if (outputPath.getParent() != null) {
            Files.createDirectories(outputPath.getParent());
        }
        int numChannels = 2;
        int bitsPerSample = 32;
        int blockAlign = numChannels * (bitsPerSample / 8);
        int byteRate = sampleRate * blockAlign;
        int dataSize = frames * blockAlign;
        int riffChunkSize = 36 + dataSize;

        ByteBuffer header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
        header.put(new byte[]{'R', 'I', 'F', 'F'});
        header.putInt(riffChunkSize);
        header.put(new byte[]{'W', 'A', 'V', 'E'});
        header.put(new byte[]{'f', 'm', 't', ' '});
        header.putInt(16);
        header.putShort((short) 3); // AudioFormat = IEEE float
        header.putShort((short) numChannels);
        header.putInt(sampleRate);
        header.putInt(byteRate);
        header.putShort((short) blockAlign);
        header.putShort((short) bitsPerSample);
        header.put(new byte[]{'d', 'a', 't', 'a'});
        header.putInt(dataSize);

        ByteBuffer sampleBuf = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN);
        try (OutputStream out = new BufferedOutputStream(Files.newOutputStream(outputPath), 65536)) {
            out.write(header.array());
            for (int i = 0; i < frames; i++) {
                sampleBuf.clear();
                sampleBuf.putFloat(Float.isFinite(left[i]) ? left[i] : 0.0f);
                sampleBuf.putFloat(Float.isFinite(right[i]) ? right[i] : 0.0f);
                out.write(sampleBuf.array());
            }
        }
    }

    private static short floatToPcm16(float sample) {
        if (!Float.isFinite(sample)) {
            return 0;
        }
        float clamped = Math.max(-1.0f, Math.min(1.0f, sample));
        int scaled = Math.round(clamped * 32767.0f);
        return (short) Math.max(-32768, Math.min(32767, scaled));
    }

    private static void validateInputs(float[] left, float[] right, int frames, int sampleRate) {
        if (left == null || right == null) {
            throw new IllegalArgumentException("left and right buffers must not be null");
        }
        if (frames < 0 || frames > left.length || frames > right.length) {
            throw new IllegalArgumentException("Invalid frames count: " + frames);
        }
        if (sampleRate < 8_000 || sampleRate > 192_000) {
            throw new IllegalArgumentException("Invalid sampleRate: " + sampleRate);
        }
    }
}
