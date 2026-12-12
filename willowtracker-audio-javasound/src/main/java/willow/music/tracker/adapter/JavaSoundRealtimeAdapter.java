package willow.music.tracker.adapter;

import willow.music.tracker.api.TrackerPlayer;
import willow.music.tracker.core.diagnostics.TimingStats;

import javax.sound.sampled.*;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;

/**
 * Optional JavaSound host. Core rendering and PCM encoding have one owner; only the output
 * consumer touches the device. DIRECT mode is retained for controlled A/B diagnostics.
 */
public final class JavaSoundRealtimeAdapter implements AutoCloseable {
    public static final int MIN_WRITE_FRAMES = 256;
    public static final int DEFAULT_WRITE_FRAMES = 512;
    public static final double DEFAULT_TARGET_BUFFER_MS = 32.0;
    public enum Mode { DIRECT, BUFFERED }

    public record Settings(int writeFrames, double hardwareBufferMs, int ringCapacityBlocks,
                           int targetFillBlocks, double prefillRatio, Mode mode, boolean timingEnabled) {
        public Settings(int frames, double ms, int capacity, int target, double prefill, Mode mode) {
            this(frames, ms, capacity, target, prefill, mode, true);
        }
        public Settings {
            if (writeFrames < 256 || writeFrames > 2048 || !Double.isFinite(hardwareBufferMs)
                    || hardwareBufferMs < 20 || hardwareBufferMs > 250
                    || ringCapacityBlocks < 2 || ringCapacityBlocks > 128 || Integer.bitCount(ringCapacityBlocks) != 1
                    || targetFillBlocks < 1 || targetFillBlocks > ringCapacityBlocks
                    || !Double.isFinite(prefillRatio) || prefillRatio <= 0 || prefillRatio > 1) {
                throw new IllegalArgumentException("Invalid realtime output settings");
            }
            Objects.requireNonNull(mode, "mode");
        }
        public static Settings defaults(int frames, double ms) {
            return new Settings(Math.max(256, Math.min(2048, frames)), Math.max(20, Math.min(250, ms)),
                    16, 12, .75, Mode.BUFFERED);
        }
    }

    @FunctionalInterface
    interface LineFactory { SourceDataLine create(AudioFormat format) throws LineUnavailableException; }

    private final TrackerPlayer player;
    private final Settings settings;
    private final LineFactory lineFactory;
    private final float[] leftBuf, rightBuf;
    private final byte[] directPcm, silence;
    private volatile SourceDataLine line;
    private Thread producerThread, outputThread;
    private volatile boolean running, inPrefill, closing, intentionalStop, deviceStarted;
    private volatile int openBufferBytes, prefillFramesWritten, consumerOffsetBytes;
    private volatile float minBufferFillPct = 100;
    private volatile int minRingBlocks;
    private volatile long ringUnderflows, lowWaterAlerts, writtenFrames;
    private volatile Throwable failure;
    private long renderedFrames;
    private final AtomicLong unexpectedStops = new AtomicLong();
    private final AtomicLong startEvents = new AtomicLong();
    private final AtomicLong stopEvents = new AtomicLong();
    private PcmRing ring;

    private final TimingStats renderStats = new TimingStats();
    private final TimingStats startupRenderStats = new TimingStats();
    private final TimingStats encodeStats = new TimingStats();
    private final TimingStats writeStats = new TimingStats();
    private final TimingStats cycleStats = new TimingStats();
    private final TimingStats producerWaitStats = new TimingStats();
    private final TimingStats consumerWaitStats = new TimingStats();

    private final LineListener listener = event -> {
        if (event.getType() == LineEvent.Type.START) startEvents.incrementAndGet();
        if (event.getType() == LineEvent.Type.STOP) {
            stopEvents.incrementAndGet();
            if (running && deviceStarted && !intentionalStop) unexpectedStops.incrementAndGet();
        }
    };

    public JavaSoundRealtimeAdapter(TrackerPlayer player, int frames) {
        this(player, frames, DEFAULT_TARGET_BUFFER_MS);
    }
    public JavaSoundRealtimeAdapter(TrackerPlayer player, int frames, double ms) {
        this(player, Settings.defaults(frames, ms));
    }
    public JavaSoundRealtimeAdapter(TrackerPlayer player, Settings settings) {
        this(player, settings, AudioSystem::getSourceDataLine);
    }
    JavaSoundRealtimeAdapter(TrackerPlayer player, Settings settings, LineFactory factory) {
        this.player = Objects.requireNonNull(player);
        this.settings = Objects.requireNonNull(settings);
        lineFactory = Objects.requireNonNull(factory);
        leftBuf = new float[settings.writeFrames()];
        rightBuf = new float[settings.writeFrames()];
        directPcm = new byte[settings.writeFrames() * 4];
        silence = new byte[directPcm.length];
        minRingBlocks = settings.ringCapacityBlocks();
    }

    /** Each adapter is a single playback session; restart with a new instance after close. */
    public synchronized void start() throws LineUnavailableException {
        if (running) return;
        if (outputThread != null) throw new IllegalStateException("Create a new output session after close");
        AudioFormat format = new AudioFormat(player.getSampleRate(), 16, 2, true, false);
        SourceDataLine opened = lineFactory.create(format);
        try {
            int frames = Math.max(settings.writeFrames() * 2,
                    (int) Math.ceil(player.getSampleRate() * settings.hardwareBufferMs() / 1000));
            int blocks = (frames + settings.writeFrames() - 1) / settings.writeFrames();
            opened.open(format, blocks * settings.writeFrames() * 4);
            openBufferBytes = opened.getBufferSize();
            if (openBufferBytes < 4 || openBufferBytes % 4 != 0) throw new IllegalStateException("Invalid device buffer size");
            opened.addLineListener(listener);
            line = opened;
            ring = new PcmRing(settings.ringCapacityBlocks(), settings.writeFrames() * 4);
            inPrefill = true;
            running = true;
            outputThread = new Thread(this::consume, "WillowTracker-Output");
            outputThread.setDaemon(true);
            outputThread.setPriority(Thread.MAX_PRIORITY);
            if (settings.mode() == Mode.BUFFERED) {
                producerThread = new Thread(this::produce, "WillowTracker-DSP");
                producerThread.setDaemon(true);
                producerThread.setPriority(Math.min(Thread.MAX_PRIORITY, Thread.NORM_PRIORITY + 2));
                producerThread.start();
            }
            outputThread.start();
        } catch (RuntimeException | LineUnavailableException ex) {
            running = false;
            opened.close();
            throw ex;
        }
    }

    static int prefillFrames(int bufferBytes, double ratio) {
        int actualFrames = bufferBytes / 4;
        return Math.min(actualFrames, Math.max(1, (int) Math.ceil(actualFrames * ratio)));
    }

    private long budgetNs(int frames) { return frames * 1_000_000_000L / player.getSampleRate(); }

    private void produce() {
        try {
            MacAudioQos.raiseCurrentThread();
            while (running && !closing) {
                byte[] slot = ring.producerBuffer();
                if (slot == null || ring.size() >= settings.targetFillBlocks()) {
                    long t = System.nanoTime();
                    LockSupport.park(this);
                    if (settings.timingEnabled()) producerWaitStats.record(System.nanoTime() - t, 0);
                    continue;
                }
                renderAndEncode(slot, settings.writeFrames());
                if (!running || closing) break;
                ring.publish(slot.length);
                LockSupport.unpark(outputThread);
            }
        } catch (Throwable ex) { fail(ex); }
    }

    private void renderAndEncode(byte[] target, int frames) {
        long t = System.nanoTime();
        player.render(leftBuf, rightBuf, 0, frames);
        long elapsed = System.nanoTime() - t;
        if (settings.timingEnabled()) {
            if (inPrefill) startupRenderStats.record(elapsed, 0);
            else renderStats.record(elapsed, budgetNs(frames));
        }
        t = System.nanoTime();
        int fadeSamples = Math.max(1, (int) (player.getSampleRate() * .006));
        for (int i = 0; i < frames; i++) {
            float gain = Math.min(1f, (renderedFrames + i) / (float) fadeSamples);
            encode(target, i * 4, leftBuf[i] * gain, rightBuf[i] * gain);
        }
        renderedFrames += frames;
        if (settings.timingEnabled()) encodeStats.record(System.nanoTime() - t, 0);
    }

    private void consume() {
        SourceDataLine device = line;
        boolean wasLow = false;
        try {
            MacAudioQos.raiseCurrentThread();
            int remainingPrefill = prefillFrames(openBufferBytes, settings.prefillRatio());
            while (running && !closing && remainingPrefill > 0) {
                if (settings.mode() == Mode.DIRECT) {
                    int n = Math.min(settings.writeFrames(), remainingPrefill);
                    renderAndEncode(directPcm, n);
                    if (!writeFully(device, directPcm, 0, n * 4)) return;
                    prefillFramesWritten += n;
                    remainingPrefill -= n;
                } else {
                    byte[] pcm = awaitPcm(device, true);
                    if (pcm == null) return;
                    int nBytes = Math.min(ring.consumerBytes() - consumerOffsetBytes, remainingPrefill * 4);
                    if (!writeFully(device, pcm, consumerOffsetBytes, nBytes)) return;
                    consumerOffsetBytes += nBytes;
                    prefillFramesWritten += nBytes / 4;
                    remainingPrefill -= nBytes / 4;
                    releaseIfConsumed();
                }
            }
            if (!running || closing) return;
            // Prime the software reservoir too. Starting the device with an empty software queue
            // exposed the first few JIT-heavy renders even though hardware prefill was correct.
            if (settings.mode() == Mode.BUFFERED) {
                while (running && !closing && ring.size() < settings.targetFillBlocks()) {
                    LockSupport.parkNanos(this,100_000L);
                }
                if (!running || closing) return;
            }
            deviceStarted = true;
            device.start();
            inPrefill = false;

            while (running) {
                long cycleStart = System.nanoTime();
                byte[] pcm;
                int offset, length;
                boolean queued = settings.mode() == Mode.BUFFERED;
                if (queued) {
                    pcm = awaitPcm(device, false);
                    if (pcm == null) {
                        if (closing || !running) break;
                        pcm = silence; offset = 0; length = silence.length;
                        ringUnderflows++;
                    } else {
                        offset = consumerOffsetBytes;
                        length = ring.consumerBytes() - offset;
                    }
                } else {
                    if (closing) break;
                    renderAndEncode(directPcm, settings.writeFrames());
                    pcm = directPcm; offset = 0; length = directPcm.length;
                }
                float fill = bufferFill(device);
                minBufferFillPct = Math.min(minBufferFillPct, fill);
                boolean low = fill <= 25;
                if (low && !wasLow) lowWaterAlerts++;
                wasLow = low;

                boolean faded = closing;
                if (faded) fadeOut(pcm, offset, length);
                if (!writeFully(device, pcm, offset, length)) break;
                if (queued && pcm != silence) {
                    consumerOffsetBytes += length;
                    releaseIfConsumed();
                    minRingBlocks = Math.min(minRingBlocks, ring.size());
                }
                if (settings.timingEnabled()) cycleStats.record(System.nanoTime() - cycleStart, budgetNs(length / 4));
                if (faded) {
                    device.drain(); // Host close has a bounded timeout and closes the line to unblock this.
                    break;
                }
            }
        } catch (Throwable ex) {
            if (!intentionalStop) fail(ex);
        } finally {
            inPrefill = false;
            running = false;
            LockSupport.unpark(producerThread);
        }
    }

    /** Empty-queue waiting is distinct from a missed output deadline needing inserted silence. */
    private byte[] awaitPcm(SourceDataLine device, boolean startup) {
        long t = System.nanoTime();
        byte[] pcm;
        while (running && (pcm = ring.consumerBuffer()) == null) {
            if (closing) return null;
            // A temporarily empty ring is a wait, not a reason to insert a whole silence block
            // while the device still holds 10+ ms of valid audio. Reserve only ~1 ms for writing.
            int guardBytes = Math.max(16,player.getSampleRate()/1000) * 4;
            if (!startup && openBufferBytes - device.available() <= guardBytes) {
                if (settings.timingEnabled()) consumerWaitStats.record(System.nanoTime() - t, 0);
                return null;
            }
            LockSupport.parkNanos(this, 100_000L);
        }
        if (settings.timingEnabled()) consumerWaitStats.record(System.nanoTime() - t, 0);
        return running ? ring.consumerBuffer() : null;
    }

    private void releaseIfConsumed() {
        if (consumerOffsetBytes == ring.consumerBytes()) {
            consumerOffsetBytes = 0;
            ring.release();
            LockSupport.unpark(producerThread);
        }
    }

    private boolean writeFully(SourceDataLine device, byte[] pcm, int offset, int bytes) {
        long t = System.nanoTime(), lastProgress = t;
        int sent = 0;
        while (running && sent < bytes) {
            if (!device.isOpen()) return false;
            int n = device.write(pcm, offset + sent, bytes - sent);
            if (n < 0 || n > bytes - sent || n % 4 != 0) throw new IllegalStateException("Invalid PCM write count: " + n);
            if (n == 0) {
                if (System.nanoTime() - lastProgress > 250_000_000L) throw new IllegalStateException("Audio device made no write progress");
                LockSupport.parkNanos(this, 100_000L);
            } else {
                sent += n;
                writtenFrames += n / 4;
                lastProgress = System.nanoTime();
            }
        }
        if (settings.timingEnabled()) writeStats.record(System.nanoTime() - t, 0);
        return sent == bytes;
    }

    private void fadeOut(byte[] pcm, int offset, int bytes) {
        int frames = bytes / 4;
        int fade = Math.min(frames, Math.max(1, (int) (player.getSampleRate() * .008)));
        for (int i = 0; i < frames; i++) {
            int p = offset + i * 4;
            short l = (short) ((pcm[p] & 255) | (pcm[p + 1] << 8));
            short r = (short) ((pcm[p + 2] & 255) | (pcm[p + 3] << 8));
            float gain = i < fade ? 1f - i / (float) Math.max(1, fade - 1) : 0;
            encode(pcm, p, l / 32767f * gain, r / 32767f * gain);
        }
    }

    private static void encode(byte[] target, int p, float left, float right) {
        short l = pcm16(left), r = pcm16(right);
        target[p] = (byte) l; target[p + 1] = (byte) (l >>> 8);
        target[p + 2] = (byte) r; target[p + 3] = (byte) (r >>> 8);
    }
    private static short pcm16(float value) {
        if (!Float.isFinite(value)) return 0;
        return (short) Math.max(-32768, Math.min(32767, Math.round(Math.max(-1, Math.min(1, value)) * 32767f)));
    }

    private void fail(Throwable ex) {
        failure = ex;
        running = false;
        LockSupport.unpark(producerThread);
        LockSupport.unpark(outputThread);
        SourceDataLine device = line;
        if (device != null) device.close();
    }
    private float bufferFill(SourceDataLine device) {
        return Math.max(0, Math.min(100, (openBufferBytes - device.available()) * 100f / Math.max(1, openBufferBytes)));
    }

    public Settings settings() { return settings; }
    public boolean isRunning() { return running; }
    public Throwable failure() { return failure; }
    public boolean isInPrefill() { return inPrefill; }
    public int getWriteFrames() { return settings.writeFrames(); }
    /** Compatibility alias: this counts unexpected JavaSound STOP events, not portable hardware XRUNs. */
    public long getHardwareUnderrunCount() { return getUnexpectedStopCount(); }
    public long getUnexpectedStopCount() { return unexpectedStops.get(); }
    public long getStartEventCount() { return startEvents.get(); }
    public long getStopEventCount() { return stopEvents.get(); }
    public long getRingUnderflowCount() { return ringUnderflows; }
    public long getLowWaterAlertCount() { return lowWaterAlerts; }
    public int getPrefillFrames() { return prefillFramesWritten; }
    public long getWrittenFrames() { return writtenFrames; }
    public int getRingFillBlocks() { return ring == null ? 0 : ring.size(); }
    public int getMinRingFillBlocks() { return minRingBlocks; }
    public float getMinBufferFillPercent() { return minBufferFillPct; }
    public float getBufferFillPercent() {
        SourceDataLine device = line;
        return device != null && device.isOpen() ? bufferFill(device) : 0;
    }
    public float getBufferCapacityMs() {
        return openBufferBytes > 0 ? openBufferBytes * 250f / player.getSampleRate() : (float) settings.hardwareBufferMs();
    }
    public float getRingLatencyMs() {
        int frames = getRingFillBlocks() * settings.writeFrames() - consumerOffsetBytes / 4;
        return Math.max(0, frames) * 1000f / player.getSampleRate();
    }
    /** Queued JavaSound + software PCM time; OS/mixer/DAC latency requires physical loopback measurement. */
    public float getQueuedLatencyMs() {
        return getRingLatencyMs() + getBufferCapacityMs() * getBufferFillPercent() / 100;
    }
    public TimingStats renderStats() { return renderStats; }
    public TimingStats startupRenderStats() { return startupRenderStats; }
    public TimingStats encodeStats() { return encodeStats; }
    public TimingStats writeStats() { return writeStats; }
    public TimingStats cycleStats() { return cycleStats; }
    public TimingStats producerWaitStats() { return producerWaitStats; }
    public TimingStats consumerWaitStats() { return consumerWaitStats; }

    @Override public synchronized void close() {
        intentionalStop = true;
        closing = true;
        LockSupport.unpark(producerThread);
        LockSupport.unpark(outputThread);
        join(outputThread, (long) getBufferCapacityMs() + 100L);
        running = false;
        SourceDataLine device = line;
        if (device != null) {
            device.stop();
            device.flush();
            device.close(); // Releases a blocked write/drain before joining either worker.
        }
        LockSupport.unpark(producerThread);
        LockSupport.unpark(outputThread);
        join(outputThread, 1000);
        join(producerThread, 1000);
        if ((outputThread != null && outputThread.isAlive()) || (producerThread != null && producerThread.isAlive())) {
            throw new IllegalStateException("Audio worker did not terminate; renderer ownership cannot be transferred");
        }
        if (device != null) device.removeLineListener(listener);
        line = null;
    }
    private static void join(Thread thread, long timeoutMs) {
        if (thread == null || thread == Thread.currentThread()) return;
        boolean interrupted = false;
        long deadline = System.nanoTime() + timeoutMs * 1_000_000L;
        while (thread.isAlive()) {
            long remaining = deadline - System.nanoTime();
            if (remaining <= 0) break;
            try { thread.join(Math.max(1, remaining / 1_000_000L)); }
            catch (InterruptedException ex) { interrupted = true; }
        }
        if (interrupted) Thread.currentThread().interrupt();
    }
}
