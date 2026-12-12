package willow.music.tracker.core.dsp;

import java.util.Objects;

/**
 * Core DSP factory instantiating isolated per-bus {@link AudioEffect} runtime instances
 * from pure declarative {@link EffectSpec} model descriptors (M1/M2 §3.3).
 */
public final class EffectFactory {

    private EffectFactory() {
    }

    public static AudioEffect create(EffectSpec spec) {
        Objects.requireNonNull(spec, "spec");
        return switch (spec.kind()) {
            case HPF -> BiquadEqEffect.hpf(f(spec, 0));
            case LPF -> BiquadEqEffect.lpf(f(spec, 0));
            case PEAK -> BiquadEqEffect.peaking(f(spec, 0), f(spec, 1), f(spec, 2));
            case CHORUS -> new ChorusEffect(f(spec, 0), f(spec, 1), f(spec, 2), f(spec, 3), spec.parameter(4));
            case BPM_DELAY -> StereoDelayEffect.bpmSynced(
                    spec.parameter(0), spec.parameter(1), spec.parameter(2),
                    f(spec, 3), f(spec, 4), f(spec, 5), spec.parameter(6) != 0.0);
            case REVERB -> new FdnReverbEffect(f(spec, 0), f(spec, 1), f(spec, 2));
            case PHASER -> new PhaserEffect(
                    (int) spec.parameter(0), f(spec, 1), f(spec, 2), f(spec, 3),
                    f(spec, 4), f(spec, 5), spec.parameter(6));
            case SATURATION -> new SaturationEffect(f(spec, 0), f(spec, 1), spec.parameter(2) != 0.0);
            case BALANCE -> new StereoBalanceEffect(f(spec, 0));
            case ROOM -> new RoomReverbEffect(
                    f(spec, 0), f(spec, 1), f(spec, 2), f(spec, 3),
                    f(spec, 4), f(spec, 5), f(spec, 6));
        };
    }

    private static float f(EffectSpec spec, int index) {
        return (float) spec.parameter(index);
    }
}
