package willow.music.tracker.examples;

import willow.music.tracker.api.EngineConfig;
import willow.music.tracker.core.WillowTrackerPlayer;
import willow.music.tracker.core.instrument.AdsrParams;
import willow.music.tracker.core.instrument.InstrumentDef;
import willow.music.tracker.core.instrument.SampleData;
import willow.music.tracker.core.instrument.SamplerPatchDef;
import willow.music.tracker.core.sequencer.ArrangementEntry;
import willow.music.tracker.core.sequencer.BusDef;
import willow.music.tracker.core.sequencer.ModuleData;
import willow.music.tracker.core.sequencer.Pattern;
import willow.music.tracker.core.sequencer.TrackDef;
import willow.music.tracker.io.WavWriter;
import willow.music.tracker.presets.VeridisQuoPresets;

import java.nio.file.Path;

/**
 * M3 Patch Demo renderer producing isolated WAV demos for Analog Bass, Resonant Arp,
 * Phaser Pad (dry), and a memory-resident looped Sampler instrument.
 */
public final class M3SubtractiveSamplerDemoMain {

    private static final int PPQ = 960;
    private static final long BEAT = PPQ;
    private static final long BAR = BEAT * 4;
    private static final long SIXTEENTH = BEAT / 4;

    public static void main(String[] args) throws Exception {
        Path outDir = args.length > 0 ? Path.of(args[0]) : Path.of("build/demos");

        renderBassDemo(outDir.resolve("m3_analog_bass.wav"));
        renderArpDemo(outDir.resolve("m3_resonant_arp.wav"));
        renderPadDryDemo(outDir.resolve("m3_phaser_pad_dry.wav"));
        renderSamplerLoopDemo(outDir.resolve("m3_sampler_loop.wav"));
    }

    private static void renderBassDemo(Path path) throws Exception {
        InstrumentDef bass = VeridisQuoPresets.analogBass();
        Pattern pat = Pattern.builder("bass_audition", BAR * 4)
                .addNote(0, BEAT * 2 - 40, 38, 0.92f)
                .addNote(BEAT * 2, BEAT, 45, 0.85f)
                .addNote(BEAT * 3, BEAT - 40, 38, 0.88f)
                .addNote(BAR, BEAT * 2 - 40, 34, 0.92f)
                .addNote(BAR + BEAT * 2, BEAT * 2 - 40, 41, 0.85f)
                .addNote(BAR * 2, BEAT * 2 - 40, 31, 0.92f)
                .addNote(BAR * 2 + BEAT * 2, BEAT * 2 - 40, 38, 0.86f)
                .addNote(BAR * 3, BEAT * 2 - 40, 33, 0.92f)
                .addNote(BAR * 3 + BEAT * 2, BEAT * 2 - 40, 45, 0.88f)
                .build();

        ModuleData mod = ModuleData.builder("M3 Analog Bass Audition")
                .ppq(PPQ).bpm(107.0)
                .addBus(BusDef.of(0, "bass"))
                .addInstrument(bass)
                .addTrack(TrackDef.of(0, "Analog Bass", "bass", bass.id(), 1))
                .addPattern(pat)
                .addArrangement(ArrangementEntry.of(0, pat.id(), 0))
                .lengthTicks(BAR * 4)
                .build();
        render(mod, 107.0, path);
    }

    private static void renderArpDemo(Path path) throws Exception {
        InstrumentDef arp = VeridisQuoPresets.resonantArp();
        int[] notes = {50, 57, 62, 65, 69, 65, 62, 57, 46, 53, 58, 62, 65, 62, 58, 53};
        Pattern.Builder pb = Pattern.builder("arp_audition", BAR * 2);
        for (int step = 0; step < 32; step++) {
            pb.addNote(step * SIXTEENTH, SIXTEENTH - 30, notes[step % notes.length], (step % 4 == 0) ? 0.9f : 0.72f);
        }
        Pattern pat = pb.build();

        ModuleData mod = ModuleData.builder("M3 Resonant Arp Audition")
                .ppq(PPQ).bpm(107.0)
                .addBus(BusDef.of(0, "modulation"))
                .addInstrument(arp)
                .addTrack(TrackDef.of(0, "Resonant Arp", "modulation", arp.id(), 2))
                .addPattern(pat)
                .addArrangement(ArrangementEntry.of(0, pat.id(), 0))
                .lengthTicks(BAR * 2)
                .build();
        render(mod, 107.0, path);
    }

    private static void renderPadDryDemo(Path path) throws Exception {
        InstrumentDef pad = VeridisQuoPresets.phaserPad();
        Pattern pat = Pattern.builder("pad_audition", BAR * 4)
                .addNote(0, BAR * 2 - 60, 50, 0.80f)
                .addNote(0, BAR * 2 - 60, 57, 0.78f)
                .addNote(0, BAR * 2 - 60, 62, 0.76f)
                .addNote(0, BAR * 2 - 60, 65, 0.74f)
                .addNote(BAR * 2, BAR * 2 - 60, 46, 0.80f)
                .addNote(BAR * 2, BAR * 2 - 60, 53, 0.78f)
                .addNote(BAR * 2, BAR * 2 - 60, 58, 0.76f)
                .addNote(BAR * 2, BAR * 2 - 60, 62, 0.74f)
                .build();

        ModuleData mod = ModuleData.builder("M3 Phaser Pad Dry Audition")
                .ppq(PPQ).bpm(107.0)
                .addBus(BusDef.of(0, "modulation"))
                .addInstrument(pad)
                .addTrack(TrackDef.of(0, "Phaser Pad", "modulation", pad.id(), 8))
                .addPattern(pat)
                .addArrangement(ArrangementEntry.of(0, pat.id(), 0))
                .lengthTicks(BAR * 4)
                .build();
        render(mod, 107.0, path);
    }

    private static void renderSamplerLoopDemo(Path path) throws Exception {
        // Synthesize an original looped harmonic wave table sample in memory (root C4 = 261.6256 Hz)
        int sr = 48_000;
        int period = (int) Math.round(sr / 261.6255653); // exact 1-period loop
        int len = period * 8;
        float[] pcmL = new float[len];
        float[] pcmR = new float[len];
        for (int i = 0; i < len; i++) {
            double ph = (i % period) / (double) period;
            double s = 0.65 * Math.sin(2.0 * Math.PI * ph)
                    + 0.25 * Math.sin(4.0 * Math.PI * ph)
                    + 0.10 * Math.sin(6.0 * Math.PI * ph + 0.4);
            pcmL[i] = (float) s;
            pcmR[i] = (float) (0.65 * Math.sin(2.0 * Math.PI * ph + 0.08) + 0.25 * Math.sin(4.0 * Math.PI * ph));
        }
        SampleData sample = SampleData.stereoLooped("bell_loop", pcmL, pcmR, sr, 60, period, period * 7);
        InstrumentDef sampler = InstrumentDef.builder("demo_sampler")
                .name("Looped Stereo Sampler")
                .samplerPatch(SamplerPatchDef.pitched(sample, AdsrParams.of(15.0f, 120.0f, 0.75f, 200.0f), null))
                .gain(0.75f)
                .build();

        Pattern pat = Pattern.builder("samp", BAR * 2)
                .addNote(0, BEAT * 2, 60, 0.85f)
                .addNote(BEAT * 2, BEAT * 2, 64, 0.85f)
                .addNote(BAR, BEAT * 2, 67, 0.85f)
                .addNote(BAR + BEAT * 2, BEAT * 2, 72, 0.90f)
                .build();

        ModuleData mod = ModuleData.builder("M3 Sampler Loop Audition")
                .ppq(PPQ).bpm(120.0)
                .addBus(BusDef.of(0, "main"))
                .addInstrument(sampler)
                .addTrack(TrackDef.of(0, "Sampler", "main", sampler.id(), 4))
                .addPattern(pat)
                .addArrangement(ArrangementEntry.of(0, pat.id(), 0))
                .lengthTicks(BAR * 2)
                .build();
        render(mod, 120.0, path);
    }

    private static void render(ModuleData mod, double bpm, Path path) throws Exception {
        EngineConfig cfg = EngineConfig.defaults();
        WillowTrackerPlayer player = new WillowTrackerPlayer(mod, cfg);
        double seconds = (mod.lengthTicks() / (double) mod.ppq()) * (60.0 / bpm) + 0.9;
        int totalFrames = (int) Math.ceil(seconds * cfg.sampleRate());
        float[] left = new float[totalFrames];
        float[] right = new float[totalFrames];
        int block = cfg.internalBlockSize();
        for (int pos = 0; pos < totalFrames; pos += block) {
            player.render(left, right, pos, Math.min(block, totalFrames - pos));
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
