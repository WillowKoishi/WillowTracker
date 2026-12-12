package willow.music.tracker.core;

import org.junit.jupiter.api.Test;
import willow.music.tracker.api.CompiledModule;
import willow.music.tracker.api.RuntimeConfig;
import willow.music.tracker.api.TrackerCompiler;
import willow.music.tracker.api.TrackerEngine;
import willow.music.tracker.api.TrackerPlayer;
import willow.music.tracker.core.sequencer.ModuleData;
import willow.music.tracker.model.RenderIntent;

import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies M2 public API guarantees: shareable read-only {@link CompiledModule} across
 * concurrent independent {@link TrackerPlayer} instances and strict host budget enforcement.
 */
class SharedCompiledModuleAndApiTest {

    @Test
    void twoPlayersSharingCompiledModuleRunConcurrentlyWithoutContamination() throws Exception {
        ModuleData module = OriginalPcmBaselineTest.fixtureFmAndFiveBusDsp();
        RuntimeConfig cfg = RuntimeConfig.defaults();
        CompiledModule compiled = TrackerCompiler.compile(module, cfg);

        int frames = 48_000;
        // Reference single-player render
        TrackerPlayer ref = TrackerEngine.create(compiled, cfg);
        float[] refL = new float[frames];
        float[] refR = new float[frames];
        renderAll(ref, refL, refR, cfg.internalBlockSize());

        // Player A plays normally; Player B concurrently seeks, mutes buses, pauses, and resumes!
        TrackerPlayer playerA = TrackerEngine.create(compiled, cfg);
        TrackerPlayer playerB = TrackerEngine.create(compiled, cfg);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Callable<float[][]> taskA = () -> {
                float[] l = new float[frames];
                float[] r = new float[frames];
                renderAll(playerA, l, r, cfg.internalBlockSize());
                return new float[][]{l, r};
            };
            Callable<Float> taskB = () -> {
                float[] l = new float[256];
                float[] r = new float[256];
                playerB.bus("melody").setHostGain(0.0f, 0.0f);
                playerB.seekToTick(1920L);
                float max = 0.0f;
                for (int i = 0; i < 60; i++) {
                    if (i == 20) playerB.pause();
                    if (i == 30) playerB.play();
                    if (i == 40) playerB.seekToTick(480L);
                    playerB.render(l, r, 0, 256);
                    for (int k = 0; k < 256; k++) max = Math.max(max, Math.abs(l[k]));
                }
                return max;
            };

            Future<float[][]> futA = pool.submit(taskA);
            Future<Float> futB = pool.submit(taskB);
            float[][] outA = futA.get();
            float peakB = futB.get();

            assertTrue(peakB > 0.001f);
            assertArrayEquals(refL, outA[0], 0.0f, "Shared CompiledModule leaked mutable state into Player A (L)");
            assertArrayEquals(refR, outA[1], 0.0f, "Shared CompiledModule leaked mutable state into Player A (R)");
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void strictVoiceBudgetRejectsUndersizedHostAndSampleRateMismatch() {
        ModuleData base = OriginalPcmBaselineTest.fixtureBasicMultiTempo();
        ModuleData highVoiceSong = ModuleData.builder("High Voice Song")
                .renderIntent(RenderIntent.builder().requiredVoices(64).build())
                .ppq(base.ppq()).tempoMap(base.tempoMap()).lengthTicks(base.lengthTicks())
                .addBus(base.buses().get(0)).addBus(base.buses().get(1))
                .addInstrument(base.instruments().get("orig_lead"))
                .addInstrument(base.instruments().get("orig_bass"))
                .addTrack(base.tracks().get(0)).addTrack(base.tracks().get(1))
                .addPattern(base.patterns().get("p_lead")).addPattern(base.patterns().get("p_bass"))
                .addArrangement(base.arrangement().get(0)).addArrangement(base.arrangement().get(1))
                .build();

        RuntimeConfig tooSmall = RuntimeConfig.builder().maxVoices(16).strictVoiceBudget(true).build();
        assertThrows(IllegalArgumentException.class, () -> TrackerCompiler.compile(highVoiceSong, tooSmall));

        CompiledModule compiled48k = TrackerCompiler.compile(base, 48_000);
        assertEquals("v1@sr=48000", compiled48k.profileKey());
        RuntimeConfig cfg44k = RuntimeConfig.builder().sampleRate(44_100).build();
        assertThrows(IllegalArgumentException.class, () -> TrackerEngine.create(compiled48k, cfg44k));
    }

    private static void renderAll(TrackerPlayer p, float[] l, float[] r, int block) {
        for (int pos = 0; pos < l.length; pos += block) {
            p.render(l, r, pos, Math.min(block, l.length - pos));
        }
    }
}
