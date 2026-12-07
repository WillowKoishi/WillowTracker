package willow.music.tracker.io;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

class WavWriterTest {

    @Test
    void writesValidPcm16AndFloat32StereoWavHeaders(@TempDir Path tempDir) throws Exception {
        int frames = 128;
        int sr = 48_000;
        float[] l = new float[frames];
        float[] r = new float[frames];
        for (int i = 0; i < frames; i++) {
            l[i] = (float) Math.sin(2.0 * Math.PI * 440.0 * i / sr) * 0.5f;
            r[i] = -l[i];
        }

        Path pcm16 = tempDir.resolve("test_pcm16.wav");
        WavWriter.writePcm16(pcm16, l, r, frames, sr);
        byte[] bytes16 = Files.readAllBytes(pcm16);
        assertEquals(44 + frames * 4, bytes16.length);
        ByteBuffer bb16 = ByteBuffer.wrap(bytes16).order(ByteOrder.LITTLE_ENDIAN);
        assertEquals('R', bytes16[0]);
        assertEquals('I', bytes16[1]);
        assertEquals('F', bytes16[2]);
        assertEquals('F', bytes16[3]);
        assertEquals(1, bb16.getShort(20)); // PCM
        assertEquals(2, bb16.getShort(22)); // stereo
        assertEquals(sr, bb16.getInt(24));
        assertEquals(16, bb16.getShort(34));

        Path f32 = tempDir.resolve("test_f32.wav");
        WavWriter.writeFloat32(f32, l, r, frames, sr);
        byte[] bytes32 = Files.readAllBytes(f32);
        assertEquals(44 + frames * 8, bytes32.length);
        ByteBuffer bb32 = ByteBuffer.wrap(bytes32).order(ByteOrder.LITTLE_ENDIAN);
        assertEquals(3, bb32.getShort(20)); // IEEE float
        assertEquals(32, bb32.getShort(34));
    }
}
