package willow.music.tracker.core.synth;

import willow.music.tracker.core.instrument.LfoParams;

/**
 * Stateful, zero-allocation per-voice sine LFO with delay and smooth fade-in ramp.
 */
public final class Lfo {

    private double phase;
    private double phaseInc;
    private float depthCents;
    private int delaySamplesRemaining;
    private int fadeSamplesRemaining;
    private float fadeLevel;
    private float fadeStep;
    private boolean enabled;

    public void reset() {
        this.phase = 0.0;
        this.phaseInc = 0.0;
        this.depthCents = 0.0f;
        this.delaySamplesRemaining = 0;
        this.fadeSamplesRemaining = 0;
        this.fadeLevel = 0.0f;
        this.fadeStep = 0.0f;
        this.enabled = false;
    }

    public void trigger(LfoParams params, int sampleRate) {
        if (params == null || !params.isEnabled()) {
            reset();
            return;
        }
        this.enabled = true;
        this.phase = 0.0;
        this.phaseInc = params.rateHz() / (double) sampleRate;
        this.depthCents = params.depthCents();
        this.delaySamplesRemaining = Math.max(0, Math.round((params.delayMs() * 0.001f) * sampleRate));
        int fadeSamples = Math.max(0, Math.round((params.fadeInMs() * 0.001f) * sampleRate));
        if (fadeSamples <= 0) {
            this.fadeSamplesRemaining = 0;
            this.fadeLevel = 1.0f;
            this.fadeStep = 0.0f;
        } else {
            this.fadeSamplesRemaining = fadeSamples;
            this.fadeLevel = 0.0f;
            this.fadeStep = 1.0f / fadeSamples;
        }
    }

    /**
     * Returns instantaneous pitch modulation offset in cents.
     */
    public float nextCents() {
        if (!enabled) {
            return 0.0f;
        }
        if (delaySamplesRemaining > 0) {
            delaySamplesRemaining--;
            return 0.0f;
        }
        if (fadeSamplesRemaining > 0) {
            fadeLevel += fadeStep;
            fadeSamplesRemaining--;
            if (fadeSamplesRemaining == 0) {
                fadeLevel = 1.0f;
            }
        }
        float val = (float) Math.sin(phase * Oscillators.TWO_PI) * depthCents * fadeLevel;
        phase += phaseInc;
        if (phase >= 1.0) {
            phase -= 1.0;
        }
        return val;
    }

    public void advanceSilent(long frames) {
        if (!enabled) {
            return;
        }
        for (long i = 0; i < frames; i++) {
            nextCents();
        }
    }
}
