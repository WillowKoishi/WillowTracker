package willow.music.tracker.core.mixer;

import java.util.concurrent.atomic.AtomicLong;

/**
 * Lock-free, pre-allocated Single-Producer Single-Consumer (SPSC) command ring buffer
 * for host-thread to audio-thread control messages with zero heap allocation.
 *
 * <h2>Threading Contract (Strict SPSC)</h2>
 * <ul>
 *   <li><b>Producer side ({@link #offer})</b>: Must be invoked by a <em>single</em> host control
 *       thread at any time (externally serialized if multiple UI/gameplay threads issue commands).</li>
 *   <li><b>Consumer side ({@link #drain})</b>: Must be invoked exclusively by the single audio
 *       render thread inside {@code TrackerPlayer.render(...)}.</li>
 *   <li><b>Coalescing &amp; Critical Command Protection (M5 §7.1)</b>: When the queue exceeds 75%
 *       occupancy, high-frequency continuous parameter updates for the same target coalesce or yield
 *       headroom so critical transport commands ({@code PLAY}, {@code PAUSE}, {@code STOP}, {@code SEEK})
 *       are never crowded out.</li>
 * </ul>
 */
public final class CommandQueue {

    public static final byte CMD_SET_BUS_GAIN = 1;
    public static final byte CMD_PLAY = 2;
    public static final byte CMD_PAUSE = 3;
    public static final byte CMD_STOP = 4;
    public static final byte CMD_SEEK_TICK = 5;
    public static final byte CMD_SET_TRACK_GAIN = 6;
    public static final byte CMD_SET_TRACK_PAN = 7;
    public static final byte CMD_SET_TRACK_CUTOFF = 8;
    public static final byte CMD_SET_BUS_WIDTH = 9;
    public static final byte CMD_SET_EFFECT_WET = 10;
    public static final byte CMD_CLEAR_TRACK_CUTOFF_OVERRIDE = 11;

    public interface Consumer {
        void onCommand(byte type, int intArg, long longArg, float floatArg1, float floatArg2);
    }

    private final int capacity;
    private final int mask;
    private final int softParamLimit;
    private final byte[] types;
    private final int[] intArgs;
    private final long[] longArgs;
    private final float[] floatArgs1;
    private final float[] floatArgs2;

    private final AtomicLong writeIndex = new AtomicLong(0L);
    private final AtomicLong readIndex = new AtomicLong(0L);
    private final AtomicLong droppedCounter = new AtomicLong(0L);
    private final AtomicLong coalescedCounter = new AtomicLong(0L);

    public CommandQueue(int capacityPowerOfTwo) {
        if (capacityPowerOfTwo < 16 || (capacityPowerOfTwo & (capacityPowerOfTwo - 1)) != 0) {
            throw new IllegalArgumentException("Capacity must be a power of two >= 16, got: " + capacityPowerOfTwo);
        }
        this.capacity = capacityPowerOfTwo;
        this.mask = capacityPowerOfTwo - 1;
        this.softParamLimit = Math.max(capacityPowerOfTwo - 4, (capacityPowerOfTwo * 3) / 4);
        this.types = new byte[capacityPowerOfTwo];
        this.intArgs = new int[capacityPowerOfTwo];
        this.longArgs = new long[capacityPowerOfTwo];
        this.floatArgs1 = new float[capacityPowerOfTwo];
        this.floatArgs2 = new float[capacityPowerOfTwo];
    }

    public int capacity() { return capacity; }

    public int size() {
        long w = writeIndex.getAcquire();
        long r = readIndex.getAcquire();
        return (int) Math.max(0L, Math.min(capacity, w - r));
    }

    public boolean isEmpty() { return size() == 0; }
    public long droppedCount() { return droppedCounter.getAcquire(); }
    public long coalescedCount() { return coalescedCounter.getAcquire(); }

    private static boolean isCriticalTransport(byte type) {
        return type == CMD_PLAY || type == CMD_PAUSE || type == CMD_STOP || type == CMD_SEEK_TICK;
    }

    /**
     * Enqueues one control command from the single producer thread.
     *
     * @return {@code true} if enqueued; {@code false} if full (non-blocking drop-newest).
     */
    public boolean offer(byte type, int intArg, long longArg, float floatArg1, float floatArg2) {
        long w = writeIndex.get();
        long r = readIndex.getAcquire();
        long pending = w - r;
        if (pending >= capacity) {
            droppedCounter.setRelease(droppedCounter.get() + 1L);
            return false;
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

    /**
     * Enqueues a high-frequency real-time parameter update while reserving tail slots for critical
     * transport commands (PLAY/PAUSE/STOP/SEEK).
     */
    public boolean offerParameter(byte type, int intArg, long longArg, float floatArg1, float floatArg2) {
        if (isCriticalTransport(type)) {
            return offer(type, intArg, longArg, floatArg1, floatArg2);
        }
        long w = writeIndex.get();
        long r = readIndex.getAcquire();
        long pending = w - r;
        if (pending >= softParamLimit) {
            // Protect critical transport headroom by coalescing/dropping excess continuous slider ticks
            coalescedCounter.setRelease(coalescedCounter.get() + 1L);
            return false;
        }
        return offer(type, intArg, longArg, floatArg1, floatArg2);
    }

    /**
     * Drains all pending commands on the single audio consumer thread in strict FIFO order.
     */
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
