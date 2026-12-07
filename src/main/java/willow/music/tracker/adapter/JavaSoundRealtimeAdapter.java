package willow.music.tracker.adapter;

import willow.music.tracker.api.TrackerPlayer;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;

/**
 * Optional JavaSound real-time playback adapter living outside {@code core/}.
 * Streams Stereo Float32 PCM from any {@link TrackerPlayer} to the host audio device.
 */
public final class JavaSoundRealtimeAdapter implements AutoCloseable {

    private final TrackerPlayer player;
    private final int blockFrames;
    private final float[] leftBuf;
    private final float[] rightBuf;
    private final byte[] pcmBytes;

    private SourceDataLine line;
    private Thread audioThread;
    private volatile boolean running;

    public JavaSoundRealtimeAdapter(TrackerPlayer player, int blockFrames) {
        this.player = player;
        this.blockFrames = Math.max(64, blockFrames);
        this.leftBuf = new float[this.blockFrames];
        this.rightBuf = new float[this.blockFrames];
        this.pcmBytes = new byte[this.blockFrames * 4]; // 16-bit stereo = 4 bytes/frame
    }

    public synchronized void start() throws LineUnavailableException {
        if (running) {
            return;
        }
        AudioFormat format = new AudioFormat(player.getSampleRate(), 16, 2, true, false);
        line = AudioSystem.getSourceDataLine(format);
        line.open(format, blockFrames * 4 * 4);
        line.start();

        running = true;
        audioThread = new Thread(this::renderLoop, "WillowTracker-JavaSound");
        audioThread.setPriority(Thread.MAX_PRIORITY);
        audioThread.setDaemon(true);
        audioThread.start();
    }

    private void renderLoop() {
        while (running) {
            player.render(leftBuf, rightBuf, 0, blockFrames);
            for (int i = 0; i < blockFrames; i++) {
                short l = floatToPcm16(leftBuf[i]);
                short r = floatToPcm16(rightBuf[i]);
                int p = i * 4;
                pcmBytes[p] = (byte) (l & 0xFF);
                pcmBytes[p + 1] = (byte) ((l >>> 8) & 0xFF);
                pcmBytes[p + 2] = (byte) (r & 0xFF);
                pcmBytes[p + 3] = (byte) ((r >>> 8) & 0xFF);
            }
            line.write(pcmBytes, 0, pcmBytes.length);
        }
    }

    private static short floatToPcm16(float s) {
        if (!Float.isFinite(s)) return 0;
        float c = Math.max(-1.0f, Math.min(1.0f, s));
        return (short) Math.max(-32768, Math.min(32767, Math.round(c * 32767.0f)));
    }

    @Override
    public synchronized void close() {
        running = false;
        if (audioThread != null) {
            try {
                audioThread.join(500);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            audioThread = null;
        }
        if (line != null) {
            line.stop();
            line.flush();
            line.close();
            line = null;
        }
    }
}
