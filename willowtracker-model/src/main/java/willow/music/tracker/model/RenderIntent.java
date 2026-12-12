package willow.music.tracker.model;

import willow.music.tracker.core.instrument.ParamValidation;

/**
 * Song-level sound rendering intent separated from host runtime configuration (Taskbook §6.4).
 *
 * <p>Captures parameters that directly affect musical sound and loudness (seed, master headroom,
 * limiter ceiling/time constants, reference sample rate, minimum voice requirement). Host-only
 * concerns (block size, audio device, ring buffering, diagnostics) remain in runtime config.
 */
public record RenderIntent(
        long masterSeed,
        float masterHeadroomGain,
        float masterLimiterCeiling,
        float limiterAttackMs,
        float limiterReleaseMs,
        int referenceSampleRate,
        int requiredVoices) {

    public static final RenderIntent DEFAULT = new RenderIntent(
            ModelDefaults.DEFAULT_MASTER_SEED,
            ModelDefaults.DEFAULT_MASTER_HEADROOM_GAIN,
            ModelDefaults.DEFAULT_MASTER_LIMITER_CEILING,
            ModelDefaults.DEFAULT_LIMITER_ATTACK_MS,
            ModelDefaults.DEFAULT_LIMITER_RELEASE_MS,
            ModelDefaults.DEFAULT_SAMPLE_RATE,
            64);

    public RenderIntent {
        ParamValidation.requireFiniteInRange("masterHeadroomGain", masterHeadroomGain, 0.0f, 4.0f);
        ParamValidation.requireFiniteInRange("masterLimiterCeiling", masterLimiterCeiling, 0.05f, 1.0f);
        ParamValidation.requireFiniteInRange("limiterAttackMs", limiterAttackMs, 0.05f, 50.0f);
        ParamValidation.requireFiniteInRange("limiterReleaseMs", limiterReleaseMs, 5.0f, 1000.0f);
        ParamValidation.requireRange("referenceSampleRate", referenceSampleRate, 8_000, 192_000);
        ParamValidation.requireRange("requiredVoices", requiredVoices, 1, 1024);
    }

    public boolean isDefault() {
        return equals(DEFAULT);
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private long masterSeed = DEFAULT.masterSeed;
        private float masterHeadroomGain = DEFAULT.masterHeadroomGain;
        private float masterLimiterCeiling = DEFAULT.masterLimiterCeiling;
        private float limiterAttackMs = DEFAULT.limiterAttackMs;
        private float limiterReleaseMs = DEFAULT.limiterReleaseMs;
        private int referenceSampleRate = DEFAULT.referenceSampleRate;
        private int requiredVoices = DEFAULT.requiredVoices;

        public Builder masterSeed(long masterSeed) { this.masterSeed = masterSeed; return this; }
        public Builder masterHeadroomGain(float masterHeadroomGain) { this.masterHeadroomGain = masterHeadroomGain; return this; }
        public Builder masterLimiterCeiling(float masterLimiterCeiling) { this.masterLimiterCeiling = masterLimiterCeiling; return this; }
        public Builder limiterAttackMs(float limiterAttackMs) { this.limiterAttackMs = limiterAttackMs; return this; }
        public Builder limiterReleaseMs(float limiterReleaseMs) { this.limiterReleaseMs = limiterReleaseMs; return this; }
        public Builder referenceSampleRate(int referenceSampleRate) { this.referenceSampleRate = referenceSampleRate; return this; }
        public Builder requiredVoices(int requiredVoices) { this.requiredVoices = requiredVoices; return this; }

        public RenderIntent build() {
            return new RenderIntent(
                    masterSeed, masterHeadroomGain, masterLimiterCeiling,
                    limiterAttackMs, limiterReleaseMs, referenceSampleRate, requiredVoices);
        }
    }
}
