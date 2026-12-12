package willow.music.tracker.api;

import willow.music.tracker.core.WillowTrackerPlayer;
import willow.music.tracker.core.sequencer.ModuleData;

import java.util.Objects;

/**
 * Unified public factory for headless and desktop {@link TrackerPlayer} creation (M2 §4.4).
 *
 * <p>Host code (Editor, CLI, CRH, games) should create players through {@link TrackerEngine}
 * instead of instantiating internal {@link WillowTrackerPlayer} directly.
 */
public final class TrackerEngine {

    private TrackerEngine() {
    }

    public static TrackerPlayer create(CompiledModule compiled, RuntimeConfig runtimeConfig) {
        Objects.requireNonNull(compiled, "compiled");
        Objects.requireNonNull(runtimeConfig, "runtimeConfig");
        if (compiled.sampleRate() != runtimeConfig.sampleRate()) {
            throw new IllegalArgumentException(
                    "CompiledModule sampleRate (" + compiled.sampleRate()
                            + ") does not match RuntimeConfig sampleRate (" + runtimeConfig.sampleRate() + ")");
        }
        if (runtimeConfig.strictVoiceBudget() && compiled.renderIntent().requiredVoices() > runtimeConfig.maxVoices()) {
            throw new IllegalArgumentException(
                    "Module requires " + compiled.renderIntent().requiredVoices()
                            + " voices, exceeding RuntimeConfig.maxVoices=" + runtimeConfig.maxVoices());
        }
        return new WillowTrackerPlayer(compiled, runtimeConfig);
    }

    public static TrackerPlayer create(CompiledModule compiled, EngineConfig config) {
        return create(compiled, RuntimeConfig.fromEngineConfig(config));
    }

    public static TrackerPlayer create(CompiledModule compiled) {
        return create(compiled, RuntimeConfig.builder().sampleRate(compiled.sampleRate()).build());
    }

    public static TrackerPlayer create(ModuleData module, RuntimeConfig runtimeConfig) {
        CompiledModule compiled = TrackerCompiler.compile(module, runtimeConfig);
        return create(compiled, runtimeConfig);
    }

    public static TrackerPlayer create(ModuleData module, EngineConfig config) {
        CompiledModule compiled = TrackerCompiler.compile(module, config);
        return create(compiled, config);
    }

    public static TrackerPlayer create(ModuleData module) {
        return create(module, RuntimeConfig.defaults());
    }
}
