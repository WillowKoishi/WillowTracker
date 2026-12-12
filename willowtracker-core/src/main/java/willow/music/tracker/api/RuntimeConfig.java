package willow.music.tracker.api;

import willow.music.tracker.core.dsp.EffectRegistry;
import willow.music.tracker.core.instrument.ParamValidation;
import willow.music.tracker.model.ModelDefaults;

import java.util.Objects;

/**
 * Host runtime execution configuration strictly separated from song-level {@link willow.music.tracker.model.RenderIntent} (M4 §6.4).
 *
 * <p>Covers host concerns only: sample rate, internal render block size, pool caps, resource budget enforcement,
 * and optional trusted host {@link EffectRegistry}.
 */
public final class RuntimeConfig {

    private final int sampleRate;
    private final int internalBlockSize;
    private final int maxTracks;
    private final int maxVoices;
    private final int maxBuses;
    private final EffectRegistry effectRegistry;
    private final boolean strictVoiceBudget;
    private final boolean respectModuleRenderIntent;
    private final long overrideMasterSeed;
    private final float overrideHeadroomGain;
    private final float overrideLimiterCeiling;

    private RuntimeConfig(Builder b) {
        this.sampleRate = ParamValidation.requireRange("sampleRate", b.sampleRate, 8_000, 192_000);
        this.internalBlockSize = ParamValidation.requireRange("internalBlockSize", b.internalBlockSize, 16, 4096);
        this.maxTracks = ParamValidation.requireRange("maxTracks", b.maxTracks, 1, 256);
        this.maxVoices = ParamValidation.requireRange("maxVoices", b.maxVoices, 1, 1024);
        this.maxBuses = ParamValidation.requireRange("maxBuses", b.maxBuses, 1, 64);
        this.effectRegistry = Objects.requireNonNullElse(b.effectRegistry, EffectRegistry.EMPTY);
        this.strictVoiceBudget = b.strictVoiceBudget;
        this.respectModuleRenderIntent = b.respectModuleRenderIntent;
        this.overrideMasterSeed = b.overrideMasterSeed;
        this.overrideHeadroomGain = b.overrideHeadroomGain;
        this.overrideLimiterCeiling = b.overrideLimiterCeiling;
    }

    public static RuntimeConfig defaults() {
        return builder().build();
    }

    public static RuntimeConfig fromEngineConfig(EngineConfig cfg) {
        Objects.requireNonNull(cfg, "cfg");
        return builder()
                .sampleRate(cfg.sampleRate())
                .internalBlockSize(cfg.internalBlockSize())
                .maxTracks(cfg.maxTracks())
                .maxVoices(cfg.maxVoices())
                .maxBuses(cfg.maxBuses())
                .respectModuleRenderIntent(cfg.respectModuleRenderIntent())
                .overrideMasterSeed(cfg.masterSeed())
                .overrideHeadroomGain(cfg.masterHeadroomGain())
                .overrideLimiterCeiling(cfg.masterLimiterCeiling())
                .build();
    }

    public static Builder builder() {
        return new Builder();
    }

    public int sampleRate() { return sampleRate; }
    public int internalBlockSize() { return internalBlockSize; }
    public int maxTracks() { return maxTracks; }
    public int maxVoices() { return maxVoices; }
    public int maxBuses() { return maxBuses; }
    public EffectRegistry effectRegistry() { return effectRegistry; }
    public boolean strictVoiceBudget() { return strictVoiceBudget; }
    public boolean respectModuleRenderIntent() { return respectModuleRenderIntent; }
    public long overrideMasterSeed() { return overrideMasterSeed; }
    public float overrideHeadroomGain() { return overrideHeadroomGain; }
    public float overrideLimiterCeiling() { return overrideLimiterCeiling; }

    public EngineConfig toEngineConfig(long effectiveSeed, float effectiveHeadroom, float effectiveLimiter) {
        return EngineConfig.builder()
                .sampleRate(sampleRate)
                .internalBlockSize(internalBlockSize)
                .maxTracks(maxTracks)
                .maxVoices(maxVoices)
                .maxBuses(maxBuses)
                .masterSeed(effectiveSeed)
                .masterHeadroomGain(effectiveHeadroom)
                .masterLimiterCeiling(effectiveLimiter)
                .build();
    }

    public static final class Builder {
        private int sampleRate = ModelDefaults.DEFAULT_SAMPLE_RATE;
        private int internalBlockSize = EngineConfig.DEFAULT_INTERNAL_BLOCK_SIZE;
        private int maxTracks = EngineConfig.DEFAULT_MAX_TRACKS;
        private int maxVoices = EngineConfig.DEFAULT_MAX_VOICES;
        private int maxBuses = EngineConfig.DEFAULT_MAX_BUSES;
        private EffectRegistry effectRegistry = EffectRegistry.EMPTY;
        private boolean strictVoiceBudget = false;
        private boolean respectModuleRenderIntent = true;
        private long overrideMasterSeed = ModelDefaults.DEFAULT_MASTER_SEED;
        private float overrideHeadroomGain = ModelDefaults.DEFAULT_MASTER_HEADROOM_GAIN;
        private float overrideLimiterCeiling = ModelDefaults.DEFAULT_MASTER_LIMITER_CEILING;

        public Builder sampleRate(int v) { this.sampleRate = v; return this; }
        public Builder internalBlockSize(int v) { this.internalBlockSize = v; return this; }
        public Builder maxTracks(int v) { this.maxTracks = v; return this; }
        public Builder maxVoices(int v) { this.maxVoices = v; return this; }
        public Builder maxBuses(int v) { this.maxBuses = v; return this; }
        public Builder effectRegistry(EffectRegistry r) { this.effectRegistry = r; return this; }
        public Builder strictVoiceBudget(boolean v) { this.strictVoiceBudget = v; return this; }
        public Builder respectModuleRenderIntent(boolean v) { this.respectModuleRenderIntent = v; return this; }
        public Builder overrideMasterSeed(long v) { this.overrideMasterSeed = v; return this; }
        public Builder overrideHeadroomGain(float v) { this.overrideHeadroomGain = v; return this; }
        public Builder overrideLimiterCeiling(float v) { this.overrideLimiterCeiling = v; return this; }

        public RuntimeConfig build() {
            return new RuntimeConfig(this);
        }
    }
}
