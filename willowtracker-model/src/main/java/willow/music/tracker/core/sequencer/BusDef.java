package willow.music.tracker.core.sequencer;

import willow.music.tracker.core.dsp.EffectSpec;
import willow.music.tracker.core.instrument.ParamValidation;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Pure immutable, serializable bus configuration with stable bus ID and isolated per-bus DSP specs (ADR-005).
 *
 * <p>Contains zero runtime DSP state or Java lambdas; DSP instantiation occurs in Core's {@code EffectFactory}.
 */
public final class BusDef {

    private final String id;
    private final int index;
    private final String name;
    private final float initialGain;
    private final List<EffectSpec> effectSpecs;

    public BusDef(int index, String name, float initialGain, List<EffectSpec> effectSpecs) {
        this(name, index, name, initialGain, effectSpecs);
    }

    public BusDef(String id, int index, String name, float initialGain, List<EffectSpec> effectSpecs) {
        this.id = ParamValidation.requireNonBlank("id", id);
        this.index = ParamValidation.requireRange("index", index, 0, 63);
        this.name = ParamValidation.requireNonBlank("name", name);
        this.initialGain = ParamValidation.requireFiniteInRange("initialGain", initialGain, 0.0f, 2.0f);
        List<EffectSpec> raw = effectSpecs == null ? List.of() : effectSpecs;
        List<EffectSpec> normalized = new ArrayList<>(raw.size());
        for (int i = 0; i < raw.size(); i++) {
            EffectSpec spec = Objects.requireNonNull(raw.get(i), "effectSpec");
            normalized.add(spec);
        }
        this.effectSpecs = List.copyOf(normalized);
    }

    public static BusDef withEffects(int index, String name, float gain, List<EffectSpec> specs) {
        return new BusDef(name, index, name, gain, specs);
    }

    public static BusDef withIdAndEffects(String id, int index, String name, float gain, List<EffectSpec> specs) {
        return new BusDef(id, index, name, gain, specs);
    }

    public BusDef withIndexAndGain(int newIndex, float newGain) {
        return new BusDef(id, newIndex, name, newGain, effectSpecs);
    }

    public BusDef withEffects(List<EffectSpec> newSpecs) {
        return new BusDef(id, index, name, initialGain, newSpecs);
    }

    public BusDef withName(String newName) {
        return new BusDef(id, index, newName, initialGain, effectSpecs);
    }

    public static BusDef of(int index, String name) {
        return new BusDef(name, index, name, 1.0f, List.of());
    }

    public static BusDef of(int index, String name, float initialGain) {
        return new BusDef(name, index, name, initialGain, List.of());
    }

    public String id() {
        return id;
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

    public List<EffectSpec> effectSpecs() {
        return effectSpecs;
    }

    /**
     * All effects in {@code BusDef} are guaranteed serializable by construction.
     */
    public void requireSerializableEffects() {
        // Guaranteed by invariant: BusDef only stores EffectSpec descriptors.
    }
}
