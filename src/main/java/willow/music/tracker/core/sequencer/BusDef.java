package willow.music.tracker.core.sequencer;

import willow.music.tracker.core.dsp.AudioEffect;
import willow.music.tracker.core.instrument.ParamValidation;

import java.util.List;
import java.util.function.Supplier;

/**
 * Immutable bus configuration with its own isolated per-bus DSP effect chain (ADR-005).
 */
public final class BusDef {

    private final int index;
    private final String name;
    private final float initialGain;
    private final List<Supplier<AudioEffect>> effectFactories;

    public BusDef(int index, String name, float initialGain, List<Supplier<AudioEffect>> effectFactories) {
        this.index = ParamValidation.requireRange("index", index, 0, 63);
        this.name = ParamValidation.requireNonBlank("name", name);
        this.initialGain = ParamValidation.requireFiniteInRange("initialGain", initialGain, 0.0f, 2.0f);
        this.effectFactories = effectFactories == null ? List.of() : List.copyOf(effectFactories);
    }

    public static BusDef of(int index, String name) {
        return new BusDef(index, name, 1.0f, List.of());
    }

    public static BusDef of(int index, String name, float initialGain) {
        return new BusDef(index, name, initialGain, List.of());
    }

    public int index() {
        return index;
    }

    public String name() {
        return name;
    }

    public float initialGain() {
        return initialGain;
    }

    public List<Supplier<AudioEffect>> effectFactories() {
        return effectFactories;
    }
}
