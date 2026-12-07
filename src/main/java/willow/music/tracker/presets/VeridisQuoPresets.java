package willow.music.tracker.presets;

import willow.music.tracker.core.dsp.TptSvfFilter;
import willow.music.tracker.core.instrument.AdsrParams;
import willow.music.tracker.core.instrument.FilterDef;
import willow.music.tracker.core.instrument.FmOperatorDef;
import willow.music.tracker.core.instrument.FmPatchDef;
import willow.music.tracker.core.instrument.InstrumentDef;
import willow.music.tracker.core.instrument.LfoParams;
import willow.music.tracker.core.instrument.SubtractivePatchDef;
import willow.music.tracker.core.instrument.VoiceMode;
import willow.music.tracker.core.instrument.Waveform;

/**
 * Procedural synthesis presets tuned for the Veridis Quo sound design architecture.
 *
 * <p>Inspired by Reverb Machine's Discovery synthesis breakdown (Yamaha DX7 Flute 2 + Pipes 2,
 * Minimoog warm analog bass, Roland Juno-60 resonant arpeggiator, Prophet-5 phased string pad)
 * and ear/spectral-matched against the reference mix — implemented 100% procedurally via
 * WillowTracker's pure-Java DSP (zero master audio sampling, zero hardware ROM dumps).
 */
public final class VeridisQuoPresets {

    private VeridisQuoPresets() {
    }

    /**
     * 3.1 FM Flute (v2 — DX7 "Flute 2" inspired warm baroque lead flute).
     *
     * <p>Warm woody fundamental (ratio 1.0) with brief breathy chiff transient on attack
     * (OP2 -> OP1 peaking at 0.64 rad, decaying quickly to a smooth 0.16 rad sustain),
     * soft octave air harmonic (OP4 -> OP3), legato release, and subtle delayed vibrato.
     */
    public static InstrumentDef fmFlute() {
        FmOperatorDef op1 = FmOperatorDef.builder()
                .ratio(1.0)
                .outputLevel(0.84f)
                .adsr(22.0f, 220.0f, 0.88f, 210.0f)
                .velocitySensitivity(0.45f)
                .keyLevelScaling(72, 0.0f, -1.8f)
                .build();

        // OP2 -> OP1: soft baroque chiff bloom (0.64 rad peak -> 0.16 rad warm woody sustain)
        FmOperatorDef op2 = FmOperatorDef.builder()
                .ratio(1.0)
                .outputLevel(1.0f)
                .adsr(10.0f, 95.0f, 0.25f, 110.0f)
                .velocitySensitivity(0.55f)
                .keyLevelScaling(72, 0.0f, -3.0f)
                .build();

        // OP3: gentle 2nd harmonic hollow flute air body
        FmOperatorDef op3 = FmOperatorDef.builder()
                .ratio(2.0)
                .outputLevel(0.20f)
                .adsr(20.0f, 200.0f, 0.85f, 190.0f)
                .velocitySensitivity(0.45f)
                .keyLevelScaling(72, 0.0f, -2.0f)
                .build();

        // OP4 -> OP3: delicate upper breath transient (0.34 rad -> 0.08 rad)
        FmOperatorDef op4 = FmOperatorDef.builder()
                .ratio(3.0)
                .outputLevel(1.0f)
                .adsr(10.0f, 95.0f, 0.24f, 100.0f)
                .velocitySensitivity(0.60f)
                .keyLevelScaling(72, 0.0f, -3.0f)
                .build();

        FmPatchDef patch = FmPatchDef.builder()
                .operator(0, op1)
                .operator(1, op2)
                .operator(2, op3)
                .operator(3, op4)
                .operator(4, FmOperatorDef.DISABLED)
                .operator(5, FmOperatorDef.DISABLED)
                .connect(1, 0, 0.68f)
                .connect(3, 2, 0.34f)
                .carrier(0, 1.0f)
                .carrier(2, 1.0f)
                .vibrato(LfoParams.vibrato(4.8f, 5.5f, 180.0f, 140.0f))
                .breathNoiseGain(0.022f)
                .algorithmHint(5)
                .build();

        return InstrumentDef.builder("vq_fm_flute")
                .name("FM 长笛主奏 (DX7 Flute 2 风格)")
                .fmPatch(patch)
                .gain(0.76f)
                .voiceMode(VoiceMode.POLY)
                .build();
    }

    /**
     * 3.2 FM Pipes (v2 — DX7 "Pipes 2" inspired warm baroque drawbar pipe organ).
     *
     * <p>Three parallel 2-OP ranks matching classic baroque flute/positive organ registration:
     * 8' Principal (ratio 1.0), 4' Octave Flute (ratio 2.0), and 2-2/3' Nazard/Twelfth (ratio 3.0)
     * with low-index warm modulation for hollow cathedral warmth without harsh metallic grit.
     */
    public static InstrumentDef fmPipes() {
        // 8' fundamental pipe
        FmOperatorDef op1 = FmOperatorDef.builder()
                .ratio(1.0)
                .outputLevel(0.78f)
                .adsr(18.0f, 180.0f, 0.92f, 260.0f)
                .velocitySensitivity(0.35f)
                .keyLevelScaling(67, 0.0f, -1.5f)
                .build();

        FmOperatorDef op2 = FmOperatorDef.builder()
                .ratio(1.0)
                .outputLevel(1.0f)
                .adsr(12.0f, 140.0f, 0.55f, 180.0f)
                .velocitySensitivity(0.40f)
                .keyLevelScaling(67, 0.0f, -2.5f)
                .build();

        // 4' octave pipe with subtle acoustic beat detune
        FmOperatorDef op3 = FmOperatorDef.builder()
                .ratio(2.0)
                .outputLevel(0.34f)
                .adsr(16.0f, 180.0f, 0.90f, 250.0f)
                .velocitySensitivity(0.35f)
                .detuneCents(1.8f)
                .keyLevelScaling(67, 0.0f, -1.8f)
                .build();

        FmOperatorDef op4 = FmOperatorDef.builder()
                .ratio(2.0)
                .outputLevel(1.0f)
                .adsr(10.0f, 140.0f, 0.55f, 180.0f)
                .velocitySensitivity(0.40f)
                .keyLevelScaling(67, 0.0f, -2.5f)
                .build();

        // 2-2/3' Nazard (ratio 3.0): signature hollow baroque wood-organ color
        FmOperatorDef op5 = FmOperatorDef.builder()
                .ratio(3.0)
                .outputLevel(0.16f)
                .adsr(18.0f, 160.0f, 0.88f, 230.0f)
                .velocitySensitivity(0.30f)
                .detuneCents(-1.8f)
                .keyLevelScaling(67, 0.0f, -2.5f)
                .build();

        FmOperatorDef op6 = FmOperatorDef.builder()
                .ratio(1.0)
                .outputLevel(1.0f)
                .adsr(10.0f, 120.0f, 0.50f, 160.0f)
                .velocitySensitivity(0.40f)
                .feedbackIndexRad(0.14f)
                .build();

        FmPatchDef patch = FmPatchDef.builder()
                .operator(0, op1)
                .operator(1, op2)
                .operator(2, op3)
                .operator(3, op4)
                .operator(4, op5)
                .operator(5, op6)
                .connect(1, 0, 0.30f) // reedy 8' baroque pipe
                .connect(3, 2, 0.22f) // bright 4' flute rank
                .connect(5, 4, 0.16f) // hollow 2-2/3' reed rank
                .carrier(0, 1.0f)
                .carrier(2, 1.0f)
                .carrier(4, 1.0f)
                .algorithmHint(5)
                .build();

        return InstrumentDef.builder("vq_fm_pipes")
                .name("FM 管风琴和弦 (DX7 Pipes 2 风格)")
                .fmPatch(patch)
                .gain(0.46f)
                .voiceMode(VoiceMode.POLY)
                .build();
    }

    /**
     * 3.3 Analog Bass (v2 — Minimoog / Arturia Mini V inspired deep warm French House bass).
     *
     * <p>Thick dual detuned Saw + strong sub-octave Sine through a warm 24 dB/oct ladder-slope
     * LPF (310 Hz cutoff) with gentle analog saturation and legato portamento.
     */
    public static InstrumentDef analogBass() {
        SubtractivePatchDef patch = SubtractivePatchDef.builder()
                .osc(0, SubtractivePatchDef.OscSlot.of(Waveform.SAW, 0.38f, 0.5f, 0, 0.0f))
                .osc(1, SubtractivePatchDef.OscSlot.of(Waveform.SAW, 0.20f, 0.5f, 0, 5.0f))
                .osc(2, SubtractivePatchDef.OscSlot.of(Waveform.SINE, 0.42f, 0.5f, -1, 0.0f))
                .ampEnvelope(AdsrParams.of(6.0f, 260.0f, 0.85f, 140.0f))
                .filter(FilterDef.of(
                        TptSvfFilter.Mode.LPF24,
                        310.0f,
                        0.95f,
                        AdsrParams.of(4.0f, 200.0f, 0.20f, 120.0f),
                        0.75f,
                        0.15f))
                .drive(1.45f)
                .build();

        return InstrumentDef.builder("vq_analog_bass")
                .name("模拟低音贝斯 (Minimoog 风格)")
                .subtractivePatch(patch)
                .gain(0.84f)
                .voiceMode(VoiceMode.MONO)
                .portamentoMs(18.0f)
                .build();
    }

    /**
     * 3.4 Resonant Arp (v2 — Roland Juno-60 / TAL-U-NO-LX inspired syncopated 16th-note arpeggiator).
     *
     * <p>Classic Juno DCO Saw + Pulse + Sub-octave Square through a 24 dB/oct resonant SVF LPF
     * with snappy filter envelope, designed for smooth logarithmic cutoff automation across sections.
     */
    public static InstrumentDef resonantArp() {
        SubtractivePatchDef patch = SubtractivePatchDef.builder()
                .osc(0, SubtractivePatchDef.OscSlot.of(Waveform.SAW, 0.58f, 0.5f, 0, 0.0f))
                .osc(1, SubtractivePatchDef.OscSlot.of(Waveform.PULSE, 0.24f, 0.42f, 0, 3.5f))
                .osc(2, SubtractivePatchDef.OscSlot.of(Waveform.PULSE, 0.18f, 0.50f, -1, 0.0f))
                .ampEnvelope(AdsrParams.of(2.0f, 95.0f, 0.12f, 55.0f))
                .filter(FilterDef.of(
                        TptSvfFilter.Mode.LPF24,
                        1150.0f,
                        3.2f,
                        AdsrParams.of(2.0f, 115.0f, 0.16f, 55.0f),
                        1.6f,
                        0.28f))
                .drive(1.18f)
                .build();

        return InstrumentDef.builder("vq_resonant_arp")
                .name("共振琶音合成器 (Juno-60 风格)")
                .subtractivePatch(patch)
                .gain(0.82f)
                .voiceMode(VoiceMode.POLY)
                .build();
    }

    /**
     * 3.5 Phaser Pad (v2 — Prophet-5 / Arturia Prophet V inspired sweeping poly-strings).
     *
     * <p>Wide detuned dual Saws (±8.5 cents) + subtle upper-octave Triangle shimmer for lush
     * harmonic content feeding the deep 8-stage stereo Phaser on the modulation bus.
     */
    public static InstrumentDef phaserPad() {
        SubtractivePatchDef patch = SubtractivePatchDef.builder()
                .osc(0, SubtractivePatchDef.OscSlot.of(Waveform.SAW, 0.42f, 0.5f, 0, -8.5f))
                .osc(1, SubtractivePatchDef.OscSlot.of(Waveform.SAW, 0.42f, 0.5f, 0, 8.5f))
                .osc(2, SubtractivePatchDef.OscSlot.of(Waveform.TRIANGLE, 0.16f, 0.5f, 1, 2.0f))
                .ampEnvelope(AdsrParams.of(360.0f, 350.0f, 0.90f, 850.0f))
                .filter(FilterDef.of(TptSvfFilter.Mode.LPF12, 4200.0f, 1.25f))
                .build();

        return InstrumentDef.builder("vq_phaser_pad")
                .name("相位氛围铺底 (Prophet-5 Phaser 风格)")
                .subtractivePatch(patch)
                .gain(0.62f)
                .voiceMode(VoiceMode.POLY)
                .build();
    }
}
