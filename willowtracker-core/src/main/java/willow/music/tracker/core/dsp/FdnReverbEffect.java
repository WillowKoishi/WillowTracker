package willow.music.tracker.core.dsp;

import willow.music.tracker.core.instrument.ParamValidation;

import java.util.Arrays;

/**
 * Lightweight 4-channel Hadamard Feedback Delay Network (FDN) Stereo Reverb (P1).
 *
 * <p>Uses mutually prime delay lengths, orthogonal 4x4 Hadamard energy-preserving mixing matrix,
 * per-line frequency-dependent damping, and calibrated RT60 decay time (default 1.5 s).
 * Small enough to run isolated per Bus (ADR-005 Option A) with zero heap allocation.
 */
public final class FdnReverbEffect implements AudioEffect {

    // Mutually prime base delay times in ms (~29ms, 37ms, 43ms, 53ms) for dense smooth decay
    private static final double[] BASE_DELAYS_MS = {29.7, 37.1, 43.3, 53.9};

    private final float decaySeconds;
    private final float damping; // [0.05..0.90]
    private float wet;

    private float[][] lines;
    private int[] lengths;
    private int[] writeIdx;
    private final float[] gains = new float[4];
    private final float[] dampStates = new float[4];
    private int sampleRate = 48_000;

    public FdnReverbEffect(float decaySeconds, float damping, float wet) {
        this.decaySeconds = ParamValidation.requireFiniteInRange("decaySeconds", decaySeconds, 0.1f, 10.0f);
        this.damping = ParamValidation.requireFiniteInRange("damping", damping, 0.05f, 0.90f);
        this.wet = ParamValidation.requireFiniteInRange("wet", wet, 0.0f, 1.0f);
    }

    public static FdnReverbEffect defaultRoom(float wet) {
        return new FdnReverbEffect(1.5f, 0.35f, wet);
    }

    @Override
    public void setWet(float wet) {
        if (Float.isFinite(wet)) this.wet = Math.max(0.0f, Math.min(1.0f, wet));
    }

    @Override
    public void prepare(int sampleRate, int maxBlockSize) {
        this.sampleRate = sampleRate;
        this.lines = new float[4][];
        this.lengths = new int[4];
        this.writeIdx = new int[4];
        for (int c = 0; c < 4; c++) {
            int len = Math.max(32, (int) Math.round((BASE_DELAYS_MS[c] * 0.001) * sampleRate));
            this.lengths[c] = len;
            this.lines[c] = new float[len];
            // RT60 calibration: g = 10^(-3 * delaySec / decaySec), clamped safely < 0.995
            double delaySec = len / (double) sampleRate;
            double g = Math.pow(10.0, (-3.0 * delaySec) / decaySeconds);
            this.gains[c] = (float) Math.min(0.992, Math.max(0.05, g));
        }
        reset();
    }

    @Override
    public void process(float[] left, float[] right, int offset, int frames) {
        if (lines == null) {
            prepare(sampleRate, frames);
        }
        final float dry = 1.0f - wet * 0.35f;
        final float damp = this.damping;
        final float oneMinusDamp = 1.0f - damp;

        for (int i = 0; i < frames; i++) {
            int idx = offset + i;
            float inL = ParamValidation.sanitizeSample(left[idx]);
            float inR = ParamValidation.sanitizeSample(right[idx]);

            // Read 4 delay lines + apply damping & decay gain
            float d0 = readAndDamp(0, damp, oneMinusDamp);
            float d1 = readAndDamp(1, damp, oneMinusDamp);
            float d2 = readAndDamp(2, damp, oneMinusDamp);
            float d3 = readAndDamp(3, damp, oneMinusDamp);

            // Orthogonal normalized 4x4 Hadamard feedback matrix (scale 0.5 preserves energy)
            float h0 = 0.5f * (d0 + d1 + d2 + d3);
            float h1 = 0.5f * (d0 - d1 + d2 - d3);
            float h2 = 0.5f * (d0 + d1 - d2 - d3);
            float h3 = 0.5f * (d0 - d1 - d2 + d3);

            // Inject stereo input evenly into orthogonal lines
            writeLine(0, h0 + inL * 0.5f);
            writeLine(1, h1 + inR * 0.5f);
            writeLine(2, h2 + inL * 0.5f);
            writeLine(3, h3 + inR * 0.5f);

            // Decorrelated stereo tap out (mono-compatible positive-weighted sum)
            float wetL = 0.5f * (d0 + d2 + 0.35f * d1);
            float wetR = 0.5f * (d1 + d3 + 0.35f * d2);

            left[idx] = ParamValidation.sanitizeSample(inL * dry + wetL * wet);
            right[idx] = ParamValidation.sanitizeSample(inR * dry + wetR * wet);
        }
    }

    private float readAndDamp(int c, float damp, float oneMinusDamp) {
        float raw = lines[c][writeIdx[c]];
        float lp = ParamValidation.sanitizeSample(dampStates[c] * damp + raw * oneMinusDamp);
        dampStates[c] = lp;
        return lp * gains[c];
    }

    private void writeLine(int c, float value) {
        lines[c][writeIdx[c]] = ParamValidation.sanitizeSample(value);
        int next = writeIdx[c] + 1;
        writeIdx[c] = (next >= lengths[c]) ? 0 : next;
    }

    @Override
    public void reset() {
        if (lines != null) {
            for (int c = 0; c < 4; c++) {
                Arrays.fill(lines[c], 0.0f);
                writeIdx[c] = 0;
            }
        }
        Arrays.fill(dampStates, 0.0f);
    }
}
