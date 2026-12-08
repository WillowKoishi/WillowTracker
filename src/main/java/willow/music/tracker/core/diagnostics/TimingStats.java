package willow.music.tracker.core.diagnostics;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.Arrays;

/** Single-writer, fixed-memory timing recorder. Sorting and allocation happen only in snapshot(). */
public final class TimingStats {
    private static final VarHandle ELEMENT = MethodHandles.arrayElementVarHandle(long[].class);
    private final long[] samples;
    private final long[] snapshotScratch;
    private final int mask;
    private volatile long count;
    private volatile long maxNs;
    private volatile long lastNs;
    private volatile long deadlineMisses;

    public TimingStats() { this(8192); }

    public TimingStats(int capacity) {
        if (capacity < 2 || Integer.bitCount(capacity) != 1) throw new IllegalArgumentException("power-of-two capacity required");
        samples = new long[capacity];
        snapshotScratch = new long[capacity];
        mask = capacity - 1;
    }

    /** Audio-thread operation: no allocation, sorting, locks or I/O. One writer per recorder. */
    public void record(long ns, long budgetNs) {
        long n = count;
        long value = Math.max(0L, ns);
        ELEMENT.setRelease(samples, (int) (n & mask), value);
        lastNs = value;
        if (value > maxNs) maxNs = value;
        if (budgetNs > 0L && value > budgetNs) deadlineMisses++;
        count = n + 1L;
    }

    public long lastNs() { return lastNs; }
    public long maxNs() { return maxNs; }
    public long count() { return count; }
    public long deadlineMisses() { return deadlineMisses; }

    /** Approximate rolling-window percentiles; run on UI/report thread, never in render(). */
    public synchronized Snapshot snapshot() {
        long end = count;
        int n = (int) Math.min(end, samples.length);
        long[] copy = snapshotScratch;
        for (int i = 0; i < n; i++) copy[i] = (long) ELEMENT.getAcquire(samples, (int) ((end - n + i) & mask));
        Arrays.sort(copy,0,n);
        return new Snapshot(end, percentile(copy,n,.50), percentile(copy,n,.95), percentile(copy,n,.99), maxNs, deadlineMisses, n);
    }

    private static long percentile(long[] data, int size, double q) {
        return size == 0 ? 0L : data[Math.max(0, (int) Math.ceil(size * q) - 1)];
    }

    public record Snapshot(long count, long p50Ns, long p95Ns, long p99Ns, long maxNs, long deadlineMisses, int windowSamples) { }
}
