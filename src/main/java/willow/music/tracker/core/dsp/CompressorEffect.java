package willow.music.tracker.core.dsp;

import willow.music.tracker.core.instrument.ParamValidation;

/**
 * Stereo-linked feed-forward dynamic Compressor with RMS/peak envelope detector,
 * threshold, ratio, attack/release, and makeup gain (P2).
 */
public final class CompressorEffect implements AudioEffect {

    private final float thresholdDb;
    private final float ratio;
    private final float attackMs;
    private final float releaseMs;
    private final float makeupGainLinear;

    private float attackCoeff;
    private float releaseCoeff;
    private float envLevel;
    private int sampleRate = 48_000;
    private boolean prepared = false;

    public CompressorEffect(float thresholdDb, float ratio, float attackMs, float releaseMs, float makeupGainDb) {
        this.thresholdDb = ParamValidation.requireFiniteInRange("thresholdDb", thresholdDb, -60.0f, 0.0f);
        this.ratio = ParamValidation.requireFiniteInRange("ratio", ratio, 1.0f, 20.0f);
        this.attackMs = ParamValidation.requireFiniteInRange("attackMs", attackMs, 0.2f, 200.0f);
        this.releaseMs = ParamValidation.requireFiniteInRange("releaseMs", releaseMs, 5.0f, 2000.0f);
        ParamValidation.requireFiniteInRange("makeupGainDb", makeupGainDb, -12.0f, 24.0f);
        this.makeupGainLinear = (float) Math.pow(10.0, makeupGainDb / 20.0);
    }

    public static CompressorEffect rhythmGlue() {
        return new CompressorEffect(-14.0f, 3.0f, 8.0f, 110.0f, 2.0f);
    }

    @Override
    public void prepare(int sampleRate, int maxBlockSize) {
        this.sampleRate = sampleRate;
        this.attackCoeff = (float) Math.exp(-1.0 / Math.max(1.0, (attackMs * 0.001) * sampleRate));
        this.releaseCoeff = (float) Math.exp(-1.0 / Math.max(1.0, (releaseMs * 0.001) * sampleRate));
        this.prepared = true;
        reset();
    }

    @Override
    public void process(float[] left, float[] right, int offset, int frames) {
        if (!prepared) {
            prepare(sampleRate, frames);
        }
        final float thresh = this.thresholdDb;
        final float slope = 1.0f - (1.0f / this.ratio);
        final float makeup = this.makeupGainLinear;

        for (int i = 0; i < frames; i++) {
            int idx = offset + i;
            float l = ParamValidation.sanitizeSample(left[idx]);
            float r = ParamValidation.sanitizeSample(right[idx]);
            float detector = Math.max(Math.abs(l), Math.abs(r));

            if (detector > envLevel) {
                envLevel = detector + (envLevel - detector) * attackCoeff;
            } else {
                envLevel = detector + (envLevel - detector) * releaseCoeff;
            }
            envLevel = ParamValidation.sanitizeSample(envLevel);

            float gain = makeup;
            if (envLevel > 1.0e-6f) {
                float envDb = 20.0f * (float) Math.log10(envLevel);
                if (envDb > thresh) {
                    float reductionDb = (envDb - thresh) * slope;
                    gain *= (float) Math.pow(10.0, -reductionDb / 20.0);
                }
            }
            left[idx] = ParamValidation.sanitizeSample(l * gain);
            right[idx] = ParamValidation.sanitizeSample(r * gain);
        }
    }

    @Override
    public void reset() {
        this.envLevel = 0.0f;
    }
}
