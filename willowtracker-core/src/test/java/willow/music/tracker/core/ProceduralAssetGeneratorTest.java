package willow.music.tracker.core;

import com.sun.management.ThreadMXBean;
import org.junit.jupiter.api.Test;
import willow.music.tracker.api.CompiledModule;
import willow.music.tracker.api.RuntimeConfig;
import willow.music.tracker.api.TrackerCompiler;
import willow.music.tracker.api.TrackerEngine;
import willow.music.tracker.api.TrackerPlayer;
import willow.music.tracker.core.instrument.AdsrParams;
import willow.music.tracker.core.instrument.InstrumentDef;
import willow.music.tracker.core.instrument.SampleData;
import willow.music.tracker.core.instrument.SamplerPatchDef;
import willow.music.tracker.core.instrument.VoiceMode;
import willow.music.tracker.core.procedural.ProceduralAssetGenerator;
import willow.music.tracker.core.sequencer.ArrangementEntry;
import willow.music.tracker.core.sequencer.BusDef;
import willow.music.tracker.core.sequencer.ModuleData;
import willow.music.tracker.core.sequencer.Pattern;
import willow.music.tracker.core.sequencer.TrackDef;
import willow.music.tracker.model.ProceduralAssetSpec;
import willow.music.tracker.model.RenderIntent;

import java.lang.management.ManagementFactory;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies M4 deterministic compile-time procedural asset generation, caching,
 * resource budgets, zero-allocation playback, and {@link RenderIntent} separation.
 */
class ProceduralAssetGeneratorTest {

    @Test
    void allProceduralGeneratorsAreDeterministicCachedAndZeroAllocOnNoteOn() {
        ProceduralAssetGenerator.clearCache();
        ProceduralAssetSpec kick = ProceduralAssetSpec.kick("k1", 1024L, 142, 51, 20, 215);
        ProceduralAssetSpec snare = ProceduralAssetSpec.snare("s1", 1024L);
        ProceduralAssetSpec hat = ProceduralAssetSpec.closedHat("h1", 1024L);
        ProceduralAssetSpec sweep = ProceduralAssetSpec.noiseSweep("sw1", 1024L, 800, 320, 6400);

        SampleData kA = ProceduralAssetGenerator.generate(kick, 48_000);
        SampleData kB = ProceduralAssetGenerator.generate(kick, 48_000);
        assertSame(kA, kB, "Identical recipe + sampleRate should reuse cached PCM");

        ProceduralAssetGenerator.clearCache();
        SampleData kC = ProceduralAssetGenerator.generate(kick, 48_000);
        assertEquals(kA.frameCount(), kC.frameCount());
        for (int i = 0; i < kA.frameCount(); i++) {
            assertEquals(kA.sampleLeft(i), kC.sampleLeft(i), 0.0f, "Procedural kick must be bit-deterministic");
        }
        assertTrue(ProceduralAssetGenerator.generate(snare, 48_000).frameCount() > 1000);
        assertTrue(ProceduralAssetGenerator.generate(hat, 48_000).frameCount() > 1000);
        assertTrue(ProceduralAssetGenerator.generate(sweep, 48_000).isStereo());

        // Compile module with procedural sampler and verify zero allocation during playback & Note On
        ModuleData mod = ModuleData.builder("Proc Drum Kit").ppq(960).bpm(120)
                .addProceduralAsset(kick)
                .addBus(BusDef.of(0, "drums"))
                .addInstrument(InstrumentDef.builder("kick_inst").name("Kick")
                        .samplerPatch(SamplerPatchDef.proceduralOneShot("k1", AdsrParams.of(0, 400, 1.0f, 18)))
                        .gain(1.0f).voiceMode(VoiceMode.MONO).build())
                .addTrack(TrackDef.of(0, "Kick", "drums", "kick_inst", 1))
                .addPattern(Pattern.builder("p", 3840)
                        .addNote(0, 480, 36, 0.9f).addNote(960, 480, 36, 0.9f)
                        .addNote(1920, 480, 36, 0.9f).addNote(2880, 480, 36, 0.9f).build())
                .addArrangement(ArrangementEntry.of(0, "p", 0))
                .loop(0, 3840)
                .build();

        CompiledModule compiled = TrackerCompiler.compile(mod, RuntimeConfig.defaults());
        TrackerPlayer player = TrackerEngine.create(compiled);
        float[] l = new float[256], r = new float[256];
        for (int i = 0; i < 80; i++) player.render(l, r, 0, 256);

        ThreadMXBean bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        long before = bean.getCurrentThreadAllocatedBytes();
        float peak = 0.0f;
        for (int i = 0; i < 100; i++) {
            player.render(l, r, 0, 256);
            for (float s : l) peak = Math.max(peak, Math.abs(s));
        }
        long after = bean.getCurrentThreadAllocatedBytes();
        assertEquals(0L, after - before, "Playing compile-time procedural assets must allocate 0 bytes");
        assertTrue(peak > 0.05f, "Procedural kick must render audible audio");
    }

    @Test
    void rejectsOversizedDurationUnknownGeneratorAndAppliesRenderIntent() {
        assertThrows(IllegalArgumentException.class, () ->
                new ProceduralAssetSpec("bad", "evil-java-class", 1, 0L, 500, 60, Map.of()));
        assertThrows(IllegalArgumentException.class, () ->
                new ProceduralAssetSpec("huge", ProceduralAssetSpec.GEN_PITCH_SWEPT_KICK, 1, 0L, 99_999.0, 36, Map.of()));

        // Verify RenderIntent headroom affects output loudness independently of RuntimeConfig
        ModuleData base = OriginalPcmBaselineTest.fixtureBasicMultiTempo();
        ModuleData loud = ModuleData.builder("Loud Intent")
                .renderIntent(RenderIntent.builder().masterHeadroomGain(0.90f).build())
                .ppq(base.ppq()).tempoMap(base.tempoMap()).lengthTicks(base.lengthTicks())
                .addBus(base.buses().get(0)).addBus(base.buses().get(1))
                .addInstrument(base.instruments().get("orig_lead"))
                .addInstrument(base.instruments().get("orig_bass"))
                .addTrack(base.tracks().get(0)).addTrack(base.tracks().get(1))
                .addPattern(base.patterns().get("p_lead")).addPattern(base.patterns().get("p_bass"))
                .addArrangement(base.arrangement().get(0)).addArrangement(base.arrangement().get(1))
                .build();

        float[] aL = new float[8192], aR = new float[8192];
        float[] bL = new float[8192], bR = new float[8192];
        TrackerEngine.create(base, RuntimeConfig.defaults()).render(aL, aR, 0, 8192);
        TrackerEngine.create(loud, RuntimeConfig.defaults()).render(bL, bR, 0, 8192);

        float peakBase = 0, peakLoud = 0;
        for (int i = 0; i < 8192; i++) {
            peakBase = Math.max(peakBase, Math.abs(aL[i]));
            peakLoud = Math.max(peakLoud, Math.abs(bL[i]));
        }
        assertNotEquals(peakBase, peakLoud);
        assertTrue(peakLoud > peakBase * 1.2f, "Song RenderIntent headroom should scale mix output");
    }
}
