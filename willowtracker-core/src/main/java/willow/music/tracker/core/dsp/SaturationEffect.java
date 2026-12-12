package willow.music.tracker.core.dsp;

import willow.music.tracker.core.instrument.ParamValidation;

/**
 * Soft-clipping analog Saturation effect with optional 2x oversampling to reduce aliasing (P1).
 */
public final class SaturationEffect implements AudioEffect {

    private final float drive;
    private float wet;
    private final boolean oversample2x;

    private float prevInL;
    private float prevInR;
    private float prevShapedL;
    private float prevShapedR;

    public SaturationEffect(float drive, float wet, boolean oversample2x) {
        this.drive = ParamValidation.requireFiniteInRange("drive", drive, 1.0f, 10.0f);
        this.wet = ParamValidation.requireFiniteInRange("wet", wet, 0.0f, 1.0f);
        this.oversample2x = oversample2x;
    }

    public static SaturationEffect subtleWarmth() {
        return new SaturationEffect(1.8f, 0.55f, true);
    }

    @Override
    public void setWet(float wet) {
        if (Float.isFinite(wet)) this.wet = Math.max(0.0f, Math.min(1.0f, wet));
    }

    @Override
    public void prepare(int sampleRate, int maxBlockSize) {
        reset();
    }

    @Override
    public void process(float[] left, float[] right, int offset, int frames) {
        final float drv = this.drive;
        final float invNorm = 1.0f / (float) Math.tanh(drv);
        final float dry = 1.0f - wet;

        for (int i = 0; i < frames; i++) {
            int idx = offset + i;
            float inL = ParamValidation.sanitizeSample(left[idx]);
            float inR = ParamValidation.sanitizeSample(right[idx]);

            float shapedL;
            float shapedR;
            if (oversample2x) {
                float midL = 0.5f * (prevInL + inL);
                float midR = 0.5f * (prevInR + inR);
                float s0L = shape(midL, drv, invNorm);
                float s1L = shape(inL, drv, invNorm);
                float s0R = shape(midR, drv, invNorm);
                float s1R = shape(inR, drv, invNorm);
                // Simple linear-phase 3-tap box/triangular downsampling filter (0.25, 0.5, 0.25)
                shapedL = 0.25f * prevShapedL + 0.5f * s0L + 0.25f * s1L;
                shapedR = 0.25f * prevShapedR + 0.5f * s0R + 0.25f * s1R;
                prevInL = inL;
                prevInR = inR;
                prevShapedL = s1L;
                prevShapedR = s1R;
            } else {
                shapedL = shape(inL, drv, invNorm);
                shapedR = shape(inR, drv, invNorm);
            }

            left[idx] = ParamValidation.sanitizeSample(inL * dry + shapedL * wet);
            right[idx] = ParamValidation.sanitizeSample(inR * dry + shapedR * wet);
        }
    }

    private static float shape(float x, float drive, float invNorm) {
        return (float) Math.tanh(x * drive) * invNorm;
    }

    @Override
    public void reset() {
        prevInL = 0.0f;
        prevInR = 0.0f;
        prevShapedL = 0.0f;
        prevShapedR = 0.0f;
    }
}
