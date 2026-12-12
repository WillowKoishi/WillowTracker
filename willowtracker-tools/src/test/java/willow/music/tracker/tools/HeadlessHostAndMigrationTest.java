package willow.music.tracker.tools;

import org.junit.jupiter.api.Test;
import willow.music.tracker.api.RuntimeConfig;
import willow.music.tracker.api.TrackerEngine;
import willow.music.tracker.api.TrackerPlayer;
import willow.music.tracker.codec.WtkCodec;
import willow.music.tracker.core.sequencer.ModuleData;
import willow.music.tracker.core.sequencer.TempoMap;
import willow.music.tracker.examples.OriginalDemoSong;

import java.io.BufferedReader;
import java.io.StringReader;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies M5 standalone headless host execution, CLI/Engine PCM identity, and M1 TempoMap TSV migration.
 */
class HeadlessHostAndMigrationTest {

    @Test
    void headlessHostDemoLoadsSelfContainedWtkAndPassesFiveBusBookOfTruthProtocol() throws Exception {
        byte[] wtk = WtkCodec.encode(OriginalDemoSong.create(true), true);
        CrhHeadlessHostDemo.DemoSummary summary = CrhHeadlessHostDemo.runFromWtkBytes(wtk, RuntimeConfig.defaults());

        assertTrue(summary.initialPeak() > 0.05f, "Initial playback must be audible");
        assertEquals(0.0f, summary.allMutedPeak(), 0.0f, "All 5 buses muted must output strict 0.0f silence");
        assertTrue(summary.restoredPeak() > 0.02f, "Restoring buses must resume smoothly without restart");
    }

    @Test
    void cliAndDirectEngineRenderBitIdenticalPcmFromSameWtk() throws Exception {
        ModuleData orig = OriginalDemoSong.create(false);
        byte[] wtk = WtkCodec.encode(orig, true);
        RuntimeConfig cfg = RuntimeConfig.defaults();

        float[][] cliPcm = WillowTrackerCliMain.renderWtkBytes(wtk, cfg, 0.5);
        TrackerPlayer direct = TrackerEngine.create(WtkCodec.decode(wtk), cfg);
        float[] dirL = new float[cliPcm[0].length];
        float[] dirR = new float[cliPcm[1].length];
        for (int pos = 0; pos < dirL.length; pos += cfg.internalBlockSize()) {
            direct.render(dirL, dirR, pos, Math.min(cfg.internalBlockSize(), dirL.length - pos));
        }

        assertArrayEquals(dirL, cliPcm[0], 0.0f, "CLI and direct Engine must output bit-identical L PCM");
        assertArrayEquals(dirR, cliPcm[1], 0.0f, "CLI and direct Engine must output bit-identical R PCM");
    }

    @Test
    void sweepTsvMigrationRespectsVariableTempoMap() throws Exception {
        // 0..2s at 120 BPM = 4 beats = 3840 ticks; 2..4s at 60 BPM = 2 beats = 1920 ticks -> total 5760 ticks at t=4s
        TempoMap variable = TempoMap.of(List.of(
                new TempoMap.TempoChange(0L, 120.0),
                new TempoMap.TempoChange(3840L, 60.0)
        ));
        String tsv = """
                # seconds cutoff gain
                0.0 400.0 0.5
                2.0 1600.0 0.8
                4.0 3200.0 1.0
                """;
        var pair = LegacyMigrationTool.importSweepTsvToAutomation(
                new BufferedReader(new StringReader(tsv)), variable, 960, "trk-sweep", 0);

        assertEquals(3, pair.cutoffCurve().points().size());
        assertEquals(0L, pair.cutoffCurve().points().get(0).tick());
        assertEquals(3840L, pair.cutoffCurve().points().get(1).tick());
        assertEquals(5760L, pair.cutoffCurve().points().get(2).tick());
        assertEquals(1600.0f, pair.cutoffCurve().points().get(1).value(), 1e-4f);
        assertEquals(0.8f, pair.gainCurve().points().get(1).value(), 1e-4f);
    }
}
