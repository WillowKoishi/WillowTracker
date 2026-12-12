package willow.music.tracker.core.dsp;

import willow.music.tracker.core.instrument.FilterMode;
import willow.music.tracker.core.instrument.ParamValidation;

/**
 * Topology-Preserving Transform (TPT) Zero-Delay Feedback State Variable Filter (Cytomic/Simper).
 *
 * <p>Supports 12 dB/oct LPF, cascaded 24 dB/oct LPF (with inter-stage soft warmth), 12 dB/oct HPF,
 * 12 dB/oct BPF, and 12 dB/oct Notch. Unconditionally stable across rapid cutoff/resonance modulation
 * with zero heap allocation.
 */
public final class TptSvfFilter {

    public enum Mode {
        NONE(FilterMode.NONE),
        LPF12(FilterMode.LPF12),
        LPF24(FilterMode.LPF24),
        HPF12(FilterMode.HPF12),
        BPF12(FilterMode.BPF12),
        NOTCH12(FilterMode.NOTCH12);

        private final FilterMode modelMode;

        Mode(FilterMode modelMode) {
            this.modelMode = modelMode;
        }

        public FilterMode toFilterMode() {
            return modelMode;
        }
    }

    public static final float MIN_CUTOFF_HZ = 20.0f;
    public static final float MIN_Q = 0.5f;
    public static final float MAX_Q = 10.0f;

    // Stage 1 integrator states
    private double ic1eq1;
    private double ic2eq1;
    // Stage 2 integrator states (used for LPF24 cascade)
    private double ic1eq2;
    private double ic2eq2;

    private double lastCutoffHz = -1.0;
    private double lastQ = -1.0;
    private int lastSampleRate = -1;

    private double g;
    private double k1;
    private double a11;
    private double a21;
    private double a31;

    private double k2;
    private double a12;
    private double a22;
    private double a32;

    public void reset() {
        ic1eq1 = 0.0;
        ic2eq1 = 0.0;
        ic1eq2 = 0.0;
        ic2eq2 = 0.0;
    }

    public float processSample(float input, Mode mode, double cutoffHz, double q, int sampleRate) {
        return processSample(input, mode == null ? FilterMode.NONE : mode.toFilterMode(), cutoffHz, q, sampleRate);
    }

    public float processSample(float input, FilterMode mode, double cutoffHz, double q, int sampleRate) {
        if (mode == null || mode == FilterMode.NONE) {
            return input;
        }
        updateCoefficientsIfNeeded(cutoffHz, q, sampleRate, mode == FilterMode.LPF24);

        double v0 = Double.isFinite(input) ? input : 0.0;
        double v3 = v0 - ic2eq1;
        double v1 = a11 * ic1eq1 + a21 * v3;
        double v2 = ic2eq1 + a21 * ic1eq1 + a31 * v3;
        ic1eq1 = flushDenormal(2.0 * v1 - ic1eq1);
        ic2eq1 = flushDenormal(2.0 * v2 - ic2eq1);

        return switch (mode) {
            case LPF12 -> ParamValidation.sanitizeSample((float) v2);
            case BPF12 -> ParamValidation.sanitizeSample((float) v1);
            case HPF12 -> ParamValidation.sanitizeSample((float) (v0 - k1 * v1 - v2));
            case NOTCH12 -> ParamValidation.sanitizeSample((float) (v0 - k1 * v1));
            case LPF24 -> {
                // Softly tame extreme resonance between cascaded 12 dB stages for warm 24 dB analog feel
                double stage2In = (q > 1.5) ? Math.tanh(v2) : v2;
                double s2v3 = stage2In - ic2eq2;
                double s2v1 = a12 * ic1eq2 + a22 * s2v3;
                double s2v2 = ic2eq2 + a22 * ic1eq2 + a32 * s2v3;
                ic1eq2 = flushDenormal(2.0 * s2v1 - ic1eq2);
                ic2eq2 = flushDenormal(2.0 * s2v2 - ic2eq2);
                yield ParamValidation.sanitizeSample((float) s2v2);
            }
            case NONE -> input;
        };
    }

    private void updateCoefficientsIfNeeded(double cutoffHz, double q, int sampleRate, boolean cascaded24) {
        double maxCutoff = sampleRate * 0.45;
        double clampedFc = Math.max(MIN_CUTOFF_HZ, Math.min(maxCutoff, Double.isFinite(cutoffHz) ? cutoffHz : 1000.0));
        double clampedQ = Math.max(MIN_Q, Math.min(MAX_Q, Double.isFinite(q) ? q : 0.7071));

        if (sampleRate == lastSampleRate
                && Math.abs(clampedFc - lastCutoffHz) < 1.0e-3
                && Math.abs(clampedQ - lastQ) < 1.0e-4) {
            return;
        }

        this.lastSampleRate = sampleRate;
        this.lastCutoffHz = clampedFc;
        this.lastQ = clampedQ;

        this.g = Math.tan(Math.PI * clampedFc / sampleRate);

        if (cascaded24) {
            // Split Q across two 2nd-order stages for smooth 4-pole Butterworth/resonant response
            double q1 = Math.max(0.5412, clampedQ * 0.65);
            double q2 = Math.max(0.7071, clampedQ * 0.90);
            this.k1 = 1.0 / q1;
            this.a11 = 1.0 / (1.0 + g * (g + k1));
            this.a21 = g * a11;
            this.a31 = g * a21;

            this.k2 = 1.0 / q2;
            this.a12 = 1.0 / (1.0 + g * (g + k2));
            this.a22 = g * a12;
            this.a32 = g * a22;
        } else {
            this.k1 = 1.0 / clampedQ;
            this.a11 = 1.0 / (1.0 + g * (g + k1));
            this.a21 = g * a11;
            this.a31 = g * a21;
        }
    }

    private static double flushDenormal(double x) {
        if (!Double.isFinite(x) || Math.abs(x) < 1.0e-25) {
            return 0.0;
        }
        return x;
    }
}
