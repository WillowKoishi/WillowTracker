package willow.music.tracker.core.dsp;

import willow.music.tracker.core.instrument.ParamValidation;

/**
 * Stereo Bus/Insert TPT SVF filter effect with per-sample cutoff smoothing.
 */
public final class SvfFilterEffect implements AudioEffect {

    private final TptSvfFilter.Mode mode;
    private final TptSvfFilter filterL = new TptSvfFilter();
    private final TptSvfFilter filterR = new TptSvfFilter();

    private int sampleRate = 48_000;
    private float targetCutoffHz;
    private float currentCutoffHz;
    private float targetQ;
    private float currentQ;
    private float smoothCoeff = 0.01f;

    public SvfFilterEffect(TptSvfFilter.Mode mode, float cutoffHz, float q) {
        this.mode = mode != null ? mode : TptSvfFilter.Mode.LPF12;
        this.targetCutoffHz = ParamValidation.requireFiniteInRange("cutoffHz", cutoffHz, 20.0f, 20_000.0f);
        this.currentCutoffHz = this.targetCutoffHz;
        this.targetQ = ParamValidation.requireFiniteInRange("q", q, 0.5f, 10.0f);
        this.currentQ = this.targetQ;
    }

    public void setTargetCutoffHz(float cutoffHz) {
        this.targetCutoffHz = ParamValidation.requireFiniteInRange("cutoffHz", cutoffHz, 20.0f, 20_000.0f);
    }

    public void setTargetQ(float q) {
        this.targetQ = ParamValidation.requireFiniteInRange("q", q, 0.5f, 10.0f);
    }

    @Override
    public void prepare(int sampleRate, int maxBlockSize) {
        this.sampleRate = sampleRate;
        // ~10 ms smoothing time constant
        this.smoothCoeff = 1.0f - (float) Math.exp(-1.0 / (sampleRate * 0.010));
        reset();
    }

    @Override
    public void process(float[] left, float[] right, int offset, int frames) {
        for (int i = 0; i < frames; i++) {
            currentCutoffHz += smoothCoeff * (targetCutoffHz - currentCutoffHz);
            currentQ += smoothCoeff * (targetQ - currentQ);
            int idx = offset + i;
            left[idx] = filterL.processSample(left[idx], mode, currentCutoffHz, currentQ, sampleRate);
            right[idx] = filterR.processSample(right[idx], mode, currentCutoffHz, currentQ, sampleRate);
        }
    }

    @Override
    public void reset() {
        filterL.reset();
        filterR.reset();
        currentCutoffHz = targetCutoffHz;
        currentQ = targetQ;
    }
}
