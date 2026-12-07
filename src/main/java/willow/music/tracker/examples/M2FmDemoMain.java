package willow.music.tracker.examples;

import willow.music.tracker.api.EngineConfig;
import willow.music.tracker.core.WillowTrackerPlayer;
import willow.music.tracker.core.instrument.InstrumentDef;
import willow.music.tracker.core.sequencer.ArrangementEntry;
import willow.music.tracker.core.sequencer.BusDef;
import willow.music.tracker.core.sequencer.ModuleData;
import willow.music.tracker.core.sequencer.Pattern;
import willow.music.tracker.core.sequencer.TrackDef;
import willow.music.tracker.io.WavWriter;
import willow.music.tracker.presets.VeridisQuoPresets;

import java.nio.file.Path;

/**
 * M2 Patch Demo renderer producing isolated dry WAV demos for FM Flute and FM Pipes
 * (including 3-note, 4-note, and 6-note single-track polyphonic chord tests).
 */
public final class M2FmDemoMain {

    private static final int PPQ = 960;
    private static final long BEAT = PPQ;
    private static final long BAR = BEAT * 4;

    public static void main(String[] args) throws Exception {
        Path outDir = args.length > 0 ? Path.of(args[0]) : Path.of("build/demos");

        renderFluteDemo(outDir.resolve("m2_fm_flute.wav"));
        renderPipesDemo(outDir.resolve("m2_fm_pipes.wav"));
    }

    private static void renderFluteDemo(Path path) throws Exception {
        InstrumentDef flute = VeridisQuoPresets.fmFlute();
        // Original audition phrase with both short articulations and long vibrato notes
        Pattern pat = Pattern.builder("flute_audition", BAR * 4)
                .addNote(0, BEAT * 2 - 40, 74, 0.85f)              // D5 (held -> vibrato enters after 180ms)
                .addNote(BEAT * 2, BEAT, 76, 0.80f)                // E5
                .addNote(BEAT * 3, BEAT - 40, 77, 0.82f)           // F5
                .addNote(BAR, BEAT * 3 - 40, 81, 0.88f)            // A5 (long sustained vibrato)
                .addNote(BAR + BEAT * 3, BEAT - 40, 79, 0.78f)     // G5
                .addNote(BAR * 2, BEAT * 2 - 40, 77, 0.82f)        // F5
                .addNote(BAR * 2 + BEAT * 2, BEAT * 2 - 40, 76, 0.80f) // E5
                .addNote(BAR * 3, BAR - 60, 74, 0.86f)             // D5 (long release)
                .build();

        ModuleData mod = ModuleData.builder("M2 FM Flute Audition")
                .ppq(PPQ)
                .bpm(107.0)
                .addBus(BusDef.of(0, "melody"))
                .addInstrument(flute)
                .addTrack(TrackDef.of(0, "FM Flute", "melody", flute.id(), 2))
                .addPattern(pat)
                .addArrangement(ArrangementEntry.of(0, pat.id(), 0))
                .lengthTicks(BAR * 4)
                .build();

        renderToWav(mod, 107.0, path);
    }

    private static void renderPipesDemo(Path path) throws Exception {
        InstrumentDef pipes = VeridisQuoPresets.fmPipes();
        // Auditioning 3-note triad, 4-note seventh, 6-note rich voicing on ONE polyphonic track
        Pattern pat = Pattern.builder("pipes_audition", BAR * 4)
                // Bar 1: 3-note Dm triad (D4, F4, A4)
                .addNote(0, BAR - 60, 62, 0.80f)
                .addNote(0, BAR - 60, 65, 0.78f)
                .addNote(0, BAR - 60, 69, 0.78f)
                // Bar 2: 4-note Bbmaj7 (Bb3, D4, F4, A4)
                .addNote(BAR, BAR - 60, 58, 0.80f)
                .addNote(BAR, BAR - 60, 62, 0.76f)
                .addNote(BAR, BAR - 60, 65, 0.76f)
                .addNote(BAR, BAR - 60, 69, 0.74f)
                // Bar 3: 6-note Gm9 organ voicing (G3, D4, F4, A4, Bb4, D5)
                .addNote(BAR * 2, BAR - 60, 55, 0.82f)
                .addNote(BAR * 2, BAR - 60, 62, 0.74f)
                .addNote(BAR * 2, BAR - 60, 65, 0.72f)
                .addNote(BAR * 2, BAR - 60, 69, 0.70f)
                .addNote(BAR * 2, BAR - 60, 70, 0.70f)
                .addNote(BAR * 2, BAR - 60, 74, 0.68f)
                // Bar 4: 6-note A7sus4 -> resolved cadence voicing (A3, E4, G4, A4, C#5, E5)
                .addNote(BAR * 3, BAR - 60, 57, 0.82f)
                .addNote(BAR * 3, BAR - 60, 64, 0.74f)
                .addNote(BAR * 3, BAR - 60, 67, 0.72f)
                .addNote(BAR * 3, BAR - 60, 69, 0.70f)
                .addNote(BAR * 3, BAR - 60, 73, 0.70f)
                .addNote(BAR * 3, BAR - 60, 76, 0.68f)
                .build();

        ModuleData mod = ModuleData.builder("M2 FM Pipes Polyphony Audition")
                .ppq(PPQ)
                .bpm(107.0)
                .addBus(BusDef.of(0, "harmony"))
                .addInstrument(pipes)
                .addTrack(TrackDef.of(0, "FM Pipes", "harmony", pipes.id(), 6))
                .addPattern(pat)
                .addArrangement(ArrangementEntry.of(0, pat.id(), 0))
                .lengthTicks(BAR * 4)
                .build();

        renderToWav(mod, 107.0, path);
    }

    private static void renderToWav(ModuleData mod, double bpm, Path path) throws Exception {
        EngineConfig cfg = EngineConfig.defaults();
        WillowTrackerPlayer player = new WillowTrackerPlayer(mod, cfg);
        double seconds = (mod.lengthTicks() / (double) mod.ppq()) * (60.0 / bpm) + 0.8;
        int totalFrames = (int) Math.ceil(seconds * cfg.sampleRate());
        float[] left = new float[totalFrames];
        float[] right = new float[totalFrames];

        int block = cfg.internalBlockSize();
        for (int pos = 0; pos < totalFrames; pos += block) {
            int n = Math.min(block, totalFrames - pos);
            player.render(left, right, pos, n);
        }

        float peak = 0.0f;
        for (int i = 0; i < totalFrames; i++) {
            peak = Math.max(peak, Math.max(Math.abs(left[i]), Math.abs(right[i])));
        }
        WavWriter.writePcm16(path, left, right, totalFrames, cfg.sampleRate());
        System.out.printf("Rendered %s (%d frames, %.2fs @ %d Hz, peak=%.4f)%n",
                path.toAbsolutePath(), totalFrames, seconds, cfg.sampleRate(), peak);
    }
}
