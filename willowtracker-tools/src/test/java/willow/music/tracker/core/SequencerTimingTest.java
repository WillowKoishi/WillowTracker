package willow.music.tracker.core;

import org.junit.jupiter.api.Test;
import willow.music.tracker.api.EngineConfig;
import willow.music.tracker.core.dsp.AudioEffect;
import willow.music.tracker.core.instrument.AdsrParams;
import willow.music.tracker.core.instrument.InstrumentDef;
import willow.music.tracker.core.instrument.Waveform;
import willow.music.tracker.core.sequencer.ArrangementEntry;
import willow.music.tracker.core.sequencer.BusDef;
import willow.music.tracker.core.sequencer.ModuleData;
import willow.music.tracker.core.sequencer.Pattern;
import willow.music.tracker.core.sequencer.TempoMap;
import willow.music.tracker.core.sequencer.TrackDef;
import willow.music.tracker.examples.OriginalDemoSong;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SequencerTimingTest {

    @Test
    void blockSizeInvarianceProducesBitIdenticalOutput() {
        ModuleData song = OriginalDemoSong.create(false);
        EngineConfig cfg = EngineConfig.defaults();
        int totalFrames = cfg.sampleRate() * 4; // 4 seconds of multi-track music

        float[][] ref = renderWithBlockSize(song, cfg, totalFrames, 256);
        for (int blockSize : new int[]{64, 128, 333, 513, 4096}) {
            float[][] candidate = renderWithBlockSize(song, cfg, totalFrames, blockSize);
            assertArrayEquals(ref[0], candidate[0], 0.0f, "Left channel diverged for blockSize=" + blockSize);
            assertArrayEquals(ref[1], candidate[1], 0.0f, "Right channel diverged for blockSize=" + blockSize);
        }
    }

    @Test
    void supports44100And48000SampleRatesCleanly() {
        ModuleData song = OriginalDemoSong.create(false);
        for (int sr : new int[]{44_100, 48_000}) {
            EngineConfig cfg = EngineConfig.builder().sampleRate(sr).build();
            WillowTrackerPlayer player = new WillowTrackerPlayer(song, cfg);
            int frames = sr * 2;
            float[] l = new float[frames];
            float[] r = new float[frames];
            player.render(l, r, 0, frames);

            float peak = 0.0f;
            for (int i = 0; i < frames; i++) {
                assertTrue(Float.isFinite(l[i]) && Float.isFinite(r[i]));
                peak = Math.max(peak, Math.max(Math.abs(l[i]), Math.abs(r[i])));
            }
            assertTrue(peak > 0.05f && peak <= cfg.masterLimiterCeiling() + 1e-6f,
                    "Unexpected peak at sr=" + sr + ": " + peak);
        }
    }

    @Test
    void tempoMapHasZeroCumulativeDriftOverThirtyMinutes() {
        int ppq = 960;
        int sampleRate = 48_000;
        // 1200 beats @ 120 BPM (600s) + 1200 beats @ 96 BPM (750s) + 1200 beats @ 135 BPM (533.333...s)
        TempoMap map = TempoMap.of(List.of(
                new TempoMap.TempoChange(0L, 120.0),
                new TempoMap.TempoChange(1200L * ppq, 96.0),
                new TempoMap.TempoChange(2400L * ppq, 135.0)
        ));
        TempoMap.Compiled compiled = map.compile(sampleRate, ppq);

        double expectedSeconds = (1200.0 * 60.0 / 120.0)
                + (1200.0 * 60.0 / 96.0)
                + (1200.0 * 60.0 / 135.0); // 1883.333333... seconds (> 31 min)
        long expectedFrames = Math.round(expectedSeconds * sampleRate);
        long actualFrames = compiled.tickToFrame(3600L * ppq);

        assertEquals(expectedFrames, actualFrames, "Cumulative frame drift exceeded 0 samples over 31+ minutes");
        assertEquals(3600L * ppq, compiled.frameToTick(actualFrames));
    }

    @Test
    void loopWrapDoesNotResetBusDspState() {
        AtomicInteger resetCalls = new AtomicInteger(0);
        AtomicInteger processedFrames = new AtomicInteger(0);

        AudioEffect spyEffect = new AudioEffect() {
            @Override
            public void prepare(int sampleRate, int maxBlockSize) {
            }

            @Override
            public void process(float[] left, float[] right, int offset, int frames) {
                processedFrames.addAndGet(frames);
            }

            @Override
            public void reset() {
                resetCalls.incrementAndGet();
            }
        };

        InstrumentDef inst = InstrumentDef.builder("sine")
                .waveform(Waveform.SINE)
                .ampEnvelope(AdsrParams.of(2.0f, 50.0f, 0.8f, 50.0f))
                .build();
        Pattern pat = Pattern.builder("p1", 960)
                .addNote(0, 480, 69, 0.8f)
                .build();
        ModuleData mod = ModuleData.builder("Loop Test")
                .ppq(960)
                .bpm(120.0) // 1 beat = 0.5s = 24000 frames @ 48 kHz
                .addBus(BusDef.of(0, "main", 1.0f))
                .addInstrument(inst)
                .addTrack(TrackDef.of(0, "t0", "main", "sine", 4))
                .addPattern(pat)
                .addArrangement(ArrangementEntry.of(0, "p1", 0))
                .loop(0, 960)
                .build();

        var reg = willow.music.tracker.core.dsp.EffectRegistry.builder()
                .addBusEffect("main", () -> spyEffect)
                .build();
        var player = willow.music.tracker.api.TrackerEngine.create(
                mod, willow.music.tracker.api.RuntimeConfig.builder().effectRegistry(reg).build());
        int frames = 48_000 * 2; // 4 loop iterations
        float[] l = new float[frames];
        float[] r = new float[frames];
        player.render(l, r, 0, frames);

        assertEquals(0, resetCalls.get(), "Loop wrap must not implicitly reset Bus DSP state");
        assertEquals(frames, processedFrames.get());
        assertEquals(frames, player.getCurrentSampleFrame());
    }

    @Test
    void seekRebuildsHeldNoteStateDeterministically() {
        InstrumentDef inst = InstrumentDef.builder("pad")
                .waveform(Waveform.SINE)
                .ampEnvelope(AdsrParams.of(10.0f, 50.0f, 0.9f, 100.0f))
                .build();
        // Long sustained note spanning ticks 0..3840 (2 seconds @ 120 BPM)
        Pattern pat = Pattern.builder("long", 3840)
                .addNote(0, 3840, 69, 0.8f)
                .build();
        ModuleData mod = ModuleData.builder("Seek Test")
                .ppq(960)
                .bpm(120.0)
                .addBus(BusDef.of(0, "main"))
                .addInstrument(inst)
                .addTrack(TrackDef.of(0, "t0", "main", "pad", 2))
                .addPattern(pat)
                .addArrangement(ArrangementEntry.of(0, "long", 0))
                .build();

        WillowTrackerPlayer player = new WillowTrackerPlayer(mod, EngineConfig.defaults());
        player.seekToTick(1920); // middle of the sustained note (1.0s)

        float[] l = new float[1024];
        float[] r = new float[1024];
        player.render(l, r, 0, 1024);

        assertEquals(1, player.getActiveVoiceCount(), "Sustained note spanning seek tick must be active");
        float peak = 0.0f;
        for (float v : l) {
            peak = Math.max(peak, Math.abs(v));
        }
        assertTrue(peak > 0.1f, "Seeked sustained note must produce audible output");
    }

    private static float[][] renderWithBlockSize(ModuleData song, EngineConfig cfg, int totalFrames, int blockSize) {
        WillowTrackerPlayer player = new WillowTrackerPlayer(song, cfg);
        float[] l = new float[totalFrames];
        float[] r = new float[totalFrames];
        for (int pos = 0; pos < totalFrames; pos += blockSize) {
            int n = Math.min(blockSize, totalFrames - pos);
            player.render(l, r, pos, n);
        }
        return new float[][]{l, r};
    }
}
