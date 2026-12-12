package willow.music.tracker.core.dsp;

import willow.music.tracker.core.instrument.ParamValidation;

/**
 * Mid/Side (M/S) Stereo Width processor (P1).
 * {@code width = 0.0} collapses to mono; {@code 1.0} is unity; {@code > 1.0} widens the side channel safely.
 */
public final class StereoWidthEffect implements AudioEffect {

    private final float width;

    public StereoWidthEffect(float width) {
        this.width = ParamValidation.requireFiniteInRange("width", width, 0.0f, 2.0f);
    }

    @Override
    public void prepare(int sampleRate, int maxBlockSize) {
    }

    @Override
    public void process(float[] left, float[] right, int offset, int frames) {
        final float w = this.width;
        // Energy normalization prevents excessive boost when widening
        final float norm = (w > 1.0f) ? (float) (1.0 / Math.sqrt(0.5 + 0.5 * w * w)) : 1.0f;
        for (int i = 0; i < frames; i++) {
            int idx = offset + i;
            float l = ParamValidation.sanitizeSample(left[idx]);
            float r = ParamValidation.sanitizeSample(right[idx]);
            float mid = 0.5f * (l + r);
            float side = 0.5f * (l - r) * w;
            left[idx] = ParamValidation.sanitizeSample((mid + side) * norm);
            right[idx] = ParamValidation.sanitizeSample((mid - side) * norm);
        }
    }

    @Override
    public void reset() {
    }
}
