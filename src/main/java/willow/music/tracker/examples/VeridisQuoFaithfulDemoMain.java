package willow.music.tracker.examples;

import willow.music.tracker.api.EngineConfig;
import willow.music.tracker.codec.BinaryModuleCodec;
import willow.music.tracker.core.WillowTrackerPlayer;
import willow.music.tracker.core.sequencer.BusDef;
import willow.music.tracker.core.sequencer.ModuleData;
import willow.music.tracker.io.WavWriter;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Renders the full 152-bar faithful Veridis Quo procedural arrangement to WAV (+ optional 5 stems & .wtk).
 */
public final class VeridisQuoFaithfulDemoMain {

    public static void main(String[] args) throws Exception {
        Path outDir = args.length >= 1 ? Path.of(args[0]) : Path.of("build/demos/veridis_quo_faithful");
        boolean exportStems = args.length >= 2 && Boolean.parseBoolean(args[1]);
        Files.createDirectories(outDir);

        EngineConfig cfg = EngineConfig.defaults();
        ModuleData mod = VeridisQuoArrangementBuilder.buildFullArrangement(cfg.sampleRate(), cfg.masterSeed(), false);

        byte[] wtk = BinaryModuleCodec.encode(mod, true);
        Path wtkPath = outDir.resolve("veridis_quo_faithful.wtk");
        Files.write(wtkPath, wtk);
        System.out.printf("Saved %s (%d bytes / %.2f KiB)%n", wtkPath, wtk.length, wtk.length / 1024.0);

        // 152 bars @ 106.90 BPM = 341.25 s + 3.8 s natural reverb/delay decay tail (~345.05 s, matches original 345.19 s!)
        double songSec = (mod.lengthTicks() / (double) mod.ppq()) * (60.0 / VeridisQuoArrangementBuilder.BPM) + 3.8;
        renderWav(mod, cfg, null, songSec, outDir.resolve("veridis_quo_faithful_mix.wav"));

        if (exportStems) {
            for (BusDef bus : mod.buses()) {
                renderWav(mod, cfg, bus.name(), songSec,
                        outDir.resolve("veridis_quo_faithful_stem_" + bus.name() + ".wav"));
            }
        }
    }

    private static void renderWav(
            ModuleData mod, EngineConfig cfg, String soloBus, double seconds, Path outPath) throws Exception {
        WillowTrackerPlayer player = new WillowTrackerPlayer(mod, cfg);
        if (soloBus != null) {
            for (BusDef bus : mod.buses()) {
                player.setBusGain(bus.name(), bus.name().equals(soloBus) ? 1.0f : 0.0f, 0.0f);
            }
        }
        int totalFrames = (int) Math.ceil(seconds * cfg.sampleRate());
        float[] left = new float[totalFrames];
        float[] right = new float[totalFrames];
        long t0 = System.nanoTime();
        int block = cfg.internalBlockSize();
        for (int pos = 0; pos < totalFrames; pos += block) {
            player.render(left, right, pos, Math.min(block, totalFrames - pos));
        }
        double renderMs = (System.nanoTime() - t0) / 1e6;
        float peak = 0.0f;
        for (int i = 0; i < totalFrames; i++) {
            peak = Math.max(peak, Math.max(Math.abs(left[i]), Math.abs(right[i])));
        }
        WavWriter.writePcm16(outPath, left, right, totalFrames, cfg.sampleRate());
        System.out.printf("Rendered %s (%.2fs @ %d Hz, peak=%.4f, renderTime=%.1f ms [%.1fx realtime])%n",
                outPath.toAbsolutePath(), seconds, cfg.sampleRate(), peak,
                renderMs, (seconds * 1000.0) / Math.max(0.1, renderMs));
    }
}
