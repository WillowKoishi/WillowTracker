package willow.music.tracker.api;

import willow.music.tracker.core.instrument.ParamValidation;
import willow.music.tracker.model.ModelDefaults;

/**
 * Immutable engine configuration specifying real-time pool sizes, sample rate, and headroom.
 *
 * <p>Retained for backwards compatibility; new host code can separate host execution limits
 * ({@link RuntimeConfig}) from song-level sound settings ({@link willow.music.tracker.model.RenderIntent}).
 */
public final class EngineConfig {

    public static final int DEFAULT_SAMPLE_RATE = ModelDefaults.DEFAULT_SAMPLE_RATE;
    public static final int DEFAULT_INTERNAL_BLOCK_SIZE = 256;
    public static final int DEFAULT_MAX_TRACKS = 64;
    public static final int DEFAULT_MAX_VOICES = 128;
    public static final int DEFAULT_MAX_BUSES = 16;
    public static final int DEFAULT_PPQ = ModelDefaults.DEFAULT_PPQ;
    public static final long DEFAULT_MASTER_SEED = ModelDefaults.DEFAULT_MASTER_SEED;
    public static final float DEFAULT_MASTER_HEADROOM_GAIN = ModelDefaults.DEFAULT_MASTER_HEADROOM_GAIN;
    public static final float DEFAULT_MASTER_LIMITER_CEILING = ModelDefaults.DEFAULT_MASTER_LIMITER_CEILING;

    private final int sampleRate;
    private final int internalBlockSize;
    private final int maxTracks;
    private final int maxVoices;
    private final int maxBuses;
    private final long masterSeed;
    private final float masterHeadroomGain;
    private final float masterLimiterCeiling;
    private final boolean respectModuleRenderIntent;

    private EngineConfig(Builder builder) {
        this.sampleRate = ParamValidation.requireRange("sampleRate", builder.sampleRate, 8_000, 192_000);
        this.internalBlockSize = ParamValidation.requireRange("internalBlockSize", builder.internalBlockSize, 16, 4096);
        this.maxTracks = ParamValidation.requireRange("maxTracks", builder.maxTracks, 1, 256);
        this.maxVoices = ParamValidation.requireRange("maxVoices", builder.maxVoices, 1, 1024);
        this.maxBuses = ParamValidation.requireRange("maxBuses", builder.maxBuses, 1, 64);
        this.masterSeed = builder.masterSeed;
        this.masterHeadroomGain = ParamValidation.requireFiniteInRange(
                "masterHeadroomGain", builder.masterHeadroomGain, 0.0f, 4.0f);
        this.masterLimiterCeiling = ParamValidation.requireFiniteInRange(
                "masterLimiterCeiling", builder.masterLimiterCeiling, 0.05f, 1.0f);
        this.respectModuleRenderIntent = builder.respectModuleRenderIntent;
    }

    public static EngineConfig defaults() {
        return builder().build();
    }

    public static Builder builder() {
        return new Builder();
    }

    public int sampleRate() { return sampleRate; }
    public int internalBlockSize() { return internalBlockSize; }
    public int maxTracks() { return maxTracks; }
    public int maxVoices() { return maxVoices; }
    public int maxBuses() { return maxBuses; }
    public long masterSeed() { return masterSeed; }
    public float masterHeadroomGain() { return masterHeadroomGain; }
    public float masterLimiterCeiling() { return masterLimiterCeiling; }
    public boolean respectModuleRenderIntent() { return respectModuleRenderIntent; }

    public RuntimeConfig toRuntimeConfig() {
        return RuntimeConfig.fromEngineConfig(this);
    }

    public static final class Builder {
        private int sampleRate = DEFAULT_SAMPLE_RATE;
        private int internalBlockSize = DEFAULT_INTERNAL_BLOCK_SIZE;
        private int maxTracks = DEFAULT_MAX_TRACKS;
        private int maxVoices = DEFAULT_MAX_VOICES;
        private int maxBuses = DEFAULT_MAX_BUSES;
        private long masterSeed = DEFAULT_MASTER_SEED;
        private float masterHeadroomGain = DEFAULT_MASTER_HEADROOM_GAIN;
        private float masterLimiterCeiling = DEFAULT_MASTER_LIMITER_CEILING;
        private boolean respectModuleRenderIntent = true;

        public Builder sampleRate(int sampleRate) { this.sampleRate = sampleRate; return this; }
        public Builder internalBlockSize(int internalBlockSize) { this.internalBlockSize = internalBlockSize; return this; }
        public Builder maxTracks(int maxTracks) { this.maxTracks = maxTracks; return this; }
        public Builder maxVoices(int maxVoices) { this.maxVoices = maxVoices; return this; }
        public Builder maxBuses(int maxBuses) { this.maxBuses = maxBuses; return this; }
        public Builder masterSeed(long masterSeed) { this.masterSeed = masterSeed; return this; }
        public Builder masterHeadroomGain(float masterHeadroomGain) { this.masterHeadroomGain = masterHeadroomGain; return this; }
        public Builder masterLimiterCeiling(float masterLimiterCeiling) { this.masterLimiterCeiling = masterLimiterCeiling; return this; }
        public Builder respectModuleRenderIntent(boolean respect) { this.respectModuleRenderIntent = respect; return this; }

        public EngineConfig build() {
            return new EngineConfig(this);
        }
    }
}
