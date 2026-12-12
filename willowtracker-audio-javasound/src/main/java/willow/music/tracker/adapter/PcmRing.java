package willow.music.tracker.adapter;

import java.util.concurrent.atomic.AtomicLong;

/** Independent SPSC PCM queue. A consumer holds its slot until every byte has been written. */
public final class PcmRing {
    private final byte[][] slots;
    private final int[] lengths;
    private final int mask;
    private final AtomicLong written = new AtomicLong();
    private final AtomicLong read = new AtomicLong();

    public PcmRing(int capacityBlocks, int bytesPerBlock) {
        if (capacityBlocks < 2 || Integer.bitCount(capacityBlocks) != 1 || bytesPerBlock < 4 || bytesPerBlock % 4 != 0) {
            throw new IllegalArgumentException("power-of-two capacity and whole stereo PCM16 frames required");
        }
        slots = new byte[capacityBlocks][bytesPerBlock];
        lengths = new int[capacityBlocks];
        mask = capacityBlocks - 1;
    }

    public byte[] producerBuffer() {
        long w = written.get();
        return w - read.getAcquire() >= slots.length ? null : slots[(int) (w & mask)];
    }

    public void publish(int bytes) {
        long w = written.get();
        if (bytes <= 0 || bytes > slots[0].length || bytes % 4 != 0 || w - read.getAcquire() >= slots.length) {
            throw new IllegalStateException("invalid PCM publication");
        }
        lengths[(int) (w & mask)] = bytes;
        written.setRelease(w + 1);
    }

    public byte[] consumerBuffer() {
        long r = read.get();
        return r >= written.getAcquire() ? null : slots[(int) (r & mask)];
    }

    public int consumerBytes() { return lengths[(int) (read.get() & mask)]; }

    public void release() {
        long r = read.get();
        if (r >= written.getAcquire()) throw new IllegalStateException("empty PCM release");
        read.setRelease(r + 1);
    }

    public int size() {
        long r = read.getAcquire();
        long w = written.getAcquire();
        return (int) Math.max(0, Math.min(slots.length, w - r));
    }
    public int capacity() { return slots.length; }
    public long readPosition() { return read.getAcquire(); }
    public long writePosition() { return written.getAcquire(); }
}
