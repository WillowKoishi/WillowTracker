package willow.music.tracker.core.mixer;

import willow.music.tracker.core.dsp.AudioEffect;
import willow.music.tracker.core.dsp.EffectFactory;
import willow.music.tracker.core.dsp.EffectRegistry;
import willow.music.tracker.core.dsp.EffectSpec;
import willow.music.tracker.core.instrument.ParamValidation;
import willow.music.tracker.core.sequencer.BusDef;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Isolated audio mix bus owning its pre-allocated stereo working buffers,
 * isolated local DSP chain (ADR-005 Option A), and post-FX smoothed gain ramp.
 */
public final class BusChannel {

    private final String id;
    private final int index;
    private final String name;
    private final float[] leftBuffer;
    private final float[] rightBuffer;
    private final float[] stemLeft, stemRight;
    private boolean captureStem;
    private final AudioEffect[] effects;
    private final int sampleRate;

    private volatile float observedGain;
    private float currentGain;
    private float targetGain;
    private float gainStepPerSample;
    private int rampSamplesRemaining;

    // Multiplicative cross-pattern automation gain (never overrides interactive mute/setBusGain!)
    private float autoGain = 1.0f;
    private float autoTarget = 1.0f;
    private float autoStepPerSample = 0.0f;
    private int autoRampSamplesRemaining = 0;
    private final float[] widthCurve;
    private final float widthAlpha;
    private float width = 1, widthTarget = 1;

    public BusChannel(BusDef def, int sampleRate, int maxBlockSize) {
        this(def, sampleRate, maxBlockSize, EffectRegistry.EMPTY);
    }

    public BusChannel(BusDef def, int sampleRate, int maxBlockSize, EffectRegistry effectRegistry) {
        this.id = def.id();
        this.index = def.index();
        this.name = def.name();
        this.sampleRate = sampleRate;
        this.widthCurve = new float[maxBlockSize];
        Arrays.fill(widthCurve, 1);
        this.widthAlpha = (float) (1 - Math.exp(-1.0 / (sampleRate * .006)));
        this.leftBuffer = new float[maxBlockSize];
        this.rightBuffer = new float[maxBlockSize];
        this.stemLeft = new float[maxBlockSize];
        this.stemRight = new float[maxBlockSize];

        List<EffectSpec> specs = def.effectSpecs();
        List<AudioEffect> customFx = (effectRegistry != null)
                ? effectRegistry.createCustomEffectsForBus(def.id(), def.name())
                : List.of();
        List<AudioEffect> all = new ArrayList<>(specs.size() + customFx.size());
        for (EffectSpec spec : specs) {
            AudioEffect fx = EffectFactory.create(spec);
            fx.prepare(sampleRate, maxBlockSize);
            all.add(fx);
        }
        for (AudioEffect fx : customFx) {
            fx.prepare(sampleRate, maxBlockSize);
            all.add(fx);
        }
        this.effects = all.toArray(AudioEffect[]::new);

        this.currentGain = def.initialGain();
        this.targetGain = def.initialGain();
        this.observedGain = def.initialGain();
        this.gainStepPerSample = 0.0f;
        this.rampSamplesRemaining = 0;
    }

    public String id() { return id; }
    public int index() { return index; }
    public String name() { return name; }
    public float[] leftBuffer() { return leftBuffer; }
    public float[] rightBuffer() { return rightBuffer; }
    public int effectCount() { return effects.length; }

    public void setEffectWet(int effectIndex, float wet) {
        if (effectIndex >= 0 && effectIndex < effects.length) {
            effects[effectIndex].setWet(wet);
        }
    }

    public void setStemCapture(boolean enabled) { captureStem = enabled; }
    public void copyStem(float[] left, float[] right, int offset, int frames, float headroom) {
        if (!captureStem) throw new IllegalStateException("Stem capture disabled");
        for (int i = 0; i < frames; i++) {
            left[offset + i] = stemLeft[i] * headroom;
            right[offset + i] = stemRight[i] * headroom;
        }
    }

    public float currentGain() { return observedGain; }
    public float hostGain() { return currentGain; }
    public float automationGain() { return autoGain; }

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

    public void setAutomationGain(float newAutoGain, float rampMs) {
        float clampedTarget = Math.max(0.0f, Math.min(2.0f, Float.isFinite(newAutoGain) ? newAutoGain : 1.0f));
        float clampedRampMs = Math.max(0.0f, Float.isFinite(rampMs) ? rampMs : 0.0f);
        this.autoTarget = clampedTarget;

        int rampSamples = Math.round((clampedRampMs * 0.001f) * sampleRate);
        if (rampSamples <= 0) {
            this.autoGain = clampedTarget;
            this.autoStepPerSample = 0.0f;
            this.autoRampSamplesRemaining = 0;
        } else {
            this.autoStepPerSample = (clampedTarget - this.autoGain) / rampSamples;
            this.autoRampSamplesRemaining = rampSamples;
        }
    }

    public void clearBuffer(int frames) {
        Arrays.fill(leftBuffer, 0, frames, 0.0f);
        Arrays.fill(rightBuffer, 0, frames, 0.0f);
    }

    public void setStereoWidth(float target, boolean snap) {
        widthTarget = Math.max(0, Math.min(2, Float.isFinite(target) ? target : 1));
        if (snap) width = widthTarget;
    }

    /** Capture the control value for each render segment, before post-FX mixing later in the block. */
    public void advanceWidth(int offset, int frames) {
        if (width == widthTarget) { Arrays.fill(widthCurve, offset, offset + frames, width); return; }
        for (int i = offset; i < offset + frames; i++) {
            width += widthAlpha * (widthTarget - width);
            if (Math.abs(widthTarget - width) < 1e-6f) width = widthTarget;
            widthCurve[i] = width;
        }
    }

    /**
     * Runs this bus's isolated DSP chain (always advancing internal DSP/LFO states even while muted),
     * then applies post-FX smoothed gain and accumulates into the master stereo buffers.
     */
    public void processEffectsAndMixInto(float[] masterLeft, float[] masterRight, int frames) {
        if (captureStem) { Arrays.fill(stemLeft, 0, frames, 0); Arrays.fill(stemRight, 0, frames, 0); }
        for (int e = 0; e < effects.length; e++) {
            effects[e].process(leftBuffer, rightBuffer, 0, frames);
        }
        for (int i = 0; i < frames; i++) {
            if (widthCurve[i] == 1) continue;
            float mid = (leftBuffer[i] + rightBuffer[i]) * .5f;
            float side = (leftBuffer[i] - rightBuffer[i]) * .5f * widthCurve[i];
            leftBuffer[i] = mid + side; rightBuffer[i] = mid - side;
        }

        // Fast path: strictly silent steady-state -> zero contribution to master.
        if ((rampSamplesRemaining == 0 && currentGain == 0.0f)
                || (autoRampSamplesRemaining == 0 && autoGain == 0.0f)) {
            if (rampSamplesRemaining > 0) {
                int step = Math.min(frames, rampSamplesRemaining);
                currentGain += gainStepPerSample * step;
                rampSamplesRemaining -= step;
                if (rampSamplesRemaining == 0) { currentGain = targetGain; gainStepPerSample = 0.0f; }
            }
            if (autoRampSamplesRemaining > 0) {
                int step = Math.min(frames, autoRampSamplesRemaining);
                autoGain += autoStepPerSample * step;
                autoRampSamplesRemaining -= step;
                if (autoRampSamplesRemaining == 0) { autoGain = autoTarget; autoStepPerSample = 0.0f; }
            }
            observedGain = currentGain * autoGain;
            return;
        }

        if (rampSamplesRemaining == 0 && autoRampSamplesRemaining == 0) {
            final float g = currentGain * autoGain;
            for (int i = 0; i < frames; i++) {
                float l = ParamValidation.sanitizeSample(leftBuffer[i]) * g;
                float r = ParamValidation.sanitizeSample(rightBuffer[i]) * g;
                masterLeft[i] += l;
                masterRight[i] += r;
                if (captureStem) { stemLeft[i] = l; stemRight[i] = r; }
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
            if (autoRampSamplesRemaining > 0) {
                autoGain += autoStepPerSample;
                autoRampSamplesRemaining--;
                if (autoRampSamplesRemaining == 0) {
                    autoGain = autoTarget;
                    autoStepPerSample = 0.0f;
                }
            }
            float g = currentGain * autoGain;
            if (g != 0.0f) {
                float l = ParamValidation.sanitizeSample(leftBuffer[i]) * g;
                float r = ParamValidation.sanitizeSample(rightBuffer[i]) * g;
                masterLeft[i] += l;
                masterRight[i] += r;
                if (captureStem) { stemLeft[i] = l; stemRight[i] = r; }
            }
        }
        observedGain = currentGain * autoGain;
    }
}
