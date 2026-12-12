package willow.music.tracker.core.dsp;

import willow.music.tracker.core.instrument.ParamValidation;

/**
 * Stereo RBJ Audio EQ Cookbook Biquad filter (P1): HPF, LPF, Low Shelf, High Shelf, Peaking EQ.
 * Uses Transposed Direct Form II for low numerical noise and zero allocation.
 */
public final class BiquadEqEffect implements AudioEffect {

    public enum Type {
        HPF,
        LPF,
        LOW_SHELF,
        HIGH_SHELF,
        PEAKING
    }

    private final Type type;
    private final float freqHz;
    private final float q;
    private final float gainDb;

    private double b0 = 1.0, b1 = 0.0, b2 = 0.0, a1 = 0.0, a2 = 0.0;
    private double z1L, z2L, z1R, z2R;
    private int sampleRate = 48_000;
    private boolean prepared = false;

    public BiquadEqEffect(Type type, float freqHz, float q, float gainDb) {
        this.type = type != null ? type : Type.PEAKING;
        this.freqHz = ParamValidation.requireFiniteInRange("freqHz", freqHz, 20.0f, 20_000.0f);
        this.q = ParamValidation.requireFiniteInRange("q", q, 0.1f, 12.0f);
        this.gainDb = ParamValidation.requireFiniteInRange("gainDb", gainDb, -24.0f, 24.0f);
    }

    public static BiquadEqEffect hpf(float freqHz) {
        return new BiquadEqEffect(Type.HPF, freqHz, 0.7071f, 0.0f);
    }

    public static BiquadEqEffect lpf(float freqHz) {
        return new BiquadEqEffect(Type.LPF, freqHz, 0.7071f, 0.0f);
    }

    public static BiquadEqEffect lpf(float freqHz, float q) {
        return new BiquadEqEffect(Type.LPF, freqHz, q, 0.0f);
    }

    public static BiquadEqEffect lowShelf(float freqHz, float gainDb) {
        return new BiquadEqEffect(Type.LOW_SHELF, freqHz, 0.7071f, gainDb);
    }

    public static BiquadEqEffect highShelf(float freqHz, float gainDb) {
        return new BiquadEqEffect(Type.HIGH_SHELF, freqHz, 0.7071f, gainDb);
    }

    public static BiquadEqEffect peaking(float freqHz, float q, float gainDb) {
        return new BiquadEqEffect(Type.PEAKING, freqHz, q, gainDb);
    }

    @Override
    public void prepare(int sampleRate, int maxBlockSize) {
        this.sampleRate = sampleRate;
        computeCoefficients(sampleRate);
        this.prepared = true;
        reset();
    }

    private void computeCoefficients(int sr) {
        double fc = Math.min(freqHz, sr * 0.45);
        double w0 = 2.0 * Math.PI * fc / sr;
        double cosW0 = Math.cos(w0);
        double sinW0 = Math.sin(w0);
        double alpha = sinW0 / (2.0 * q);
        double aAmp = Math.pow(10.0, gainDb / 40.0);

        double bb0, bb1, bb2, aa0, aa1, aa2;
        switch (type) {
            case HPF -> {
                bb0 = (1.0 + cosW0) * 0.5;
                bb1 = -(1.0 + cosW0);
                bb2 = (1.0 + cosW0) * 0.5;
                aa0 = 1.0 + alpha;
                aa1 = -2.0 * cosW0;
                aa2 = 1.0 - alpha;
            }
            case LPF -> {
                bb0 = (1.0 - cosW0) * 0.5;
                bb1 = 1.0 - cosW0;
                bb2 = (1.0 - cosW0) * 0.5;
                aa0 = 1.0 + alpha;
                aa1 = -2.0 * cosW0;
                aa2 = 1.0 - alpha;
            }
            case PEAKING -> {
                bb0 = 1.0 + alpha * aAmp;
                bb1 = -2.0 * cosW0;
                bb2 = 1.0 - alpha * aAmp;
                aa0 = 1.0 + alpha / aAmp;
                aa1 = -2.0 * cosW0;
                aa2 = 1.0 - alpha / aAmp;
            }
            case LOW_SHELF -> {
                double twoSqrtAAlpha = 2.0 * Math.sqrt(aAmp) * alpha;
                bb0 = aAmp * ((aAmp + 1.0) - (aAmp - 1.0) * cosW0 + twoSqrtAAlpha);
                bb1 = 2.0 * aAmp * ((aAmp - 1.0) - (aAmp + 1.0) * cosW0);
                bb2 = aAmp * ((aAmp + 1.0) - (aAmp - 1.0) * cosW0 - twoSqrtAAlpha);
                aa0 = (aAmp + 1.0) + (aAmp - 1.0) * cosW0 + twoSqrtAAlpha;
                aa1 = -2.0 * ((aAmp - 1.0) + (aAmp + 1.0) * cosW0);
                aa2 = (aAmp + 1.0) + (aAmp - 1.0) * cosW0 - twoSqrtAAlpha;
            }
            case HIGH_SHELF -> {
                double twoSqrtAAlpha = 2.0 * Math.sqrt(aAmp) * alpha;
                bb0 = aAmp * ((aAmp + 1.0) + (aAmp - 1.0) * cosW0 + twoSqrtAAlpha);
                bb1 = -2.0 * aAmp * ((aAmp - 1.0) + (aAmp + 1.0) * cosW0);
                bb2 = aAmp * ((aAmp + 1.0) + (aAmp - 1.0) * cosW0 - twoSqrtAAlpha);
                aa0 = (aAmp + 1.0) - (aAmp - 1.0) * cosW0 + twoSqrtAAlpha;
                aa1 = 2.0 * ((aAmp - 1.0) - (aAmp + 1.0) * cosW0);
                aa2 = (aAmp + 1.0) - (aAmp - 1.0) * cosW0 - twoSqrtAAlpha;
            }
            default -> {
                bb0 = 1.0; bb1 = 0.0; bb2 = 0.0; aa0 = 1.0; aa1 = 0.0; aa2 = 0.0;
            }
        }
        double invA0 = 1.0 / aa0;
        this.b0 = bb0 * invA0;
        this.b1 = bb1 * invA0;
        this.b2 = bb2 * invA0;
        this.a1 = aa1 * invA0;
        this.a2 = aa2 * invA0;
    }

    @Override
    public void process(float[] left, float[] right, int offset, int frames) {
        if (!prepared) {
            prepare(sampleRate, frames);
        }
        for (int i = 0; i < frames; i++) {
            int idx = offset + i;
            double xL = ParamValidation.sanitizeSample(left[idx]);
            double yL = b0 * xL + z1L;
            z1L = flush(b1 * xL - a1 * yL + z2L);
            z2L = flush(b2 * xL - a2 * yL);
            left[idx] = ParamValidation.sanitizeSample((float) yL);

            double xR = ParamValidation.sanitizeSample(right[idx]);
            double yR = b0 * xR + z1R;
            z1R = flush(b1 * xR - a1 * yR + z2R);
            z2R = flush(b2 * xR - a2 * yR);
            right[idx] = ParamValidation.sanitizeSample((float) yR);
        }
    }

    @Override
    public void reset() {
        z1L = 0.0;
        z2L = 0.0;
        z1R = 0.0;
        z2R = 0.0;
    }

    private static double flush(double v) {
        return (!Double.isFinite(v) || Math.abs(v) < 1.0e-25) ? 0.0 : v;
    }
}
