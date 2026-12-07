package willow.music.tracker.presets;

import willow.music.tracker.core.dsp.BiquadEqEffect;
import willow.music.tracker.core.dsp.ChorusEffect;
import willow.music.tracker.core.dsp.CompressorEffect;
import willow.music.tracker.core.dsp.FdnReverbEffect;
import willow.music.tracker.core.dsp.PhaserEffect;
import willow.music.tracker.core.dsp.SaturationEffect;
import willow.music.tracker.core.dsp.StereoDelayEffect;
import willow.music.tracker.core.sequencer.BusDef;

import java.util.List;

/**
 * Isolated 5-Bus DSP chain definitions for the Veridis Quo sound-design architecture
 * (ADR-005 Option A: per-bus isolated DSP instances with post-FX smoothed gain).
 *
 * <p>Bus mapping (v2 — tuned for warm baroque DX7 tone, deep Moog sub, lush Prophet-5 8-stage Phaser,
 * and pillowy French House drum glue):
 * <ul>
 *   <li>0: melody — Warm LPF 3.6 kHz -> Stereo Chorus (wet 0.30) -> HPF 140 Hz -> Warm Hall Reverb (1.8 s)</li>
 *   <li>1: harmony — Warm LPF 3.0 kHz -> Stereo Chorus (wet 0.34) -> HPF 110 Hz -> Cathedral Reverb (2.1 s)</li>
 *   <li>2: bass — Analog 2x-OS Saturation -> Low-Shelf +2.5 dB @ 80 Hz -> Warm LPF 900 Hz</li>
 *   <li>3: modulation — Deep 8-Stage Stereo Phaser (0.16 Hz, 240-2600 Hz, fb 0.56, wet 0.68) -> BPM Delay -> Reverb (2.2 s)</li>
 *   <li>4: rhythm — Deep Kick Punch (+2.5 dB @ 58 Hz) -> Silky Vintage High-Shelf (-2.0 dB @ 6.5 kHz) -> Glue Compressor</li>
 * </ul>
 */
public final class VeridisQuoBusConfig {

    public static final String BUS_MELODY = "melody";
    public static final String BUS_HARMONY = "harmony";
    public static final String BUS_BASS = "bass";
    public static final String BUS_MODULATION = "modulation";
    public static final String BUS_RHYTHM = "rhythm";

    private VeridisQuoBusConfig() {
    }

    public static List<BusDef> fiveIsolatedBuses(double bpm) {
        BusDef melody = new BusDef(0, BUS_MELODY, 1.0f, List.of(
                () -> BiquadEqEffect.lpf(6200.0f),
                () -> BiquadEqEffect.peaking(1650.0f, 0.9f, 2.5f),
                () -> new ChorusEffect(0.32f, 18.0f, 2.8f, 0.30f),
                () -> BiquadEqEffect.hpf(140.0f),
                () -> new FdnReverbEffect(1.8f, 0.45f, 0.25f)
        ));

        BusDef harmony = new BusDef(1, BUS_HARMONY, 1.0f, List.of(
                () -> BiquadEqEffect.lpf(5600.0f),
                () -> BiquadEqEffect.peaking(1400.0f, 0.85f, 2.0f),
                () -> new ChorusEffect(0.22f, 21.0f, 3.2f, 0.34f),
                () -> BiquadEqEffect.hpf(110.0f),
                () -> new FdnReverbEffect(2.0f, 0.48f, 0.26f)
        ));

        BusDef bass = new BusDef(2, BUS_BASS, 1.0f, List.of(
                () -> new SaturationEffect(1.55f, 0.40f, true),
                () -> BiquadEqEffect.lowShelf(80.0f, 2.5f),
                () -> BiquadEqEffect.lpf(900.0f)
        ));

        BusDef modulation = new BusDef(3, BUS_MODULATION, 1.0f, List.of(
                () -> new PhaserEffect(8, 0.17f, 220.0f, 3200.0f, 0.62f, 0.72f, 1.0 / 6.0),
                () -> StereoDelayEffect.bpmSynced(bpm, 0.5, 0.75, 0.32f, 4600.0f, 0.22f, true),
                () -> new FdnReverbEffect(2.2f, 0.42f, 0.26f)
        ));

        BusDef rhythm = new BusDef(4, BUS_RHYTHM, 1.0f, List.of(
                () -> BiquadEqEffect.peaking(58.0f, 1.1f, 2.2f),
                CompressorEffect::rhythmGlue
        ));

        return List.of(melody, harmony, bass, modulation, rhythm);
    }
}
