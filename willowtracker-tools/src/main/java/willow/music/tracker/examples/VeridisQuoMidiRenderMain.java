package willow.music.tracker.examples;

import willow.music.tracker.api.EngineConfig;
import willow.music.tracker.codec.BinaryModuleCodec;
import willow.music.tracker.codec.SmfMidiImporter;
import willow.music.tracker.core.WillowTrackerPlayer;
import willow.music.tracker.core.sequencer.BusDef;
import willow.music.tracker.core.sequencer.ModuleData;
import willow.music.tracker.core.sequencer.TrackDef;
import willow.music.tracker.io.WavWriter;
import willow.music.tracker.presets.VeridisQuoBusConfig;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Local reference MIDI audition & Codec size-report runner.
 *
 * <p>Imports a user-supplied local MIDI file (kept outside the public repository per ADR-006),
 * maps tracks to WillowTracker's original Veridis Quo sound-design patches & 5 isolated DSP buses,
 * serializes to a deduplicated {@code .wtk} binary container (reporting exact KiB size vs the 20-50 KiB target),
 * verifies round-trip decoding, and renders stereo 48 kHz WAV mix + optional 5 isolated stems.
 */
public final class VeridisQuoMidiRenderMain {

    public static void main(String[] args) throws Exception {
        if (args.length < 1) {
            System.err.println("Usage: VeridisQuoMidiRenderMain <input.mid> [outputDir] [maxSeconds] [exportStems=true|false]");
            System.exit(1);
        }
        Path midiPath = Path.of(args[0]);
        Path outDir = args.length >= 2 ? Path.of(args[1]) : Path.of("build/demos/veridis_quo");
        double maxSeconds = args.length >= 3 ? Double.parseDouble(args[2]) : 0.0; // 0 = full song
        boolean exportStems = args.length >= 4 && Boolean.parseBoolean(args[3]);
        Files.createDirectories(outDir);

        EngineConfig cfg = EngineConfig.defaults();
        SmfMidiImporter.ImportResult imported = SmfMidiImporter.importFile(midiPath, cfg.sampleRate(), cfg.masterSeed());
        ModuleData module = imported.module();
        SmfMidiImporter.ImportStats stats = imported.stats();

        System.out.println("=== WillowTracker MIDI Import & Codec Size Report ===");
        System.out.printf("Source MIDI:        %s (%d bytes, PPQ=%d, BPM=%.2f)%n",
                midiPath.getFileName(), stats.sourceMidiBytes(), stats.sourcePpq(), stats.initialBpm());
        System.out.printf("Tracks mapped (%d):%n", module.tracks().size());
        for (TrackDef t : module.tracks()) {
            System.out.printf("  Track %02d: %-14s -> bus=%-10s inst=%s (poly=%d)%n",
                    t.index(), t.name(), t.busName(), t.instrumentId(), t.polyphonyLimit());
        }
        System.out.printf("Pattern dedup:      rawNoteOn=%d -> uniquePatterns=%d, dedupEvents=%d, arrgEntries=%d%n",
                stats.rawNoteOnCount(), stats.uniquePatternCount(), stats.deduplicatedEventCount(), stats.arrangementEntryCount());

        // Measure pure-synthesis .wtk size (excluding procedural PCM buffers that are regenerated from seed at load time)
        byte[] wtkFullCompressed = BinaryModuleCodec.encode(module, true);
        byte[] wtkFullRaw = BinaryModuleCodec.encode(module, false);
        Path wtkPath = outDir.resolve("veridis_quo_module.wtk");
        Files.write(wtkPath, wtkFullCompressed);

        // Also compute pure-sequence/synth-only size (note: procedural drums are regenerated from seed in runtime!)
        ModuleData synthOnly = stripProceduralSamplesForBudgetReport(module);
        byte[] wtkSynthCompressed = BinaryModuleCodec.encode(synthOnly, true);
        byte[] wtkSynthRaw = BinaryModuleCodec.encode(synthOnly, false);

        System.out.printf("WTK (pure synth+seq):  raw=%d B (%.2f KiB), deflated=%d B (%.2f KiB) [target: 20-50 KiB]%n",
                wtkSynthRaw.length, wtkSynthRaw.length / 1024.0,
                wtkSynthCompressed.length, wtkSynthCompressed.length / 1024.0);
        System.out.printf("WTK (with PCM drums):  raw=%d B (%.2f KiB), deflated=%d B (%.2f KiB)%n",
                wtkFullRaw.length, wtkFullRaw.length / 1024.0,
                wtkFullCompressed.length, wtkFullCompressed.length / 1024.0);

        // Verify binary codec round-trip before rendering!
        ModuleData decoded = BinaryModuleCodec.decodeWithLegacyBusTemplate(
                wtkFullCompressed, VeridisQuoBusConfig.fiveIsolatedBuses(stats.initialBpm()));

        double songSeconds = (decoded.lengthTicks() / (double) decoded.ppq()) * (60.0 / stats.initialBpm()) + 2.0;
        double renderSeconds = (maxSeconds > 0.0) ? Math.min(maxSeconds, songSeconds) : songSeconds;

        renderWav(decoded, cfg, null, renderSeconds, outDir.resolve("veridis_quo_mix.wav"));

        if (exportStems) {
            for (BusDef bus : decoded.buses()) {
                renderWav(decoded, cfg, bus.name(), renderSeconds,
                        outDir.resolve("veridis_quo_stem_" + bus.name() + ".wav"));
            }
        }
    }

    private static ModuleData stripProceduralSamplesForBudgetReport(ModuleData m) {
        ModuleData.Builder b = ModuleData.builder(m.title())
                .ppq(m.ppq())
                .tempoMap(m.tempoMap())
                .lengthTicks(m.lengthTicks());
        for (BusDef bus : m.buses()) b.addBus(BusDef.of(bus.index(), bus.name(), bus.initialGain()));
        for (var inst : m.instruments().values()) {
            if (inst.synthType() == willow.music.tracker.core.instrument.SynthType.SAMPLER) {
                // Represent procedural drum as lightweight BASIC/seed spec in pure-synth budget measurement
                b.addInstrument(willow.music.tracker.core.instrument.InstrumentDef.builder(inst.id())
                        .name(inst.name())
                        .chokeGroup(inst.chokeGroup())
                        .build());
            } else {
                b.addInstrument(inst);
            }
        }
        for (TrackDef t : m.tracks()) b.addTrack(t);
        for (var p : m.patterns().values()) b.addPattern(p);
        for (var a : m.arrangement()) b.addArrangement(a);
        for (var c : m.automations()) b.addAutomation(c);
        return b.build();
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
