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
 * Procedural synthesis presets tuned for the Veridis Quo sound design architecture (v3).
 *
 * <p>Inspired by Reverb Machine's Discovery synthesis breakdown (Yamaha DX7 Flute 2 + Pipes 2,
 * Minimoog warm analog bass, Roland Juno-60 resonant arpeggiator, Prophet-5 phased string pad)
 * and spectrally/dynamically matched against the reference recording — implemented 100% procedurally
 * via WillowTracker's pure-Java DSP (zero master audio sampling, zero hardware ROM dumps).
 */
public final class VeridisQuoPresets {

    private VeridisQuoPresets() {
    }

    /**
     * 3.1 FM Flute (v3 — DX7 "Flute 2" warm, round, slightly hazy baroque lead flute).
     *
     * <p>Soft non-abrupt breath bloom (34 ms attack), silky singing legato tail (430 ms release),
     * rounder low-index modulation (0.44 rad peak -> 0.10 rad warm sustain) for dreamy vintage
     * warmth, plus delicate 2nd-harmonic flute air body and subtle delayed vibrato.
     */
    public static InstrumentDef fmFlute() {
        FmOperatorDef op1 = FmOperatorDef.builder()
                .ratio(1.0)
                .outputLevel(0.84f)
                .adsr(34.0f, 280.0f, 0.86f, 430.0f)
                .velocitySensitivity(0.45f)
                .keyLevelScaling(72, 0.0f, -1.6f)
                .build();

        // OP2 -> OP1: soft breathy baroque bloom without hard/metallic bite
        FmOperatorDef op2 = FmOperatorDef.builder()
                .ratio(1.0)
                .outputLevel(1.0f)
                .adsr(20.0f, 145.0f, 0.22f, 220.0f)
                .velocitySensitivity(0.50f)
                .keyLevelScaling(72, 0.0f, -3.0f)
                .build();

        // OP3: delicate 2nd-harmonic hollow flute shimmer (1-2 kHz presence)
        FmOperatorDef op3 = FmOperatorDef.builder()
                .ratio(2.0)
                .outputLevel(0.24f)
                .adsr(38.0f, 260.0f, 0.82f, 390.0f)
                .velocitySensitivity(0.42f)
                .keyLevelScaling(72, 0.0f, -1.8f)
                .build();

        // OP4 -> OP3: silky airy upper overtone bloom
        FmOperatorDef op4 = FmOperatorDef.builder()
                .ratio(3.0)
                .outputLevel(1.0f)
                .adsr(24.0f, 130.0f, 0.25f, 210.0f)
                .velocitySensitivity(0.55f)
                .keyLevelScaling(72, 0.0f, -3.2f)
                .build();

        FmPatchDef patch = FmPatchDef.builder()
                .operator(0, op1)
                .operator(1, op2)
                .operator(2, op3)
                .operator(3, op4)
                .operator(4, FmOperatorDef.DISABLED)
                .operator(5, FmOperatorDef.DISABLED)
                .connect(1, 0, 0.44f)
                .connect(3, 2, 0.26f)
                .carrier(0, 1.0f)
                .carrier(2, 1.0f)
                .vibrato(LfoParams.vibrato(4.6f, 6.2f, 210.0f, 180.0f))
                .breathNoiseGain(0.018f)
                .algorithmHint(5)
                .build();

        return InstrumentDef.builder("vq_fm_flute")
                .name("FM 长笛主奏 (DX7 Flute 2 风格)")
                .fmPatch(patch)
                .gain(0.72f)
                .voiceMode(VoiceMode.POLY)
                .build();
    }

    /**
     * 3.2 FM Pipes (v3 — DX7 "Pipes 2" hollow, hazy baroque positive/flute pipe organ).
     *
     * <p>Distinct slower pipe-speech bloom (28–42 ms staggered across 8'/4'/2-2/3' ranks)
     * and lush 540 ms natural acoustic tail so chords flow seamlessly without abrupt edges
     * or muddy 250–500 Hz midrange buildup.
     */
    public static InstrumentDef fmPipes() {
        // 8' fundamental wooden principal pipe
        FmOperatorDef op1 = FmOperatorDef.builder()
                .ratio(1.0)
                .outputLevel(0.80f)
                .adsr(28.0f, 250.0f, 0.90f, 540.0f)
                .velocitySensitivity(0.32f)
                .keyLevelScaling(64, 0.0f, -1.4f)
                .build();

        FmOperatorDef op2 = FmOperatorDef.builder()
                .ratio(1.0)
                .outputLevel(1.0f)
                .adsr(20.0f, 170.0f, 0.48f, 280.0f)
                .velocitySensitivity(0.35f)
                .keyLevelScaling(64, 0.0f, -2.6f)
                .build();

        // 4' octave flute pipe with subtle acoustic beat detune
        FmOperatorDef op3 = FmOperatorDef.builder()
                .ratio(2.0)
                .outputLevel(0.30f)
                .adsr(35.0f, 240.0f, 0.86f, 490.0f)
                .velocitySensitivity(0.32f)
                .detuneCents(2.2f)
                .keyLevelScaling(64, 0.0f, -1.6f)
                .build();

        FmOperatorDef op4 = FmOperatorDef.builder()
                .ratio(2.0)
                .outputLevel(1.0f)
                .adsr(22.0f, 160.0f, 0.48f, 260.0f)
                .velocitySensitivity(0.35f)
                .keyLevelScaling(64, 0.0f, -2.8f)
                .build();

        // 2-2/3' Nazard (ratio 3.0): signature hollow baroque shimmer
        FmOperatorDef op5 = FmOperatorDef.builder()
                .ratio(3.0)
                .outputLevel(0.15f)
                .adsr(42.0f, 220.0f, 0.82f, 440.0f)
                .velocitySensitivity(0.28f)
                .detuneCents(-2.2f)
                .keyLevelScaling(64, 0.0f, -2.2f)
                .build();

        FmOperatorDef op6 = FmOperatorDef.builder()
                .ratio(1.0)
                .outputLevel(1.0f)
                .adsr(20.0f, 150.0f, 0.44f, 240.0f)
                .velocitySensitivity(0.35f)
                .feedbackIndexRad(0.08f)
                .build();

        FmPatchDef patch = FmPatchDef.builder()
                .operator(0, op1)
                .operator(1, op2)
                .operator(2, op3)
                .operator(3, op4)
                .operator(4, op5)
                .operator(5, op6)
                .connect(1, 0, 0.22f) // warm hollow 8' pipe
                .connect(3, 2, 0.16f) // soft airy 4' rank
                .connect(5, 4, 0.12f) // subtle baroque 2-2/3' sheen
                .carrier(0, 1.0f)
                .carrier(2, 1.0f)
                .carrier(4, 1.0f)
                .algorithmHint(5)
                .build();

        return InstrumentDef.builder("vq_fm_pipes")
                .name("FM 管风琴和弦 (DX7 Pipes 2 风格)")
                .fmPatch(patch)
                .gain(0.44f)
                .voiceMode(VoiceMode.POLY)
                .build();
    }

    /**
     * 3.3 Analog Bass (v3 — Minimoog warm fundamental-focused French House bass).
     *
     * <p>Re-balanced oscillator octave ratio: places 90% of fundamental weight squarely in
     * octave 0 (D2=73 Hz, G2=98 Hz, A2=110 Hz, F2=87 Hz, E2=82 Hz -> 60-120 Hz body!) via
     * warm Saw + Triangle fundamentals, with only a restrained 10% -1 oct sub-sine so the
     * 53 Hz Kick owns 20-60 Hz cleanly while Bass fills 60-120 Hz with solid weight.
     */
    public static InstrumentDef analogBass() {
        SubtractivePatchDef patch = SubtractivePatchDef.builder()
                .osc(0, SubtractivePatchDef.OscSlot.of(Waveform.SAW, 0.44f, 0.5f, 0, 0.0f))
                .osc(1, SubtractivePatchDef.OscSlot.of(Waveform.TRIANGLE, 0.34f, 0.5f, 0, 2.5f))
                .osc(2, SubtractivePatchDef.OscSlot.of(Waveform.SINE, 0.22f, 0.5f, -1, 0.0f))
                .ampEnvelope(AdsrParams.of(8.0f, 280.0f, 0.86f, 185.0f))
                .filter(FilterDef.of(
                        TptSvfFilter.Mode.LPF24,
                        340.0f,
                        0.85f,
                        AdsrParams.of(6.0f, 195.0f, 0.24f, 150.0f),
                        0.72f,
                        0.16f))
                .drive(1.36f)
                .build();

        return InstrumentDef.builder("vq_analog_bass")
                .name("模拟低音贝斯 (Minimoog 风格)")
                .subtractivePatch(patch)
                .gain(0.58f)
                .voiceMode(VoiceMode.MONO)
                .portamentoMs(22.0f)
                .build();
    }

    /**
     * 3.4 Resonant Arp (v4 — Roland Juno-60 breathing, pitch-pure octave arpeggiator).
     *
     * <p>Warm Saw + Pulse + Octave-0 Triangle fundamental (no muddy -1 sub sidebands) with
     * softer 4.5 ms attack and connected 145 ms release so consecutive 16th notes flow organically.
     */
    public static InstrumentDef resonantArp() {
        SubtractivePatchDef patch = SubtractivePatchDef.builder()
                .osc(0, SubtractivePatchDef.OscSlot.of(Waveform.SAW, 0.48f, 0.5f, 0, 0.0f))
                .osc(1, SubtractivePatchDef.OscSlot.of(Waveform.PULSE, 0.24f, 0.44f, 0, 3.5f))
                .osc(2, SubtractivePatchDef.OscSlot.of(Waveform.TRIANGLE, 0.28f, 0.50f, 0, -2.0f))
                .ampEnvelope(AdsrParams.of(4.5f, 145.0f, 0.26f, 145.0f))
                .filter(FilterDef.of(
                        TptSvfFilter.Mode.LPF24,
                        980.0f,
                        2.65f,
                        AdsrParams.of(4.0f, 160.0f, 0.24f, 125.0f),
                        1.42f,
                        0.28f))
                .drive(1.18f)
                .build();

        return InstrumentDef.builder("vq_resonant_arp")
                .name("共振琶音合成器 (Juno-60 风格)")
                .subtractivePatch(patch)
                .gain(0.76f)
                .voiceMode(VoiceMode.POLY)
                .build();
    }

    /**
     * 3.5 Phaser Pad (v4 — Prophet-5 lush, warm, slow-blooming sweeping poly-strings).
     */
    public static InstrumentDef phaserPad() {
        SubtractivePatchDef patch = SubtractivePatchDef.builder()
                .osc(0, SubtractivePatchDef.OscSlot.of(Waveform.SAW, 0.40f, 0.5f, 0, -6.5f))
                .osc(1, SubtractivePatchDef.OscSlot.of(Waveform.SAW, 0.40f, 0.5f, 0, 6.5f))
                .osc(2, SubtractivePatchDef.OscSlot.of(Waveform.TRIANGLE, 0.20f, 0.5f, 1, 2.0f))
                .ampEnvelope(AdsrParams.of(520.0f, 420.0f, 0.88f, 1300.0f))
                .filter(FilterDef.of(TptSvfFilter.Mode.LPF12, 3100.0f, 1.15f))
                .build();

        return InstrumentDef.builder("vq_phaser_pad")
                .name("相位氛围铺底 (Prophet-5 Phaser 风格)")
                .subtractivePatch(patch)
                .gain(0.50f)
                .voiceMode(VoiceMode.POLY)
                .build();
    }
}
