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
 * Isolated 5-Bus DSP chain definitions for the Veridis Quo sound-design architecture (v5)
 * (ADR-005 Option A: per-bus isolated DSP instances with post-FX smoothed gain).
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
                () -> BiquadEqEffect.lpf(6400.0f),
                () -> BiquadEqEffect.peaking(350.0f, 0.90f, -2.0f),
                () -> BiquadEqEffect.peaking(1650.0f, 0.85f, 2.6f),
                () -> BiquadEqEffect.highShelf(2800.0f, 2.0f),
                () -> new ChorusEffect(0.28f, 17.5f, 2.0f, 0.25f, 0.20),
                () -> BiquadEqEffect.hpf(160.0f),
                () -> StereoDelayEffect.bpmSynced(bpm, 0.75, 0.5, 0.34f, 4200.0f, 0.17f, true),
                () -> new FdnReverbEffect(2.9f, 0.34f, 0.30f)
        ));

        BusDef harmony = new BusDef(1, BUS_HARMONY, 1.0f, List.of(
                () -> BiquadEqEffect.lpf(5400.0f),
                () -> BiquadEqEffect.peaking(175.0f, 0.85f, 2.8f),
                () -> BiquadEqEffect.peaking(360.0f, 0.90f, -2.5f),
                () -> BiquadEqEffect.peaking(1500.0f, 0.85f, 1.8f),
                () -> new ChorusEffect(0.20f, 20.5f, 2.2f, 0.27f, 0.20),
                () -> BiquadEqEffect.hpf(58.0f),
                () -> new FdnReverbEffect(3.1f, 0.35f, 0.32f)
        ));

        BusDef bass = new BusDef(2, BUS_BASS, 1.0f, List.of(
                () -> new SaturationEffect(1.38f, 0.30f, true),
                () -> BiquadEqEffect.peaking(175.0f, 0.85f, 2.6f),
                () -> BiquadEqEffect.peaking(360.0f, 1.0f, -2.0f),
                () -> BiquadEqEffect.lpf(900.0f)
        ));

        BusDef modulation = new BusDef(3, BUS_MODULATION, 1.0f, List.of(
                () -> BiquadEqEffect.peaking(180.0f, 0.85f, 2.2f),
                () -> BiquadEqEffect.peaking(360.0f, 0.90f, -1.8f),
                () -> new PhaserEffect(8, 0.16f, 240.0f, 3600.0f, 0.58f, 0.64f, 1.0 / 7.0),
                () -> StereoDelayEffect.bpmSynced(bpm, 0.5, 0.75, 0.36f, 4400.0f, 0.21f, true),
                () -> new FdnReverbEffect(3.2f, 0.32f, 0.30f)
        ));

        BusDef rhythm = new BusDef(4, BUS_RHYTHM, 1.0f, List.of(
                () -> BiquadEqEffect.peaking(52.5f, 1.25f, 4.0f),
                () -> BiquadEqEffect.peaking(180.0f, 0.95f, 2.2f),
                () -> BiquadEqEffect.highShelf(3600.0f, 1.8f),
                () -> new CompressorEffect(-8.5f, 1.6f, 25.0f, 120.0f, 0.8f)
        ));

        return List.of(melody, harmony, bass, modulation, rhythm);
    }
}
