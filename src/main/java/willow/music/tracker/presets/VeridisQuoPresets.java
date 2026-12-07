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
 * Procedural synthesis presets tuned for the Veridis Quo sound design architecture (v4 — Round-3 Timbre Refinement).
 *
 * <p>Generates rich upper-mid harmonics (1–4 kHz) and crystalline air (4–8 kHz) natively inside
 * the FM & subtractive oscillators/envelopes/filters rather than relying on harsh EQ makeup:
 * <ul>
 *   <li>DX7 Flute 2: crisp 10 ms baroque articulation, woody reed-flute FM modulation indices (0.86 / 0.56 rad),
 *       luminous 2nd/3rd/4th upper partials, and delicate breath chiff.</li>
 *   <li>DX7 Pipes 2: staggered 8' / 4' / 2-2/3' cathedral organ registration with controlled detune and
 *       authentic upper-rank harmonics.</li>
 *   <li>Minimoog Bass: elastic filter & amplitude envelopes for rhythmic bounce plus solid 20–120 Hz weight.</li>
 *   <li>Juno-60 Arp: bright Saw + narrow Pulse oscillator blend, snappy 2 ms plucky attack, and vivid resonant
 *       filter envelope sweeps.</li>
 *   <li>Prophet-5 Phaser Pad: wide detuned tri-Saw shimmer with open 6.8 kHz LPF feeding rich harmonics into
 *       the 8-stage stereo Phaser.</li>
 * </ul>
 */
public final class VeridisQuoPresets {

    private VeridisQuoPresets() {
    }

    /**
     * 3.1 FM Flute (v4 — DX7 "Flute 2" bright, reedy, crisp-articulating baroque lead flute).
     *
     * <p>Crisp 10 ms attack cleanly articulates 140 ms 16th-note baroque ornaments (F-E-F-D / F-C-F-B)
     * without smearing, while rich controlled FM indices (0.86 rad / 0.56 rad) and a subtle 4x upper
     * harmonic carrier naturally produce the original's luminous 1–4 kHz singing reed brilliance.
     */
    public static InstrumentDef fmFlute() {
        // OP1: singing fundamental carrier with crisp 10 ms baroque articulation & silky 340 ms tail
        FmOperatorDef op1 = FmOperatorDef.builder()
                .ratio(1.0)
                .outputLevel(0.86f)
                .adsr(10.0f, 240.0f, 0.84f, 340.0f)
                .velocitySensitivity(0.42f)
                .keyLevelScaling(72, 0.0f, -1.0f)
                .build();

        // OP2 -> OP1: woody reed-flute harmonic bloom (snappy 6 ms chiff settling into warm singing harmonics)
        FmOperatorDef op2 = FmOperatorDef.builder()
                .ratio(1.0)
                .outputLevel(1.0f)
                .adsr(6.0f, 130.0f, 0.44f, 210.0f)
                .velocitySensitivity(0.48f)
                .keyLevelScaling(72, 0.0f, -1.5f)
                .build();

        // OP3: luminous 2nd-harmonic baroque flute/organ sheen (1–2.5 kHz presence)
        FmOperatorDef op3 = FmOperatorDef.builder()
                .ratio(2.0)
                .outputLevel(0.36f)
                .adsr(12.0f, 220.0f, 0.80f, 310.0f)
                .velocitySensitivity(0.40f)
                .detuneCents(2.4f)
                .keyLevelScaling(72, 0.0f, -1.1f)
                .build();

        // OP4 -> OP3: crystalline 3rd-harmonic overtone sparkle (2–4.5 kHz)
        FmOperatorDef op4 = FmOperatorDef.builder()
                .ratio(3.0)
                .outputLevel(1.0f)
                .adsr(9.0f, 125.0f, 0.38f, 190.0f)
                .velocitySensitivity(0.50f)
                .keyLevelScaling(72, 0.0f, -1.8f)
                .build();

        // OP5: delicate 4th-harmonic airy DX7 reed shimmer with subtle detune
        FmOperatorDef op5 = FmOperatorDef.builder()
                .ratio(4.0)
                .outputLevel(0.16f)
                .adsr(8.0f, 120.0f, 0.54f, 220.0f)
                .velocitySensitivity(0.45f)
                .detuneCents(-2.8f)
                .keyLevelScaling(72, 0.0f, -1.6f)
                .build();

        FmPatchDef patch = FmPatchDef.builder()
                .operator(0, op1)
                .operator(1, op2)
                .operator(2, op3)
                .operator(3, op4)
                .operator(4, op5)
                .operator(5, FmOperatorDef.DISABLED)
                .connect(1, 0, 0.92f)
                .connect(3, 2, 0.72f)
                .carrier(0, 1.0f)
                .carrier(2, 1.0f)
                .carrier(4, 1.0f)
                .vibrato(LfoParams.vibrato(4.8f, 5.5f, 190.0f, 160.0f))
                .breathNoiseGain(0.036f)
                .algorithmHint(5)
                .build();

        return InstrumentDef.builder("vq_fm_flute")
                .name("FM 长笛主奏 (DX7 Flute 2 风格)")
                .fmPatch(patch)
                .gain(0.68f)
                .voiceMode(VoiceMode.POLY)
                .build();
    }

    /**
     * 3.2 FM Pipes (v4 — DX7 "Pipes 2" luminous cathedral positive/reed pipe organ).
     *
     * <p>Rich baroque 8' Principal + 4' Octave + 2-2/3' Nazard registration with staggered 14–22 ms
     * pipe-speech attacks, subtle acoustic rank detune (+/-2.8 cents), and sustained harmonic indices
     * so organ chords shimmer naturally in 1–4 kHz without muddying 250–500 Hz.
     */
    public static InstrumentDef fmPipes() {
        // 8' Principal pipe
        FmOperatorDef op1 = FmOperatorDef.builder()
                .ratio(1.0)
                .outputLevel(0.76f)
                .adsr(14.0f, 240.0f, 0.88f, 460.0f)
                .velocitySensitivity(0.32f)
                .keyLevelScaling(64, 0.0f, -1.0f)
                .build();

        FmOperatorDef op2 = FmOperatorDef.builder()
                .ratio(1.0)
                .outputLevel(1.0f)
                .adsr(12.0f, 170.0f, 0.62f, 280.0f)
                .velocitySensitivity(0.35f)
                .keyLevelScaling(64, 0.0f, -1.6f)
                .build();

        // 4' Octave flute/reed pipe with subtle acoustic beat detune
        FmOperatorDef op3 = FmOperatorDef.builder()
                .ratio(2.0)
                .outputLevel(0.42f)
                .adsr(18.0f, 220.0f, 0.85f, 430.0f)
                .velocitySensitivity(0.32f)
                .detuneCents(2.8f)
                .keyLevelScaling(64, 0.0f, -1.2f)
                .build();

        FmOperatorDef op4 = FmOperatorDef.builder()
                .ratio(2.0)
                .outputLevel(1.0f)
                .adsr(14.0f, 160.0f, 0.58f, 260.0f)
                .velocitySensitivity(0.35f)
                .keyLevelScaling(64, 0.0f, -1.8f)
                .build();

        // 2-2/3' Nazard (ratio 3.0): authentic baroque cathedral upper harmonic glow
        FmOperatorDef op5 = FmOperatorDef.builder()
                .ratio(3.0)
                .outputLevel(0.24f)
                .adsr(22.0f, 200.0f, 0.80f, 390.0f)
                .velocitySensitivity(0.30f)
                .detuneCents(-2.8f)
                .keyLevelScaling(64, 0.0f, -1.6f)
                .build();

        FmOperatorDef op6 = FmOperatorDef.builder()
                .ratio(2.0)
                .outputLevel(1.0f)
                .adsr(14.0f, 150.0f, 0.55f, 240.0f)
                .velocitySensitivity(0.35f)
                .feedbackIndexRad(0.22f)
                .build();

        FmPatchDef patch = FmPatchDef.builder()
                .operator(0, op1)
                .operator(1, op2)
                .operator(2, op3)
                .operator(3, op4)
                .operator(4, op5)
                .operator(5, op6)
                .connect(1, 0, 0.50f) // warm reedy 8' principal
                .connect(3, 2, 0.42f) // bright singing 4' octave rank
                .connect(5, 4, 0.34f) // shimmering 2-2/3' baroque sheen
                .carrier(0, 1.0f)
                .carrier(2, 1.0f)
                .carrier(4, 1.0f)
                .algorithmHint(5)
                .build();

        return InstrumentDef.builder("vq_fm_pipes")
                .name("FM 管风琴和弦 (DX7 Pipes 2 风格)")
                .fmPatch(patch)
                .gain(0.42f)
                .voiceMode(VoiceMode.POLY)
                .build();
    }

    /**
     * 3.3 Analog Bass (v4 — Minimoog elastic punchy French House bass).
     *
     * <p>Combines solid 20–120 Hz weight (Saw + Triangle @ 0 oct + Sub-Sine @ -1 oct) with a faster
     * 4 ms attack, breathing amp decay (sustain 0.72), and snappy filter pluck (1.05 oct envelope)
     * so every chord transition bounces elastically alongside the kick.
     */
    public static InstrumentDef analogBass() {
        SubtractivePatchDef patch = SubtractivePatchDef.builder()
                .osc(0, SubtractivePatchDef.OscSlot.of(Waveform.SAW, 0.46f, 0.5f, 0, 0.0f))
                .osc(1, SubtractivePatchDef.OscSlot.of(Waveform.TRIANGLE, 0.30f, 0.5f, 0, 2.5f))
                .osc(2, SubtractivePatchDef.OscSlot.of(Waveform.SINE, 0.24f, 0.5f, -1, 0.0f))
                .ampEnvelope(AdsrParams.of(4.0f, 340.0f, 0.72f, 165.0f))
                .filter(FilterDef.of(
                        TptSvfFilter.Mode.LPF24,
                        320.0f,
                        1.05f,
                        AdsrParams.of(3.0f, 155.0f, 0.18f, 120.0f),
                        1.05f,
                        0.22f))
                .drive(1.42f)
                .build();

        return InstrumentDef.builder("vq_analog_bass")
                .name("模拟低音贝斯 (Minimoog 风格)")
                .subtractivePatch(patch)
                .gain(0.60f)
                .voiceMode(VoiceMode.MONO)
                .portamentoMs(18.0f)
                .build();
    }

    /**
     * 3.4 Resonant Arp (v5 — Roland Juno-60 liquid, sparkling, elastic 3-octave arpeggiator).
     *
     * <p>Replaces dull Triangle with a rich Saw + narrow Pulse (+1 oct shimmer) blend, snappy 2 ms
     * plucky attack, and vivid resonant LPF24 filter envelope (Q=3.25, +2.05 oct sweep) so the arp
     * bubbles and sparkles naturally across 1–6 kHz — especially during the 4:11–4:29 solo breakdown.
     */
    public static InstrumentDef resonantArp() {
        SubtractivePatchDef patch = SubtractivePatchDef.builder()
                .osc(0, SubtractivePatchDef.OscSlot.of(Waveform.SAW, 0.56f, 0.5f, 0, 0.0f))
                .osc(1, SubtractivePatchDef.OscSlot.of(Waveform.PULSE, 0.28f, 0.36f, 0, 3.5f))
                .osc(2, SubtractivePatchDef.OscSlot.of(Waveform.PULSE, 0.16f, 0.44f, 0, -3.2f))
                .ampEnvelope(AdsrParams.of(2.0f, 95.0f, 0.08f, 92.0f))
                .filter(FilterDef.of(
                        TptSvfFilter.Mode.LPF24,
                        1280.0f,
                        3.35f,
                        AdsrParams.of(2.0f, 122.0f, 0.14f, 95.0f),
                        2.15f,
                        0.40f))
                .drive(1.22f)
                .build();

        return InstrumentDef.builder("vq_resonant_arp")
                .name("共振琶音合成器 (Juno-60 风格)")
                .subtractivePatch(patch)
                .gain(0.76f)
                .voiceMode(VoiceMode.POLY)
                .build();
    }

    /**
     * 3.5 Phaser Pad (v6 — Prophet-5 silky, airy, wide-sweeping poly-strings).
     *
     * <p>Detuned dual Saw + gentle +1 oct Triangle shimmer through a warm 3.8 kHz LPF24 with subtle
     * slow analog drift feeds rich 1–4.5 kHz harmonics into the 8-stage stereo Phaser without harsh 8 kHz buzz.
     */
    public static InstrumentDef phaserPad() {
        SubtractivePatchDef patch = SubtractivePatchDef.builder()
                .osc(0, SubtractivePatchDef.OscSlot.of(Waveform.SAW, 0.43f, 0.5f, 0, -7.5f))
                .osc(1, SubtractivePatchDef.OscSlot.of(Waveform.SAW, 0.43f, 0.5f, 0, 7.5f))
                .osc(2, SubtractivePatchDef.OscSlot.of(Waveform.TRIANGLE, 0.14f, 0.5f, 1, 3.0f))
                .ampEnvelope(AdsrParams.of(480.0f, 400.0f, 0.85f, 1450.0f))
                .filter(FilterDef.of(TptSvfFilter.Mode.LPF24, 3800.0f, 1.35f))
                .vibrato(LfoParams.vibrato(0.45f, 4.0f, 0.0f, 0.0f))
                .build();

        return InstrumentDef.builder("vq_phaser_pad")
                .name("相位氛围铺底 (Prophet-5 Phaser 风格)")
                .subtractivePatch(patch)
                .gain(0.40f)
                .voiceMode(VoiceMode.POLY)
                .build();
    }
}
