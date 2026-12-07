package willow.music.tracker.core.mixer;

import willow.music.tracker.core.dsp.AudioEffect;
import willow.music.tracker.core.instrument.ParamValidation;
import willow.music.tracker.core.sequencer.BusDef;

import java.util.Arrays;
import java.util.List;
import java.util.function.Supplier;

/**
 * Isolated audio mix bus owning its pre-allocated stereo working buffers,
 * isolated local DSP chain (ADR-005 Option A), and post-FX smoothed gain ramp.
 */
public final class BusChannel {

    private final int index;
    private final String name;
    private final float[] leftBuffer;
    private final float[] rightBuffer;
    private final AudioEffect[] effects;
    private final int sampleRate;

    private volatile float observedGain;
    private float currentGain;
    private float targetGain;
    private float gainStepPerSample;
    private int rampSamplesRemaining;

    public BusChannel(BusDef def, int sampleRate, int maxBlockSize) {
        this.index = def.index();
        this.name = def.name();
        this.sampleRate = sampleRate;
        this.leftBuffer = new float[maxBlockSize];
        this.rightBuffer = new float[maxBlockSize];

        List<Supplier<AudioEffect>> factories = def.effectFactories();
        this.effects = new AudioEffect[factories.size()];
        for (int i = 0; i < factories.size(); i++) {
            AudioEffect fx = factories.get(i).get();
            fx.prepare(sampleRate, maxBlockSize);
            this.effects[i] = fx;
        }

        this.currentGain = def.initialGain();
        this.targetGain = def.initialGain();
        this.observedGain = def.initialGain();
        this.gainStepPerSample = 0.0f;
        this.rampSamplesRemaining = 0;
    }

    public int index() {
        return index;
    }

    public String name() {
        return name;
    }

    public float[] leftBuffer() {
        return leftBuffer;
    }

    public float[] rightBuffer() {
        return rightBuffer;
    }

    public float currentGain() {
        return observedGain;
    }

    public void resetEffects() {
        for (AudioEffect effect : effects) {
            effect.reset();
        }
    }

    public void setTargetGain(float newTargetGain, float rampMs) {
        float clampedTarget = Math.max(0.0f, Math.min(2.0f, Float.isFinite(newTargetGain) ? newTargetGain : 0.0f));
        float clampedRampMs = Math.max(0.0f, Float.isFinite(rampMs) ? rampMs : 0.0f);
        this.targetGain = clampedTarget;

        int rampSamples = Math.round((clampedRampMs * 0.001f) * sampleRate);
        if (rampSamples <= 0) {
            this.currentGain = clampedTarget;
            this.observedGain = clampedTarget;
            this.gainStepPerSample = 0.0f;
            this.rampSamplesRemaining = 0;
        } else {
            this.gainStepPerSample = (clampedTarget - this.currentGain) / rampSamples;
            this.rampSamplesRemaining = rampSamples;
        }
    }

    public void clearBuffer(int frames) {
        Arrays.fill(leftBuffer, 0, frames, 0.0f);
        Arrays.fill(rightBuffer, 0, frames, 0.0f);
    }

    /**
     * Runs this bus's isolated DSP chain (always advancing internal DSP/LFO states even while muted),
     * then applies post-FX smoothed gain and accumulates into the master stereo buffers.
     */
    public void processEffectsAndMixInto(float[] masterLeft, float[] masterRight, int frames) {
        for (int e = 0; e < effects.length; e++) {
            effects[e].process(leftBuffer, rightBuffer, 0, frames);
        }

        // Fast path: strictly silent steady-state -> zero contribution to master.
        if (rampSamplesRemaining == 0 && currentGain == 0.0f) {
            observedGain = 0.0f;
            return;
        }

        if (rampSamplesRemaining == 0) {
            final float g = currentGain;
            for (int i = 0; i < frames; i++) {
                masterLeft[i] += ParamValidation.sanitizeSample(leftBuffer[i]) * g;
                masterRight[i] += ParamValidation.sanitizeSample(rightBuffer[i]) * g;
            }
            observedGain = g;
            return;
        }

        for (int i = 0; i < frames; i++) {
            if (rampSamplesRemaining > 0) {
                currentGain += gainStepPerSample;
                rampSamplesRemaining--;
                if (rampSamplesRemaining == 0) {
                    currentGain = targetGain;
                    gainStepPerSample = 0.0f;
                }
            }
            if (currentGain != 0.0f) {
                masterLeft[i] += ParamValidation.sanitizeSample(leftBuffer[i]) * currentGain;
                masterRight[i] += ParamValidation.sanitizeSample(rightBuffer[i]) * currentGain;
            }
        }
        observedGain = currentGain;
    }
}
