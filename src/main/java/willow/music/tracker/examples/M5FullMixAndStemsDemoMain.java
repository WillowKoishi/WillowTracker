package willow.music.tracker.examples;

import willow.music.tracker.api.EngineConfig;
import willow.music.tracker.core.WillowTrackerPlayer;
import willow.music.tracker.core.automation.AutomationCurve;
import willow.music.tracker.core.instrument.InstrumentDef;
import willow.music.tracker.core.sequencer.ArrangementEntry;
import willow.music.tracker.core.sequencer.BusDef;
import willow.music.tracker.core.sequencer.ModuleData;
import willow.music.tracker.core.sequencer.Pattern;
import willow.music.tracker.core.sequencer.TrackDef;
import willow.music.tracker.io.WavWriter;
import willow.music.tracker.presets.ProceduralPercussion;
import willow.music.tracker.presets.VeridisQuoBusConfig;
import willow.music.tracker.presets.VeridisQuoPresets;

import java.nio.file.Path;

/**
 * M5 Full-Engine Original Showcase rendering ALL 10 Veridis Quo sound-design presets
 * across the 5 isolated DSP buses with cross-pattern logarithmic filter cutoff automation:
 * exports Full Mix + 5 independent Bus Stems + Percussion Solo WAV.
 */
public final class M5FullMixAndStemsDemoMain {

    private static final int PPQ = 960;
    private static final long BEAT = PPQ;
    private static final long BAR = BEAT * 4;
    private static final long EIGHTH = BEAT / 2;
    private static final long SIXTEENTH = BEAT / 4;
    private static final double BPM = 107.0;

    public static void main(String[] args) throws Exception {
        Path outDir = args.length > 0 ? Path.of(args[0]) : Path.of("build/demos");
        EngineConfig cfg = EngineConfig.defaults();
        ModuleData song = buildOriginalFullShowcase(cfg.sampleRate(), cfg.masterSeed(), false);

        renderMix(song, cfg, null, outDir.resolve("m5_full_mix.wav"));
        renderMix(song, cfg, VeridisQuoBusConfig.BUS_MELODY, outDir.resolve("m5_stem_melody.wav"));
        renderMix(song, cfg, VeridisQuoBusConfig.BUS_HARMONY, outDir.resolve("m5_stem_harmony.wav"));
        renderMix(song, cfg, VeridisQuoBusConfig.BUS_BASS, outDir.resolve("m5_stem_bass.wav"));
        renderMix(song, cfg, VeridisQuoBusConfig.BUS_MODULATION, outDir.resolve("m5_stem_modulation.wav"));
        renderMix(song, cfg, VeridisQuoBusConfig.BUS_RHYTHM, outDir.resolve("m5_stem_rhythm.wav"));
    }

    public static ModuleData buildOriginalFullShowcase(int sampleRate, long seed, boolean loop) {
        InstrumentDef flute = VeridisQuoPresets.fmFlute();
        InstrumentDef pipes = VeridisQuoPresets.fmPipes();
        InstrumentDef bass = VeridisQuoPresets.analogBass();
        InstrumentDef arp = VeridisQuoPresets.resonantArp();
        InstrumentDef pad = VeridisQuoPresets.phaserPad();
        InstrumentDef kick = ProceduralPercussion.kick(sampleRate, seed);
        InstrumentDef snare = ProceduralPercussion.snare(sampleRate, seed);
        InstrumentDef ch = ProceduralPercussion.closedHat(sampleRate, seed);
        InstrumentDef oh = ProceduralPercussion.openHat(sampleRate, seed);
        InstrumentDef aux = ProceduralPercussion.auxTransition(sampleRate, seed);

        // Original 4-bar chord & lead progression (Dm7 - Bbmaj7 - Gm7 - A7)
        Pattern pipesPat = Pattern.builder("pipes_4bar", BAR * 4)
                .addNote(0, BAR - 60, 62, 0.78f).addNote(0, BAR - 60, 65, 0.75f).addNote(0, BAR - 60, 69, 0.74f).addNote(0, BAR - 60, 72, 0.70f)
                .addNote(BAR, BAR - 60, 58, 0.78f).addNote(BAR, BAR - 60, 62, 0.75f).addNote(BAR, BAR - 60, 65, 0.74f).addNote(BAR, BAR - 60, 69, 0.70f)
                .addNote(BAR * 2, BAR - 60, 55, 0.78f).addNote(BAR * 2, BAR - 60, 58, 0.75f).addNote(BAR * 2, BAR - 60, 62, 0.74f).addNote(BAR * 2, BAR - 60, 65, 0.70f)
                .addNote(BAR * 3, BAR - 60, 57, 0.78f).addNote(BAR * 3, BAR - 60, 61, 0.75f).addNote(BAR * 3, BAR - 60, 64, 0.74f).addNote(BAR * 3, BAR - 60, 67, 0.70f)
                .build();

        Pattern flutePat = Pattern.builder("flute_4bar", BAR * 4)
                .addNote(0, BEAT * 2 - 40, 74, 0.86f)
                .addNote(BEAT * 2, BEAT, 77, 0.82f)
                .addNote(BEAT * 3, BEAT - 40, 76, 0.80f)
                .addNote(BAR, BEAT * 2 - 40, 70, 0.85f)
                .addNote(BAR + BEAT * 2, BEAT * 2 - 40, 74, 0.82f)
                .addNote(BAR * 2, BEAT, 67, 0.82f)
                .addNote(BAR * 2 + BEAT, BEAT, 70, 0.85f)
                .addNote(BAR * 2 + BEAT * 2, BEAT * 2 - 40, 72, 0.84f)
                .addNote(BAR * 3, BEAT * 2 - 40, 73, 0.86f)
                .addNote(BAR * 3 + BEAT * 2, BEAT * 2 - 60, 74, 0.84f)
                .build();

        Pattern bassPat = Pattern.builder("bass_4bar", BAR * 4)
                .addNote(0, BEAT * 2 - 40, 38, 0.90f).addNote(BEAT * 2, BEAT * 2 - 40, 45, 0.82f)
                .addNote(BAR, BEAT * 2 - 40, 34, 0.90f).addNote(BAR + BEAT * 2, BEAT * 2 - 40, 41, 0.82f)
                .addNote(BAR * 2, BEAT * 2 - 40, 31, 0.90f).addNote(BAR * 2 + BEAT * 2, BEAT * 2 - 40, 38, 0.82f)
                .addNote(BAR * 3, BEAT * 2 - 40, 33, 0.90f).addNote(BAR * 3 + BEAT * 2, BEAT * 2 - 40, 45, 0.85f)
                .build();

        int[] arpSeq = {50, 57, 62, 65, 69, 65, 62, 57};
        Pattern.Builder arpB = Pattern.builder("arp_1bar", BAR);
        for (int s = 0; s < 16; s++) {
            arpB.addNote(s * SIXTEENTH, SIXTEENTH - 30, arpSeq[s % arpSeq.length], (s % 4 == 0) ? 0.85f : 0.65f);
        }
        Pattern arpPat = arpB.build();

        Pattern padPat = Pattern.builder("pad_4bar", BAR * 4)
                .addNote(0, BAR * 2 - 60, 50, 0.78f).addNote(0, BAR * 2 - 60, 57, 0.75f).addNote(0, BAR * 2 - 60, 62, 0.72f)
                .addNote(BAR * 2, BAR * 2 - 60, 46, 0.78f).addNote(BAR * 2, BAR * 2 - 60, 53, 0.75f).addNote(BAR * 2, BAR * 2 - 60, 58, 0.72f)
                .build();

        Pattern kickPat = Pattern.builder("kick_1bar", BAR)
                .addNote(0, EIGHTH, 36, 0.95f)
                .addNote(BEAT, EIGHTH, 36, 0.92f)
                .addNote(BEAT * 2, EIGHTH, 36, 0.95f)
                .addNote(BEAT * 3, EIGHTH, 36, 0.92f)
                .build();

        Pattern snarePat = Pattern.builder("snare_1bar", BAR)
                .addNote(BEAT, EIGHTH, 38, 0.85f)
                .addNote(BEAT * 3, EIGHTH, 38, 0.88f)
                .build();

        Pattern.Builder chB = Pattern.builder("ch_1bar", BAR);
        for (int i = 0; i < 8; i++) {
            if (i != 3 && i != 7) {
                chB.addNote(i * EIGHTH, SIXTEENTH, 42, (i % 2 == 0) ? 0.70f : 0.48f);
            }
        }
        Pattern chPat = chB.build();

        Pattern ohPat = Pattern.builder("oh_1bar", BAR)
                .addNote(3 * EIGHTH, BEAT, 46, 0.72f)
                .addNote(7 * EIGHTH, EIGHTH, 46, 0.72f)
                .build();

        Pattern auxPat = Pattern.builder("aux_1bar", BAR)
                .addNote(0, BAR - 40, 60, 0.70f)
                .build();

        long totalTicks = BAR * 8;
        // Cross-pattern logarithmic cutoff sweep on Track 3 (Resonant Arp): 400 Hz -> 3200 Hz -> 800 Hz
        AutomationCurve arpCutoffSweep = AutomationCurve.trackFilterCutoff(3)
                .log(0L, 400.0f)
                .log(BAR * 4, 3200.0f)
                .log(BAR * 8, 800.0f)
                .build();

        ModuleData.Builder mb = ModuleData.builder("WillowTracker M5 5-Bus Full Showcase")
                .ppq(PPQ)
                .bpm(BPM);

        for (BusDef bus : VeridisQuoBusConfig.fiveIsolatedBuses(BPM)) {
            mb.addBus(bus);
        }

        mb.addInstrument(flute).addInstrument(pipes).addInstrument(bass)
                .addInstrument(arp).addInstrument(pad)
                .addInstrument(kick).addInstrument(snare).addInstrument(ch).addInstrument(oh).addInstrument(aux)
                .addTrack(new TrackDef(0, "FM Flute", VeridisQuoBusConfig.BUS_MELODY, flute.id(), 0.88f, 0.05f, 2))
                .addTrack(new TrackDef(1, "FM Pipes", VeridisQuoBusConfig.BUS_HARMONY, pipes.id(), 0.85f, -0.10f, 6))
                .addTrack(new TrackDef(2, "Analog Bass", VeridisQuoBusConfig.BUS_BASS, bass.id(), 0.90f, 0.0f, 1))
                .addTrack(new TrackDef(3, "Resonant Arp", VeridisQuoBusConfig.BUS_MODULATION, arp.id(), 0.70f, 0.18f, 2))
                .addTrack(new TrackDef(4, "Phaser Pad", VeridisQuoBusConfig.BUS_MODULATION, pad.id(), 0.75f, -0.12f, 8))
                .addTrack(new TrackDef(5, "Kick", VeridisQuoBusConfig.BUS_RHYTHM, kick.id(), 0.95f, 0.0f, 1))
                .addTrack(new TrackDef(6, "Snare/Clap", VeridisQuoBusConfig.BUS_RHYTHM, snare.id(), 0.80f, 0.0f, 2))
                .addTrack(new TrackDef(7, "Closed Hat", VeridisQuoBusConfig.BUS_RHYTHM, ch.id(), 0.65f, -0.18f, 2))
                .addTrack(new TrackDef(8, "Open Hat", VeridisQuoBusConfig.BUS_RHYTHM, oh.id(), 0.68f, -0.18f, 2))
                .addTrack(new TrackDef(9, "Aux/Transition", VeridisQuoBusConfig.BUS_MODULATION, aux.id(), 0.55f, 0.0f, 4))
                .addPattern(flutePat).addPattern(pipesPat).addPattern(bassPat)
                .addPattern(arpPat).addPattern(padPat)
                .addPattern(kickPat).addPattern(snarePat).addPattern(chPat).addPattern(ohPat).addPattern(auxPat)
                .addArrangement(ArrangementEntry.repeat(0, flutePat.id(), 0, 2))
                .addArrangement(ArrangementEntry.repeat(1, pipesPat.id(), 0, 2))
                .addArrangement(ArrangementEntry.repeat(2, bassPat.id(), 0, 2))
                .addArrangement(ArrangementEntry.repeat(3, arpPat.id(), 0, 8))
                .addArrangement(ArrangementEntry.repeat(4, padPat.id(), 0, 2))
                .addArrangement(ArrangementEntry.repeat(5, kickPat.id(), 0, 8))
                .addArrangement(ArrangementEntry.repeat(6, snarePat.id(), 0, 8))
                .addArrangement(ArrangementEntry.repeat(7, chPat.id(), 0, 8))
                .addArrangement(ArrangementEntry.repeat(8, ohPat.id(), 0, 8))
                .addArrangement(ArrangementEntry.of(9, auxPat.id(), BAR * 3))
                .addAutomation(arpCutoffSweep)
                .lengthTicks(totalTicks);

        if (loop) {
            mb.loop(0L, totalTicks);
        }
        return mb.build();
    }

    private static void renderMix(ModuleData song, EngineConfig cfg, String soloBusOrNull, Path outPath) throws Exception {
        WillowTrackerPlayer player = new WillowTrackerPlayer(song, cfg);
        if (soloBusOrNull != null) {
            for (BusDef bus : song.buses()) {
                player.setBusGain(bus.name(), bus.name().equals(soloBusOrNull) ? 1.0f : 0.0f, 0.0f);
            }
        }
        double seconds = (song.lengthTicks() / (double) song.ppq()) * (60.0 / BPM) + 1.8;
        int totalFrames = (int) Math.ceil(seconds * cfg.sampleRate());
        float[] l = new float[totalFrames];
        float[] r = new float[totalFrames];
        int block = cfg.internalBlockSize();
        for (int pos = 0; pos < totalFrames; pos += block) {
            player.render(l, r, pos, Math.min(block, totalFrames - pos));
        }
        float peak = 0.0f;
        for (int i = 0; i < totalFrames; i++) {
            peak = Math.max(peak, Math.max(Math.abs(l[i]), Math.abs(r[i])));
        }
        WavWriter.writePcm16(outPath, l, r, totalFrames, cfg.sampleRate());
        System.out.printf("Rendered %s (%d frames, %.2fs @ %d Hz, peak=%.4f)%n",
                outPath.toAbsolutePath(), totalFrames, seconds, cfg.sampleRate(), peak);
    }
}
