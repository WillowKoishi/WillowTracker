package willow.music.tracker.core.mixer;

import java.util.concurrent.atomic.AtomicLong;

/**
 * Lock-free, pre-allocated Single-Producer Single-Consumer (SPSC) command ring buffer
 * for host-thread to audio-thread control messages with zero heap allocation.
 */
public final class CommandQueue {

    public static final byte CMD_SET_BUS_GAIN = 1;
    public static final byte CMD_PLAY = 2;
    public static final byte CMD_PAUSE = 3;
    public static final byte CMD_STOP = 4;
    public static final byte CMD_SEEK_TICK = 5;

    public interface Consumer {
        void onCommand(byte type, int intArg, long longArg, float floatArg1, float floatArg2);
    }

    private final int mask;
    private final byte[] types;
    private final int[] intArgs;
    private final long[] longArgs;
    private final float[] floatArgs1;
    private final float[] floatArgs2;

    private final AtomicLong writeIndex = new AtomicLong(0L);
    private final AtomicLong readIndex = new AtomicLong(0L);

    public CommandQueue(int capacityPowerOfTwo) {
        if (capacityPowerOfTwo < 16 || (capacityPowerOfTwo & (capacityPowerOfTwo - 1)) != 0) {
            throw new IllegalArgumentException("Capacity must be a power of two >= 16, got: " + capacityPowerOfTwo);
        }
        this.mask = capacityPowerOfTwo - 1;
        this.types = new byte[capacityPowerOfTwo];
        this.intArgs = new int[capacityPowerOfTwo];
        this.longArgs = new long[capacityPowerOfTwo];
        this.floatArgs1 = new float[capacityPowerOfTwo];
        this.floatArgs2 = new float[capacityPowerOfTwo];
    }

    public boolean offer(byte type, int intArg, long longArg, float floatArg1, float floatArg2) {
        long w = writeIndex.get();
        long r = readIndex.getAcquire();
        if (w - r > mask) {
            return false; // Queue full; never block audio or allocate.
        }
        int slot = (int) (w & mask);
        types[slot] = type;
        intArgs[slot] = intArg;
        longArgs[slot] = longArg;
        floatArgs1[slot] = floatArg1;
        floatArgs2[slot] = floatArg2;
        writeIndex.setRelease(w + 1L);
        return true;
    }

    public int drain(Consumer consumer) {
        long r = readIndex.get();
        long w = writeIndex.getAcquire();
        int drained = 0;
        while (r < w) {
            int slot = (int) (r & mask);
            consumer.onCommand(types[slot], intArgs[slot], longArgs[slot], floatArgs1[slot], floatArgs2[slot]);
            r++;
            drained++;
        }
        if (drained > 0) {
            readIndex.setRelease(r);
        }
        return drained;
    }
}
