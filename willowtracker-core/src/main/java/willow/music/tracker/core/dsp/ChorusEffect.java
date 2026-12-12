package willow.music.tracker.core.dsp;

import willow.music.tracker.core.instrument.ParamValidation;
import willow.music.tracker.core.synth.Oscillators;

/**
 * Stereo modulated fractional-delay Chorus effect (P0).
 *
 * <p>Uses Hermite-interpolated delay lines with subtle stereo LFO phase offset
 * (default 90 deg / quadrature to add lush width while preserving strong mono compatibility).
 */
public final class ChorusEffect implements AudioEffect {

    private final float rateHz;
    private final float baseDelayMs;
    private final float depthMs;
    private float wet;
    private final double stereoPhaseOffset; // in [0..1) cycles

    private FractionalDelayLine delayL;
    private FractionalDelayLine delayR;
    private int sampleRate = 48_000;
    private double lfoPhase = 0.0;

    public ChorusEffect(float rateHz, float baseDelayMs, float depthMs, float wet) {
        this(rateHz, baseDelayMs, depthMs, wet, 0.25); // 90 deg default (mono-safe)
    }

    public ChorusEffect(float rateHz, float baseDelayMs, float depthMs, float wet, double stereoPhaseOffset) {
        this.rateHz = ParamValidation.requireFiniteInRange("rateHz", rateHz, 0.05f, 10.0f);
        this.baseDelayMs = ParamValidation.requireFiniteInRange("baseDelayMs", baseDelayMs, 2.0f, 50.0f);
        this.depthMs = ParamValidation.requireFiniteInRange("depthMs", depthMs, 0.0f, baseDelayMs - 0.5f);
        this.wet = ParamValidation.requireFiniteInRange("wet", wet, 0.0f, 1.0f);
        this.stereoPhaseOffset = ParamValidation.requireFiniteInRange("stereoPhaseOffset", stereoPhaseOffset, 0.0, 0.5);
    }

    @Override
    public void setWet(float wet) {
        if (Float.isFinite(wet)) this.wet = Math.max(0.0f, Math.min(1.0f, wet));
    }

    @Override
    public void prepare(int sampleRate, int maxBlockSize) {
        this.sampleRate = sampleRate;
        int maxSamples = (int) Math.ceil(((baseDelayMs + depthMs + 2.0) * 0.001) * sampleRate);
        if (delayL == null) {
            delayL = new FractionalDelayLine(maxSamples);
            delayR = new FractionalDelayLine(maxSamples);
        } else {
            delayL.resizeIfNeeded(maxSamples);
            delayR.resizeIfNeeded(maxSamples);
        }
        reset();
    }

    @Override
    public void process(float[] left, float[] right, int offset, int frames) {
        if (delayL == null) {
            prepare(sampleRate, frames);
        }
        final double phaseInc = rateHz / (double) sampleRate;
        final double baseSamples = (baseDelayMs * 0.001) * sampleRate;
        final double depthSamples = (depthMs * 0.001) * sampleRate;
        final float dry = 1.0f - wet * 0.5f;

        for (int i = 0; i < frames; i++) {
            int idx = offset + i;
            float inL = ParamValidation.sanitizeSample(left[idx]);
            float inR = ParamValidation.sanitizeSample(right[idx]);

            double lfoL = Math.sin(lfoPhase * Oscillators.TWO_PI);
            double lfoR = Math.sin((lfoPhase + stereoPhaseOffset) * Oscillators.TWO_PI);

            float wetL = delayL.readHermite(baseSamples + lfoL * depthSamples);
            float wetR = delayR.readHermite(baseSamples + lfoR * depthSamples);

            delayL.write(inL);
            delayR.write(inR);

            left[idx] = ParamValidation.sanitizeSample(inL * dry + wetL * wet);
            right[idx] = ParamValidation.sanitizeSample(inR * dry + wetR * wet);

            lfoPhase += phaseInc;
            if (lfoPhase >= 1.0) {
                lfoPhase -= 1.0;
            }
        }
    }

    @Override
    public void reset() {
        if (delayL != null) {
            delayL.reset();
            delayR.reset();
        }
        lfoPhase = 0.0;
    }
}
