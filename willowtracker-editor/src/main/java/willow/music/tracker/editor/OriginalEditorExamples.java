package willow.music.tracker.editor;

import willow.music.tracker.core.automation.AutomationCurve;
import willow.music.tracker.core.dsp.EffectSpec;
import willow.music.tracker.core.instrument.AdsrParams;
import willow.music.tracker.core.instrument.FilterDef;
import willow.music.tracker.core.instrument.FilterMode;
import willow.music.tracker.core.instrument.FmOperatorDef;
import willow.music.tracker.core.instrument.FmPatchDef;
import willow.music.tracker.core.instrument.InstrumentDef;
import willow.music.tracker.core.instrument.LfoParams;
import willow.music.tracker.core.instrument.MultiStageEnvelopeParams;
import willow.music.tracker.core.instrument.SamplerPatchDef;
import willow.music.tracker.core.instrument.SubtractivePatchDef;
import willow.music.tracker.core.instrument.VoiceMode;
import willow.music.tracker.core.instrument.Waveform;
import willow.music.tracker.core.sequencer.ArrangementEntry;
import willow.music.tracker.core.sequencer.BusDef;
import willow.music.tracker.core.sequencer.ModuleData;
import willow.music.tracker.core.sequencer.Pattern;
import willow.music.tracker.core.sequencer.TrackDef;
import willow.music.tracker.model.ModelDefaults;
import willow.music.tracker.model.ModuleMetadata;
import willow.music.tracker.model.ParameterRegistry;
import willow.music.tracker.model.ParameterTarget;
import willow.music.tracker.model.ProceduralAssetSpec;
import willow.music.tracker.model.RenderIntent;

import java.util.List;

/**
 * Pure original built-in starter templates for the WillowTracker Desktop Editor.
 * Contains zero third-party compositions and zero song-specific Java preset dependencies.
 */
public final class OriginalEditorExamples {

    private static final int PPQ = ModelDefaults.DEFAULT_PPQ;
    private static final long BEAT = PPQ;
    private static final long BAR = BEAT * 4;
    private static final long EIGHTH = BEAT / 2;
    private static final long SIXTEENTH = BEAT / 4;

    private OriginalEditorExamples() {
    }

    /** Clean empty project for starting a new composition from scratch. */
    public static ModuleData emptyProject() {
        InstrumentDef starter = InstrumentDef.builder("init_pulse")
                .name("Init Pulse")
                .waveform(Waveform.PULSE)
                .pulseDuty(0.40f)
                .gain(0.50f)
                .ampEnvelope(AdsrParams.of(5.0f, 150.0f, 0.70f, 120.0f))
                .voiceMode(VoiceMode.POLY)
                .build();
        Pattern empty = Pattern.builder("pat_0", BAR * 4).build();
        return ModuleData.builder("Untitled Project")
                .metadata(ModuleMetadata.of("", "", "new-project"))
                .ppq(PPQ)
                .bpm(120.0)
                .addBus(BusDef.of(0, "main"))
                .addInstrument(starter)
                .addTrack(TrackDef.withId("trk_main", 0, "Track 1", "main", starter.id(), 0.85f, 0.0f, 8))
                .addPattern(empty)
                .addArrangement(ArrangementEntry.of(0, empty.id(), 0L))
                .lengthTicks(BAR * 4)
                .loop(0L, BAR * 4)
                .build();
    }

    /**
     * Original 8-bar, 10-track, 5-bus self-contained showcase exercising FM, Subtractive,
     * declarative procedural drums, isolated bus DSP chains, and stable-ID automation.
     */
    public static ModuleData originalFiveBusShowcase(int sampleRate, long seed, boolean loop) {
        double bpm = 112.0;

        MultiStageEnvelopeParams leadCarEnv = new MultiStageEnvelopeParams(
                0.0f, new float[]{12, 180, 120, 200}, new float[]{1.0f, 0.78f, 0.72f, 0.0f},
                new boolean[]{false, true, true, true});
        MultiStageEnvelopeParams leadModEnv = new MultiStageEnvelopeParams(
                0.0f, new float[]{6, 220, 100, 180}, new float[]{1.0f, 0.42f, 0.35f, 0.0f},
                new boolean[]{false, true, true, true});
        InstrumentDef fmLead = InstrumentDef.builder("orig_fm_lead")
                .name("FM 笛音主奏")
                .fmPatch(FmPatchDef.builder()
                        .algorithmHint(5)
                        .operator(0, FmOperatorDef.builder().enabled(true).ratio(1.0).outputLevel(0.90f).envelope(leadCarEnv).build())
                        .operator(1, FmOperatorDef.builder().enabled(true).ratio(2.0).outputLevel(0.50f).feedbackIndexRad(0.20f).envelope(leadModEnv).build())
                        .connect(1, 0, 1.25f).carrier(0, 1.0f)
                        .vibrato(new LfoParams(4.8f, 0.05f, 0.0f, 180.0f))
                        .build())
                .gain(0.76f).voiceMode(VoiceMode.POLY).build();

        MultiStageEnvelopeParams chordEnv = new MultiStageEnvelopeParams(
                0.0f, new float[]{22, 260, 160, 280}, new float[]{1.0f, 0.82f, 0.76f, 0.0f},
                new boolean[]{false, true, true, true});
        InstrumentDef fmChords = InstrumentDef.builder("orig_fm_chords")
                .name("FM 管风琴和弦")
                .fmPatch(FmPatchDef.builder()
                        .algorithmHint(5)
                        .operator(0, FmOperatorDef.builder().enabled(true).ratio(1.0).outputLevel(0.84f).envelope(chordEnv).build())
                        .operator(1, FmOperatorDef.builder().enabled(true).ratio(3.0).outputLevel(0.38f).envelope(chordEnv).build())
                        .connect(1, 0, 0.90f).carrier(0, 1.0f)
                        .build())
                .gain(0.66f).voiceMode(VoiceMode.POLY).build();

        InstrumentDef analogBass = InstrumentDef.builder("orig_analog_bass")
                .name("模拟低音 Bass")
                .subtractivePatch(SubtractivePatchDef.builder()
                        .osc(0, SubtractivePatchDef.OscSlot.of(Waveform.SAW, 0.65f, 0.5f, 0, 0.0f))
                        .osc(1, SubtractivePatchDef.OscSlot.of(Waveform.PULSE, 0.45f, 0.38f, -1, 4.0f))
                        .ampEnvelope(AdsrParams.of(4, 160, 0.72f, 90))
                        .filter(FilterDef.of(FilterMode.LPF24, 920.0f, 1.5f, AdsrParams.of(4, 190, 0.25f, 90), 1.6f, 0.25f))
                        .drive(1.25f).build())
                .gain(0.76f).voiceMode(VoiceMode.MONO).portamentoMs(22.0f).build();

        InstrumentDef resonantArp = InstrumentDef.builder("orig_resonant_arp")
                .name("共振琶音 Arp")
                .subtractivePatch(SubtractivePatchDef.builder()
                        .osc(0, SubtractivePatchDef.OscSlot.of(Waveform.SAW, 0.62f, 0.5f, 0, -5.0f))
                        .osc(1, SubtractivePatchDef.OscSlot.of(Waveform.PULSE, 0.48f, 0.35f, 0, 5.0f))
                        .ampEnvelope(AdsrParams.of(2, 95, 0.14f, 55))
                        .filter(FilterDef.of(FilterMode.LPF12, 900.0f, 2.0f, AdsrParams.of(2, 120, 0.15f, 60), 1.5f, 0.30f))
                        .build())
                .gain(0.68f).voiceMode(VoiceMode.POLY).build();

        InstrumentDef warmPad = InstrumentDef.builder("orig_warm_pad")
                .name("宽广铺底 Pad")
                .subtractivePatch(SubtractivePatchDef.builder()
                        .osc(0, SubtractivePatchDef.OscSlot.of(Waveform.SAW, 0.50f, 0.5f, 0, -8.0f))
                        .osc(1, SubtractivePatchDef.OscSlot.of(Waveform.SAW, 0.50f, 0.5f, 0, 8.0f))
                        .ampEnvelope(AdsrParams.of(110, 280, 0.80f, 360))
                        .filter(FilterDef.of(FilterMode.LPF12, 1750.0f, 1.1f))
                        .build())
                .gain(0.60f).voiceMode(VoiceMode.POLY).build();

        ProceduralAssetSpec kickSpec = ProceduralAssetSpec.kick("orig_kick_asset", seed, 140, 50, 20, 210);
        ProceduralAssetSpec snareSpec = ProceduralAssetSpec.snare("orig_snare_asset", seed);
        ProceduralAssetSpec chSpec = ProceduralAssetSpec.closedHat("orig_ch_asset", seed);
        ProceduralAssetSpec ohSpec = ProceduralAssetSpec.openHat("orig_oh_asset", seed);
        ProceduralAssetSpec sweepSpec = ProceduralAssetSpec.noiseSweep("orig_sweep_asset", seed, 2200, 320, 7680);

        InstrumentDef kick = InstrumentDef.builder("orig_kick").name("程序底鼓 Kick")
                .samplerPatch(SamplerPatchDef.proceduralOneShot(kickSpec.id(), AdsrParams.of(0, 440, 1.0f, 18)))
                .gain(1.15f).voiceMode(VoiceMode.MONO).build();
        InstrumentDef snare = InstrumentDef.builder("orig_snare").name("程序军鼓 Snare")
                .samplerPatch(SamplerPatchDef.proceduralOneShot(snareSpec.id(), AdsrParams.of(0, 300, 1.0f, 20)))
                .gain(0.82f).voiceMode(VoiceMode.POLY).build();
        InstrumentDef ch = InstrumentDef.builder("orig_ch").name("闭合踩镲 CH")
                .samplerPatch(SamplerPatchDef.proceduralOneShot(chSpec.id(), AdsrParams.of(0, 120, 1.0f, 10)))
                .gain(0.45f).chokeGroup(1).voiceMode(VoiceMode.POLY).build();
        InstrumentDef oh = InstrumentDef.builder("orig_oh").name("开放踩镲 OH")
                .samplerPatch(SamplerPatchDef.proceduralOneShot(ohSpec.id(), AdsrParams.of(0, 460, 1.0f, 20)))
                .gain(0.58f).chokeGroup(1).voiceMode(VoiceMode.POLY).build();
        InstrumentDef aux = InstrumentDef.builder("orig_aux").name("氛围扫频 Aux")
                .samplerPatch(SamplerPatchDef.proceduralOneShot(sweepSpec.id(), AdsrParams.of(10, 2100, 1.0f, 80)))
                .gain(0.56f).voiceMode(VoiceMode.POLY).build();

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
                .addNote(0, EIGHTH, 36, 0.95f).addNote(BEAT, EIGHTH, 36, 0.92f)
                .addNote(BEAT * 2, EIGHTH, 36, 0.95f).addNote(BEAT * 3, EIGHTH, 36, 0.92f)
                .build();
        Pattern snarePat = Pattern.builder("snare_1bar", BAR)
                .addNote(BEAT, EIGHTH, 38, 0.85f).addNote(BEAT * 3, EIGHTH, 38, 0.88f)
                .build();
        Pattern.Builder chB = Pattern.builder("ch_1bar", BAR);
        for (int i = 0; i < 8; i++) {
            if (i != 3 && i != 7) chB.addNote(i * EIGHTH, SIXTEENTH, 42, (i % 2 == 0) ? 0.70f : 0.48f);
        }
        Pattern chPat = chB.build();
        Pattern ohPat = Pattern.builder("oh_1bar", BAR)
                .addNote(3 * EIGHTH, BEAT, 46, 0.72f).addNote(7 * EIGHTH, EIGHTH, 46, 0.72f).build();
        Pattern auxPat = Pattern.builder("aux_1bar", BAR)
                .addNote(0, BAR - 40, 60, 0.70f).build();

        long totalTicks = BAR * 8;
        ModuleData.Builder mb = ModuleData.builder("WillowTracker Original 5-Bus Showcase")
                .metadata(ModuleMetadata.of("WillowKoishi", "MIT", "orig-showcase-01"))
                .renderIntent(RenderIntent.builder().masterSeed(seed).referenceSampleRate(sampleRate).build())
                .ppq(PPQ)
                .bpm(bpm)
                .addProceduralAsset(kickSpec).addProceduralAsset(snareSpec)
                .addProceduralAsset(chSpec).addProceduralAsset(ohSpec).addProceduralAsset(sweepSpec)
                .addBus(BusDef.withIdAndEffects("melody", 0, "melody", 1.0f, List.of(
                        new EffectSpec("mel_hpf", EffectSpec.Kind.HPF, 140),
                        new EffectSpec("mel_chorus", EffectSpec.Kind.CHORUS, 0.24, 16.0, 2.0, 0.22, 0.25),
                        new EffectSpec("mel_delay", EffectSpec.Kind.BPM_DELAY, bpm, 0.75, 0.5, 0.28, 6200, 0.18, 1),
                        new EffectSpec("mel_reverb", EffectSpec.Kind.REVERB, 2.4, 0.30, 0.24))))
                .addBus(BusDef.withIdAndEffects("harmony", 1, "harmony", 1.0f, List.of(
                        new EffectSpec("har_hpf", EffectSpec.Kind.HPF, 60),
                        new EffectSpec("har_reverb", EffectSpec.Kind.REVERB, 2.8, 0.32, 0.28))))
                .addBus(BusDef.withIdAndEffects("bass", 2, "bass", 1.0f, List.of(
                        new EffectSpec("bass_sat", EffectSpec.Kind.SATURATION, 1.30, 0.24, 1),
                        new EffectSpec("bass_lpf", EffectSpec.Kind.LPF, 1500))))
                .addBus(BusDef.withIdAndEffects("modulation", 3, "modulation", 1.0f, List.of(
                        new EffectSpec("mod_phaser", EffectSpec.Kind.PHASER, 6, 0.18, 260, 3400, 0.38, 0.42, 0.16),
                        new EffectSpec("mod_delay", EffectSpec.Kind.BPM_DELAY, bpm, 0.5, 0.75, 0.26, 5600, 0.15, 1),
                        new EffectSpec("mod_reverb", EffectSpec.Kind.REVERB, 2.6, 0.32, 0.22))))
                .addBus(BusDef.withIdAndEffects("rhythm", 4, "rhythm", 1.0f, List.of(
                        new EffectSpec("rhy_peak", EffectSpec.Kind.PEAK, 52.0, 1.2, 2.5),
                        new EffectSpec("rhy_lpf", EffectSpec.Kind.LPF, 9500))))
                .addInstrument(fmLead).addInstrument(fmChords).addInstrument(analogBass)
                .addInstrument(resonantArp).addInstrument(warmPad)
                .addInstrument(kick).addInstrument(snare).addInstrument(ch).addInstrument(oh).addInstrument(aux)
                .addTrack(TrackDef.withId("trk_lead", 0, "FM Lead", "melody", fmLead.id(), 0.88f, 0.05f, 4))
                .addTrack(TrackDef.withId("trk_chords", 1, "FM Chords", "harmony", fmChords.id(), 0.84f, -0.10f, 6))
                .addTrack(TrackDef.withId("trk_bass", 2, "Analog Bass", "bass", analogBass.id(), 0.90f, 0.0f, 1))
                .addTrack(TrackDef.withId("trk_arp", 3, "Resonant Arp", "modulation", resonantArp.id(), 0.72f, 0.18f, 2))
                .addTrack(TrackDef.withId("trk_pad", 4, "Warm Pad", "modulation", warmPad.id(), 0.74f, -0.12f, 8))
                .addTrack(TrackDef.withId("trk_kick", 5, "Kick", "rhythm", kick.id(), 0.95f, 0.0f, 1))
                .addTrack(TrackDef.withId("trk_snare", 6, "Snare", "rhythm", snare.id(), 0.80f, 0.0f, 2))
                .addTrack(TrackDef.withId("trk_ch", 7, "Closed Hat", "rhythm", ch.id(), 0.65f, -0.18f, 2))
                .addTrack(TrackDef.withId("trk_oh", 8, "Open Hat", "rhythm", oh.id(), 0.68f, -0.18f, 2))
                .addTrack(TrackDef.withId("trk_aux", 9, "Aux Sweep", "modulation", aux.id(), 0.55f, 0.0f, 4))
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
                .addAutomation(AutomationCurve.forTarget(ParameterTarget.track("trk_arp", ParameterRegistry.TRACK_FILTER_CUTOFF))
                        .log(0L, 400.0f).log(BAR * 4, 3200.0f).log(BAR * 8, 800.0f).build())
                .lengthTicks(totalTicks);

        if (loop) {
            mb.loop(0L, totalTicks);
        }
        return mb.build();
    }
}
