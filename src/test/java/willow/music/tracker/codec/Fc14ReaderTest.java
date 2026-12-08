package willow.music.tracker.codec;

import org.junit.jupiter.api.Test;
import java.nio.ByteBuffer;
import static org.junit.jupiter.api.Assertions.*;

class Fc14ReaderTest {
    private byte[] module() {
        byte[] b = new byte[385];
        ByteBuffer h = ByteBuffer.wrap(b);
        h.put(new byte[]{'F','C','1','4'}).putInt(13).putInt(193).putInt(64)
                .putInt(257).putInt(64).putInt(321).putInt(64).putInt(385).putInt(385);
        b[181] = -2; b[182] = 5; b[192] = 4;
        b[193] = 12; b[194] = 3;
        b[257] = (byte) 0xe2; b[258] = 10;
        b[326] = 63;
        return b;
    }
    @Test void readsSequenceAndScriptsDefensively() {
        var fc = Fc14Reader.read(module());
        assertEquals(1, fc.orders().size());
        assertEquals(-2, fc.orders().get(0).channels().get(0).noteTranspose());
        assertEquals(5, fc.orders().get(0).channels().get(0).instrumentTranspose());
        assertEquals(4, fc.orders().get(0).speed());
        assertEquals(12, fc.patterns()[0]);
        byte[] copy = fc.frequencyScripts(); copy[0] = 0;
        assertEquals((byte) 0xe2, fc.frequencyScripts()[0]);
        assertEquals(80, fc.waveforms().size());
    }
    @Test void rejectsTruncatedAndInvalidPatterns() {
        byte[] truncated = module();
        assertThrows(IllegalArgumentException.class, () -> Fc14Reader.read(java.util.Arrays.copyOf(truncated, 330)));
        truncated[180] = 1;
        assertThrows(IllegalArgumentException.class, () -> Fc14Reader.read(truncated));
    }
}
