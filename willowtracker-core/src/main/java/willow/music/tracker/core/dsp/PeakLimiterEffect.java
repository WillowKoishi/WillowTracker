package willow.music.tracker.core.dsp;

import willow.music.tracker.core.instrument.ParamValidation;

/**
 * Stereo-linked Peak Limiter with fast attack, smooth release, and hard ceiling guarantee (P0).
 *
 * <p>Zero-latency by default (preserving exact wet/dry alignment); preserves exact {@code 0.0f}
 * on silent inputs and guarantees output samples never exceed {@code [-ceiling, +ceiling]}.
 */
public final class PeakLimiterEffect implements AudioEffect {

    private final float ceiling;
    private final float attackMs;
    private final float releaseMs;

    private float attackCoeff;
    private float releaseCoeff;
    private float currentGain = 1.0f;
    private int sampleRate = 48_000;

    public PeakLimiterEffect(float ceiling, float attackMs, float releaseMs) {
        this.ceiling = ParamValidation.requireFiniteInRange("ceiling", ceiling, 0.05f, 1.0f);
        this.attackMs = ParamValidation.requireFiniteInRange("attackMs", attackMs, 0.05f, 50.0f);
        this.releaseMs = ParamValidation.requireFiniteInRange("releaseMs", releaseMs, 5.0f, 2000.0f);
    }

    public static PeakLimiterEffect masterDefault() {
        // -1 dBFS ceiling (~0.89125), 0.3 ms attack, 80 ms release
        return new PeakLimiterEffect(0.8912509f, 0.3f, 80.0f);
    }

    @Override
    public void prepare(int sampleRate, int maxBlockSize) {
        this.sampleRate = sampleRate;
        this.attackCoeff = (float) Math.exp(-1.0 / Math.max(1.0, (attackMs * 0.001) * sampleRate));
        this.releaseCoeff = (float) Math.exp(-1.0 / Math.max(1.0, (releaseMs * 0.001) * sampleRate));
        reset();
    }

    @Override
    public void process(float[] left, float[] right, int offset, int frames) {
        if (attackCoeff == 0.0f && releaseCoeff == 0.0f) {
            prepare(sampleRate, frames);
        }
        final float ceil = this.ceiling;
        for (int i = 0; i < frames; i++) {
            int idx = offset + i;
            float l = ParamValidation.sanitizeSample(left[idx]);
            float r = ParamValidation.sanitizeSample(right[idx]);

            float peak = Math.max(Math.abs(l), Math.abs(r));
            float targetGain = (peak > ceil) ? (ceil / peak) : 1.0f;

            if (targetGain < currentGain) {
                currentGain = targetGain + (currentGain - targetGain) * attackCoeff;
            } else {
                currentGain = targetGain + (currentGain - targetGain) * releaseCoeff;
            }
            if (currentGain > 0.99999f) {
                currentGain = 1.0f;
            }

            float outL = l * currentGain;
            float outR = r * currentGain;

            // Strict brickwall guard for instantaneous transients faster than attack time
            if (outL > ceil) outL = ceil;
            else if (outL < -ceil) outL = -ceil;
            if (outR > ceil) outR = ceil;
            else if (outR < -ceil) outR = -ceil;

            left[idx] = outL;
            right[idx] = outR;
        }
    }

    @Override
    public void reset() {
        this.currentGain = 1.0f;
    }

    public float currentGainReduction() {
        return currentGain;
    }
}
