package willow.music.tracker.adapter;

import willow.music.tracker.api.TrackerPlayer;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.LineEvent;
import javax.sound.sampled.LineListener;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Optional JavaSound real-time playback adapter living outside {@code core/}.
 *
 * <p>Features configurable write block size (256/512/1024 frames), low-latency 40 ms hardware ring
 * buffer by default, dynamic startup prefill scaled to actual device buffer capacity, clean ~8 ms
 * fade-in/fade-out on start and stop, real {@link LineListener} hardware underrun tracking
 * (distinguishing intentional close vs unexpected device STOP), and buffer low-watermark telemetry.
 */
public final class JavaSoundRealtimeAdapter implements AutoCloseable {

    public static final int MIN_WRITE_FRAMES = 256;
    public static final int DEFAULT_WRITE_FRAMES = 512; // ~10.7 ms @ 48 kHz
    public static final double DEFAULT_TARGET_BUFFER_MS = 40.0;

    private final TrackerPlayer player;
    private final int writeFrames;
    private final double targetBufferMs;
    private final float[] leftBuf;
    private final float[] rightBuf;
    private final byte[] pcmBytes;

    private SourceDataLine line;
    private Thread audioThread;
    private volatile boolean running;
    private volatile boolean inPrefill;
    private volatile boolean fadingOut;
    private volatile boolean intentionalStop;
    private volatile int openBufferBytes;
    private volatile float minBufferFillPct = 100.0f;
    private final AtomicLong hardwareUnderrunCount = new AtomicLong(0L);

    private final LineListener lineListener = event -> {
        if (event.getType() == LineEvent.Type.STOP && running && !intentionalStop && !fadingOut) {
            hardwareUnderrunCount.incrementAndGet();
        }
    };

    public JavaSoundRealtimeAdapter(TrackerPlayer player, int blockFrames) {
        this(player, blockFrames, DEFAULT_TARGET_BUFFER_MS);
    }

    public JavaSoundRealtimeAdapter(TrackerPlayer player, int blockFrames, double targetBufferMs) {
        this.player = player;
        this.writeFrames = Math.max(MIN_WRITE_FRAMES, Math.min(2048, blockFrames));
        this.targetBufferMs = Math.max(20.0, Math.min(250.0, targetBufferMs));
        this.leftBuf = new float[this.writeFrames];
        this.rightBuf = new float[this.writeFrames];
        this.pcmBytes = new byte[this.writeFrames * 4]; // 16-bit stereo = 4 bytes/frame
    }

    public synchronized void start() throws LineUnavailableException {
        if (running) {
            return;
        }
        int sr = Math.max(8000, player.getSampleRate());
        AudioFormat format = new AudioFormat(sr, 16, 2, true, false);
        line = AudioSystem.getSourceDataLine(format);

        // Compute target buffer (~40 ms default) aligned cleanly to writeFrames * 4 (at least 2 write blocks)
        int targetFrames = Math.max(writeFrames * 2, (int) Math.round(sr * (targetBufferMs * 0.001)));
        int alignedBlocks = Math.max(2, (targetFrames + writeFrames - 1) / writeFrames);
        int requestedBytes = alignedBlocks * writeFrames * 4;
        line.open(format, requestedBytes);
        this.openBufferBytes = line.getBufferSize();
        this.minBufferFillPct = 100.0f;
        this.hardwareUnderrunCount.set(0L);
        this.intentionalStop = false;
        this.fadingOut = false;
        line.addLineListener(lineListener);

        // Dynamically compute startup prefill blocks (~50% of actual opened hardware buffer, at least 1 block)
        int actualFrames = Math.max(writeFrames, this.openBufferBytes / 4);
        int prefillBlocks = Math.max(1, Math.min(3, Math.max(1, (actualFrames / writeFrames) / 2)));

        this.inPrefill = true;
        try {
            for (int p = 0; p < prefillBlocks; p++) {
                renderAndEncode(p == 0, false);
                line.write(pcmBytes, 0, pcmBytes.length);
            }
        } finally {
            this.inPrefill = false;
        }

        line.start();
        running = true;
        audioThread = new Thread(this::renderLoop, "WillowTracker-JavaSound");
        audioThread.setPriority(Thread.MAX_PRIORITY);
        audioThread.setDaemon(true);
        audioThread.start();
    }

    private void renderLoop() {
        while (running) {
            boolean doFadeOut = this.fadingOut;
            renderAndEncode(false, doFadeOut);
            SourceDataLine activeLine = this.line;
            if ((!running && !doFadeOut) || activeLine == null) {
                break;
            }
            // Observe steady-state buffer low watermark right before writing next block
            if (!doFadeOut && !inPrefill && openBufferBytes > 0) {
                int used = Math.max(0, openBufferBytes - activeLine.available());
                float pct = Math.min(100.0f, (used * 100.0f) / openBufferBytes);
                if (pct < minBufferFillPct) {
                    minBufferFillPct = pct;
                }
            }
            activeLine.write(pcmBytes, 0, pcmBytes.length);
            if (doFadeOut) {
                running = false;
                break;
            }
        }
    }

    private void renderAndEncode(boolean applyFadeIn, boolean applyFadeOut) {
        player.render(leftBuf, rightBuf, 0, writeFrames);
        int sr = Math.max(8000, player.getSampleRate());
        int fadeInSamples = applyFadeIn ? Math.min(Math.max(128, (int) (sr * 0.006)), writeFrames) : 0;
        int fadeOutSamples = applyFadeOut ? Math.min(Math.max(128, (int) (sr * 0.008)), writeFrames) : 0;
        for (int i = 0; i < writeFrames; i++) {
            float gain = 1.0f;
            if (applyFadeIn && i < fadeInSamples) {
                gain *= (i / (float) fadeInSamples);
            }
            if (applyFadeOut) {
                if (i < fadeOutSamples) {
                    gain *= 1.0f - (i / (float) fadeOutSamples);
                } else {
                    gain = 0.0f;
                }
            }
            short l = floatToPcm16(leftBuf[i] * gain);
            short r = floatToPcm16(rightBuf[i] * gain);
            int p = i * 4;
            pcmBytes[p] = (byte) (l & 0xFF);
            pcmBytes[p + 1] = (byte) ((l >>> 8) & 0xFF);
            pcmBytes[p + 2] = (byte) (r & 0xFF);
            pcmBytes[p + 3] = (byte) ((r >>> 8) & 0xFF);
        }
    }

    private static short floatToPcm16(float s) {
        if (!Float.isFinite(s)) return 0;
        float c = Math.max(-1.0f, Math.min(1.0f, s));
        return (short) Math.max(-32768, Math.min(32767, Math.round(c * 32767.0f)));
    }

    public boolean isInPrefill() {
        return inPrefill;
    }

    public int getWriteFrames() {
        return writeFrames;
    }

    public long getHardwareUnderrunCount() {
        return hardwareUnderrunCount.get();
    }

    public float getMinBufferFillPercent() {
        return running ? (minBufferFillPct > 100.0f ? 0.0f : minBufferFillPct) : 0.0f;
    }

    /**
     * Returns current hardware audio buffer fill percentage in [0..100], or 0 when stopped.
     */
    public float getBufferFillPercent() {
        SourceDataLine activeLine = this.line;
        int total = this.openBufferBytes;
        if (!running || activeLine == null || total <= 0) {
            return 0.0f;
        }
        int used = Math.max(0, total - activeLine.available());
        return Math.min(100.0f, (used * 100.0f) / total);
    }

    /**
     * Returns total hardware ring-buffer capacity in milliseconds.
     */
    public float getBufferCapacityMs() {
        int total = this.openBufferBytes;
        int sr = Math.max(1, player.getSampleRate());
        if (total <= 0) {
            return (float) targetBufferMs;
        }
        return (total / 4.0f) * 1000.0f / sr;
    }

    @Override
    public synchronized void close() {
        intentionalStop = true;
        SourceDataLine activeLine = this.line;
        if (running && audioThread != null) {
            // Request a clean ~8 ms fade-out block to eliminate audible stop click/pop
            fadingOut = true;
            try {
                audioThread.join(45);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
        running = false;
        if (activeLine != null) {
            activeLine.stop();
            activeLine.flush();
        }
        if (audioThread != null) {
            try {
                audioThread.join(300);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            audioThread = null;
        }
        if (activeLine != null) {
            activeLine.removeLineListener(lineListener);
            activeLine.close();
            this.line = null;
        }
    }
}
