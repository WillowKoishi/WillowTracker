package willow.music.tracker.adapter;

import org.junit.jupiter.api.Test;
import willow.music.tracker.api.TrackerPlayer;
import willow.music.tracker.core.diagnostics.TimingStats;
import javax.sound.sampled.*;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Proxy;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;
import static org.junit.jupiter.api.Assertions.*;

class RealtimeOutputTest {
    @Test void prefillUsesActualCapacityAndCeilingWithoutExceedingDevice() {
        assertEquals(750, JavaSoundRealtimeAdapter.prefillFrames(6000, .5));
        assertEquals(1125, JavaSoundRealtimeAdapter.prefillFrames(6000, .75));
        assertEquals(751, JavaSoundRealtimeAdapter.prefillFrames(6004, .5));
        assertEquals(1501, JavaSoundRealtimeAdapter.prefillFrames(6004, 1));
    }

    @Test void partialWritesPreserveEveryFrameAndSingleRenderOwnerInBothModes() throws Exception {
        for (var mode : JavaSoundRealtimeAdapter.Mode.values()) {
            FakeDevice device = new FakeDevice(1500 * 4, 68);
            RampPlayer player = new RampPlayer();
            var options = new JavaSoundRealtimeAdapter.Settings(512, 40, 8, 2, .5, mode);
            var adapter = new JavaSoundRealtimeAdapter(player, options, format -> device.line);
            adapter.start();
            long deadline = System.nanoTime() + 3_000_000_000L;
            while (adapter.getWrittenFrames() < 5000 && adapter.failure() == null && System.nanoTime() < deadline) {
                Thread.sleep(2);
            }
            adapter.close();
            assertNull(adapter.failure());
            assertTrue(adapter.getWrittenFrames() >= 5000);
            assertEquals(750, device.prefillBytes / 4);
            assertEquals(750, adapter.getPrefillFrames());
            assertTrue(player.threadId != Thread.currentThread().threadId());
            assertFalse(player.changedOwner);
            byte[] pcm = device.bytes.toByteArray();
            // After startup fade, every unique ramp sample must occur in order despite 68-byte writes.
            for (int frame = 600; frame < 4000; frame++) {
                short actual = (short) ((pcm[frame * 4] & 255) | (pcm[frame * 4 + 1] << 8));
                int expected = Math.round((frame % 4096) / 8192f * 32767);
                assertEquals(expected, actual, 1, mode + " dropped/duplicated PCM at " + frame);
            }
            assertEquals(0, adapter.getUnexpectedStopCount());
            assertTrue(adapter.getStartEventCount() >= 1);
        }
    }

    @Test void rendererFailureIsReportedAndWorkersStop() throws Exception {
        FakeDevice device = new FakeDevice(8192, 2048);
        RampPlayer player = new RampPlayer() {
            @Override public void render(float[] l, float[] r, int o, int n) { throw new IllegalStateException("probe failure"); }
        };
        var adapter = new JavaSoundRealtimeAdapter(player, JavaSoundRealtimeAdapter.Settings.defaults(512, 40), f -> device.line);
        adapter.start();
        long deadline = System.nanoTime() + 1_000_000_000L;
        while (adapter.failure() == null && System.nanoTime() < deadline) Thread.sleep(1);
        adapter.close();
        assertNotNull(adapter.failure());
        assertFalse(adapter.isRunning());
        assertFalse(device.open);
    }

    @Test void pcmRingPublishesVisibleDataAndDoesNotRecycleLeasedSlot() throws Exception {
        PcmRing ring = new PcmRing(4, 64);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread producer = new Thread(() -> {
            try {
                for (int i = 0; i < 100_000; i++) {
                    byte[] slot;
                    while ((slot = ring.producerBuffer()) == null) Thread.onSpinWait();
                    for (int b = 0; b < slot.length; b++) slot[b] = (byte) (i + b);
                    ring.publish(slot.length);
                }
            } catch (Throwable ex) { failure.set(ex); }
        });
        producer.start();
        for (int i = 0; i < 100_000; i++) {
            byte[] slot;
            while ((slot = ring.consumerBuffer()) == null) Thread.onSpinWait();
            for (int b = 0; b < slot.length; b++) assertEquals((byte) (i + b), slot[b]);
            if ((i & 1023) == 0) Thread.yield();
            ring.release();
        }
        producer.join(5000);
        assertFalse(producer.isAlive());
        assertNull(failure.get());
        assertEquals(100_000, ring.readPosition());
        assertEquals(100_000, ring.writePosition());
        assertEquals(0, ring.size());
    }

    @Test void rollingPercentilesAndRunMaximumRemainDistinct() {
        TimingStats stats = new TimingStats(8);
        stats.record(1000, 100);
        for (int i = 1; i <= 8; i++) stats.record(i, 100);
        var snapshot = stats.snapshot();
        assertEquals(4, snapshot.p50Ns());
        assertEquals(8, snapshot.p99Ns());
        assertEquals(1000, snapshot.maxNs());
        assertEquals(1, snapshot.deadlineMisses());
        assertEquals(9, snapshot.count());
        assertEquals(8, snapshot.windowSamples());
    }

    static class RampPlayer implements TrackerPlayer {
        int frame;
        long threadId;
        boolean changedOwner;
        public void render(float[] l, float[] r, int offset, int frames) {
            long owner = Thread.currentThread().threadId();
            if (threadId != 0 && threadId != owner) changedOwner = true;
            threadId = owner;
            for (int i = 0; i < frames; i++, frame++) {
                l[offset + i] = (frame % 4096) / 8192f;
                r[offset + i] = -l[offset + i];
            }
        }
        public int getSampleRate() { return 48000; }
        public void play() { }
        public void pause() { }
        public void stop() { }
        public void seekToTick(long tick) { }
        public boolean isPlaying() { return true; }
        public boolean isFinished() { return false; }
        public long getCurrentSampleFrame() { return frame; }
        public long getCurrentTick() { return frame / 25; }
        public int getActiveVoiceCount() { return 1; }
        public void setBusGain(String b, float g, float ms) { }
        public void setBusGain(int b, float g, float ms) { }
        public int getBusIndex(String b) { return 0; }
        public float getBusGain(int b) { return 1; }
    }

    static final class FakeDevice {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        final CopyOnWriteArrayList<LineListener> listeners = new CopyOnWriteArrayList<>();
        final SourceDataLine line;
        volatile boolean open, started;
        volatile int prefillBytes;
        final int capacity, partial;
        FakeDevice(int capacity, int partial) {
            this.capacity = capacity; this.partial = partial;
            line = (SourceDataLine) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{SourceDataLine.class}, (proxy, method, args) -> {
                return switch (method.getName()) {
                    case "open" -> { open = true; yield null; }
                    case "isOpen" -> open;
                    case "isRunning", "isActive" -> started;
                    case "getBufferSize" -> capacity;
                    case "available" -> started ? capacity / 2 : capacity - prefillBytes;
                    case "addLineListener" -> { listeners.add((LineListener) args[0]); yield null; }
                    case "removeLineListener" -> { listeners.remove((LineListener) args[0]); yield null; }
                    case "start" -> { started = true; event(LineEvent.Type.START); yield null; }
                    case "stop" -> { started = false; event(LineEvent.Type.STOP); yield null; }
                    case "close" -> { open = false; started = false; yield null; }
                    case "write" -> {
                        if (!open) yield 0;
                        int n = Math.min((int) args[2], partial);
                        if (!started) {
                            if (prefillBytes + n > capacity) throw new AssertionError("prefill exceeded actual device capacity");
                            prefillBytes += n;
                        } else LockSupport.parkNanos(n * 1_000_000_000L / (48000L * 4));
                        bytes.write((byte[]) args[0], (int) args[1], n);
                        yield n;
                    }
                    case "drain", "flush" -> null;
                    case "toString" -> "Fake PCM line";
                    default -> method.getReturnType() == boolean.class ? false : method.getReturnType() == int.class ? 0 : method.getReturnType() == long.class ? 0L : null;
                };
            });
        }
        void event(LineEvent.Type type) {
            LineEvent event = new LineEvent(line, type, bytes.size() / 4);
            listeners.forEach(l -> l.update(event));
        }
    }
}
