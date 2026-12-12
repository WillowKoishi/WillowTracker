package willow.music.tracker.core.dsp;

import willow.music.tracker.core.instrument.ParamValidation;

/**
 * Stereo circular-buffer Delay with Hermite fractional interpolation, BPM sync helper,
 * feedback high-frequency damping, optional ping-pong crossfeed, and strict stability bounds (P1).
 */
public final class StereoDelayEffect implements AudioEffect {

    private static final float MAX_DELAY_MS = 2000.0f;

    private final float delayLeftMs;
    private final float delayRightMs;
    private final float feedback;
    private final float dampingHz;
    private float wet;
    private final boolean pingPong;

    private FractionalDelayLine lineL;
    private FractionalDelayLine lineR;
    private float dampStateL;
    private float dampStateR;
    private float dampCoeff;
    private int sampleRate = 48_000;

    public StereoDelayEffect(
            float delayLeftMs,
            float delayRightMs,
            float feedback,
            float dampingHz,
            float wet,
            boolean pingPong) {
        this.delayLeftMs = ParamValidation.requireFiniteInRange("delayLeftMs", delayLeftMs, 1.0f, MAX_DELAY_MS);
        this.delayRightMs = ParamValidation.requireFiniteInRange("delayRightMs", delayRightMs, 1.0f, MAX_DELAY_MS);
        this.feedback = ParamValidation.requireFiniteInRange("feedback", feedback, 0.0f, 0.90f);
        this.dampingHz = ParamValidation.requireFiniteInRange("dampingHz", dampingHz, 200.0f, 20_000.0f);
        this.wet = ParamValidation.requireFiniteInRange("wet", wet, 0.0f, 1.0f);
        this.pingPong = pingPong;
    }

    /**
     * Creates a BPM-synchronized stereo delay (e.g. dotted eighth = 0.75 beats, quarter = 1.0 beat).
     */
    public static StereoDelayEffect bpmSynced(
            double bpm,
            double beatsLeft,
            double beatsRight,
            float feedback,
            float dampingHz,
            float wet,
            boolean pingPong) {
        ParamValidation.requireFiniteInRange("bpm", bpm, 20.0, 400.0);
        float msL = (float) Math.min(MAX_DELAY_MS, Math.max(1.0, (60_000.0 / bpm) * beatsLeft));
        float msR = (float) Math.min(MAX_DELAY_MS, Math.max(1.0, (60_000.0 / bpm) * beatsRight));
        return new StereoDelayEffect(msL, msR, feedback, dampingHz, wet, pingPong);
    }

    @Override
    public void setWet(float wet) {
        if (Float.isFinite(wet)) this.wet = Math.max(0.0f, Math.min(1.0f, wet));
    }

    @Override
    public void prepare(int sampleRate, int maxBlockSize) {
        this.sampleRate = sampleRate;
        int maxSamples = (int) Math.ceil((Math.max(delayLeftMs, delayRightMs) * 0.001) * sampleRate) + 8;
        if (lineL == null) {
            lineL = new FractionalDelayLine(maxSamples);
            lineR = new FractionalDelayLine(maxSamples);
        } else {
            lineL.resizeIfNeeded(maxSamples);
            lineR.resizeIfNeeded(maxSamples);
        }
        double omega = 2.0 * Math.PI * Math.min(dampingHz, sampleRate * 0.45) / sampleRate;
        this.dampCoeff = (float) (omega / (1.0 + omega));
        reset();
    }

    @Override
    public void process(float[] left, float[] right, int offset, int frames) {
        if (lineL == null) {
            prepare(sampleRate, frames);
        }
        final double sampL = (delayLeftMs * 0.001) * sampleRate;
        final double sampR = (delayRightMs * 0.001) * sampleRate;
        final float dry = 1.0f - wet * 0.35f;

        for (int i = 0; i < frames; i++) {
            int idx = offset + i;
            float inL = ParamValidation.sanitizeSample(left[idx]);
            float inR = ParamValidation.sanitizeSample(right[idx]);

            float tapL = lineL.readHermite(sampL);
            float tapR = lineR.readHermite(sampR);

            // 1-pole LPF damping in feedback path
            dampStateL = ParamValidation.sanitizeSample(dampStateL + dampCoeff * (tapL - dampStateL));
            dampStateR = ParamValidation.sanitizeSample(dampStateR + dampCoeff * (tapR - dampStateR));

            if (pingPong) {
                lineL.write(inL + dampStateR * feedback);
                lineR.write(inR + dampStateL * feedback);
            } else {
                lineL.write(inL + dampStateL * feedback);
                lineR.write(inR + dampStateR * feedback);
            }

            left[idx] = ParamValidation.sanitizeSample(inL * dry + tapL * wet);
            right[idx] = ParamValidation.sanitizeSample(inR * dry + tapR * wet);
        }
    }

    @Override
    public void reset() {
        if (lineL != null) {
            lineL.reset();
            lineR.reset();
        }
        dampStateL = 0.0f;
        dampStateR = 0.0f;
    }
}
