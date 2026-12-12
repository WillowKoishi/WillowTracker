package willow.music.tracker.core.dsp;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Trusted host-code extension registry for programmatic custom {@link AudioEffect}s (Taskbook §3.3).
 *
 * <p>Strictly host-side Java registration only — WTK files can NEVER specify class names or execute
 * arbitrary Java factories. Every player instance invokes registered suppliers to obtain isolated DSP state.
 */
public final class EffectRegistry {

    public static final EffectRegistry EMPTY = new EffectRegistry(Map.of());

    private final Map<String, List<Supplier<AudioEffect>>> customBusEffects;

    private EffectRegistry(Map<String, List<Supplier<AudioEffect>>> customBusEffects) {
        this.customBusEffects = customBusEffects;
    }

    public static Builder builder() {
        return new Builder();
    }

    public List<AudioEffect> createCustomEffectsForBus(String busId, String busName) {
        List<Supplier<AudioEffect>> suppliers = customBusEffects.get(busId);
        if (suppliers == null && busName != null) {
            suppliers = customBusEffects.get(busName);
        }
        if (suppliers == null || suppliers.isEmpty()) {
            return List.of();
        }
        List<AudioEffect> out = new ArrayList<>(suppliers.size());
        for (Supplier<AudioEffect> supplier : suppliers) {
            out.add(Objects.requireNonNull(supplier.get(), "Custom AudioEffect supplier returned null"));
        }
        return out;
    }

    public boolean isEmpty() {
        return customBusEffects.isEmpty();
    }

    public static final class Builder {
        private final Map<String, List<Supplier<AudioEffect>>> map = new LinkedHashMap<>();

        public Builder addBusEffect(String busIdOrName, Supplier<AudioEffect> factory) {
            Objects.requireNonNull(busIdOrName, "busIdOrName");
            Objects.requireNonNull(factory, "factory");
            map.computeIfAbsent(busIdOrName, k -> new ArrayList<>()).add(factory);
            return this;
        }

        public EffectRegistry build() {
            Map<String, List<Supplier<AudioEffect>>> copy = new LinkedHashMap<>();
            for (Map.Entry<String, List<Supplier<AudioEffect>>> e : map.entrySet()) {
                copy.put(e.getKey(), List.copyOf(e.getValue()));
            }
            return new EffectRegistry(Map.copyOf(copy));
        }
    }
}
