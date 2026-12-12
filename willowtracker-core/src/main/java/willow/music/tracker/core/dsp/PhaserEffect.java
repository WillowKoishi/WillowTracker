package willow.music.tracker.core.dsp;

import willow.music.tracker.core.instrument.ParamValidation;
import willow.music.tracker.core.synth.Oscillators;

import java.util.Arrays;

/**
 * Stereo 4- or 6-stage All-Pass Phaser effect with logarithmic LFO sweep,
 * bounded feedback, and mono-compatible stereo LFO phase offset (P0).
 */
public final class PhaserEffect implements AudioEffect {

    private final int stages;
    private final float rateHz;
    private final float minFreqHz;
    private final float maxFreqHz;
    private final float feedback;
    private float wet;
    private final double stereoPhaseOffset;

    private final double[] zL;
    private final double[] zR;
    private double fbL;
    private double fbR;
    private double lfoPhase;
    private int sampleRate = 48_000;

    public PhaserEffect(
            int stages,
            float rateHz,
            float minFreqHz,
            float maxFreqHz,
            float feedback,
            float wet,
            double stereoPhaseOffset) {
        if (stages != 4 && stages != 6 && stages != 8) {
            throw new IllegalArgumentException("Phaser stages must be 4, 6, or 8, got: " + stages);
        }
        this.stages = stages;
        this.rateHz = ParamValidation.requireFiniteInRange("rateHz", rateHz, 0.02f, 15.0f);
        this.minFreqHz = ParamValidation.requireFiniteInRange("minFreqHz", minFreqHz, 40.0f, 10_000.0f);
        this.maxFreqHz = ParamValidation.requireFiniteInRange("maxFreqHz", maxFreqHz, minFreqHz + 10.0f, 16_000.0f);
        // Strictly clamp feedback inside stable range to prevent self-oscillation blowup.
        this.feedback = ParamValidation.requireFiniteInRange("feedback", feedback, -0.85f, 0.85f);
        this.wet = ParamValidation.requireFiniteInRange("wet", wet, 0.0f, 1.0f);
        // Limit phase offset to <= 0.25 cycles (90 deg) by default so mono sum retains strong energy.
        this.stereoPhaseOffset = ParamValidation.requireFiniteInRange("stereoPhaseOffset", stereoPhaseOffset, 0.0, 0.5);
        this.zL = new double[stages];
        this.zR = new double[stages];
    }

    /**
     * Creates the 6-stage Phaser matching Veridis Quo §3.5 starting tuning
     * (0.25 Hz, 250-2000 Hz, feedback 0.25, wet 0.5, mono-safe 60-degree L/R offset).
     */
    public static PhaserEffect veridisQuoPadDefault() {
        return new PhaserEffect(6, 0.25f, 250.0f, 2000.0f, 0.25f, 0.50f, 1.0 / 6.0);
    }

    @Override
    public void setWet(float wet) {
        if (Float.isFinite(wet)) this.wet = Math.max(0.0f, Math.min(1.0f, wet));
    }

    @Override
    public void prepare(int sampleRate, int maxBlockSize) {
        this.sampleRate = sampleRate;
        reset();
    }

    @Override
    public void process(float[] left, float[] right, int offset, int frames) {
        final double phaseInc = rateHz / (double) sampleRate;
        final double logMin = Math.log(minFreqHz);
        final double logSpan = Math.log(maxFreqHz) - logMin;
        final float dry = 1.0f - wet * 0.5f;

        for (int i = 0; i < frames; i++) {
            int idx = offset + i;
            double inL = ParamValidation.sanitizeSample(left[idx]);
            double inR = ParamValidation.sanitizeSample(right[idx]);

            double lfoL = 0.5 + 0.5 * Math.sin(lfoPhase * Oscillators.TWO_PI);
            double lfoR = 0.5 + 0.5 * Math.sin((lfoPhase + stereoPhaseOffset) * Oscillators.TWO_PI);

            double fcL = Math.exp(logMin + lfoL * logSpan);
            double fcR = Math.exp(logMin + lfoR * logSpan);

            double aL = allpassCoeff(fcL, sampleRate);
            double aR = allpassCoeff(fcR, sampleRate);

            double yL = inL + fbL * feedback;
            for (int s = 0; s < stages; s++) {
                double out = -aL * yL + zL[s];
                zL[s] = flushDenormal(yL + aL * out);
                yL = out;
            }
            fbL = flushDenormal(Math.tanh(yL));

            double yR = inR + fbR * feedback;
            for (int s = 0; s < stages; s++) {
                double out = -aR * yR + zR[s];
                zR[s] = flushDenormal(yR + aR * out);
                yR = out;
            }
            fbR = flushDenormal(Math.tanh(yR));

            left[idx] = ParamValidation.sanitizeSample((float) (inL * dry + yL * wet));
            right[idx] = ParamValidation.sanitizeSample((float) (inR * dry + yR * wet));

            lfoPhase += phaseInc;
            if (lfoPhase >= 1.0) {
                lfoPhase -= 1.0;
            }
        }
    }

    @Override
    public void reset() {
        Arrays.fill(zL, 0.0);
        Arrays.fill(zR, 0.0);
        fbL = 0.0;
        fbR = 0.0;
        lfoPhase = 0.0;
    }

    private static double allpassCoeff(double fc, int sr) {
        double t = Math.tan(Math.PI * Math.min(fc, sr * 0.42) / sr);
        return (1.0 - t) / (1.0 + t);
    }

    private static double flushDenormal(double v) {
        return (!Double.isFinite(v) || Math.abs(v) < 1.0e-25) ? 0.0 : v;
    }
}
