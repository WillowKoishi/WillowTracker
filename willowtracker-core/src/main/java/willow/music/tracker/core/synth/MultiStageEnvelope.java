package willow.music.tracker.core.synth;

import willow.music.tracker.core.instrument.MultiStageEnvelopeParams;

/**
 * Stateful, zero-allocation 4-stage Rate/Level envelope generator supporting both
 * standard ADSR and authentic DX7 4-stage envelopes with optional keyboard rate scaling.
 */
public final class MultiStageEnvelope {

    private static final int STAGE_IDLE = -1;
    private static final int STAGE_HOLD = 20;
    private static final float EPSILON = 1.0e-4f;
    private static final double EXP_DIVISOR = 5.0;

    private MultiStageEnvelopeParams params;
    private int sampleRate = 48_000;
    private float rateScale = 1.0f;

    private int stage = STAGE_IDLE;
    private float level = 0.0f;
    private float targetLevel = 0.0f;
    private float linearStep = 0.0f;
    private float expCoeff = 0.0f;
    private boolean currentExp = false;
    private int samplesRemaining = 0;

    public void reset() {
        this.stage = STAGE_IDLE;
        this.level = 0.0f;
        this.targetLevel = 0.0f;
        this.samplesRemaining = 0;
        this.params = null;
    }

    /**
     * Triggers the envelope. {@code rateScale > 1.0} speeds up all stages (DX7 keyboard rate scaling).
     */
    public void trigger(MultiStageEnvelopeParams params, int sampleRate, float rateScale, boolean resetToInitial) {
        this.params = params;
        this.sampleRate = sampleRate;
        this.rateScale = Math.max(0.1f, rateScale);
        if (resetToInitial) {
            this.level = params.initialLevel();
        }
        enterStage(0);
    }

    public void release() {
        if (stage != STAGE_IDLE && stage != 3 && params != null) {
            enterStage(3);
        }
    }

    private void enterStage(int newStage) {
        this.stage = newStage;
        this.targetLevel = params.level(newStage);
        double effectiveTimeMs = params.timeMs(newStage) / rateScale;
        double stageSamples = (effectiveTimeMs * 0.001) * sampleRate;

        if (stageSamples < 1.0 || Math.abs(targetLevel - level) <= EPSILON) {
            this.level = this.targetLevel;
            advanceAfterStageCompletion();
            return;
        }

        this.currentExp = params.isExponential(newStage);
        if (this.currentExp) {
            this.expCoeff = (float) Math.exp(-EXP_DIVISOR / stageSamples);
            this.samplesRemaining = (int) Math.ceil(stageSamples * 1.6);
            this.linearStep = 0.0f;
        } else {
            int count = Math.max(1, (int) Math.round(stageSamples));
            this.linearStep = (targetLevel - level) / count;
            this.samplesRemaining = count;
            this.expCoeff = 0.0f;
        }
    }

    private void advanceAfterStageCompletion() {
        if (stage == 0) {
            enterStage(1);
        } else if (stage == 1) {
            enterStage(2);
        } else if (stage == 2) {
            if (level <= EPSILON && params.level(3) <= EPSILON) {
                // Zero-sustain percussive envelope: finish immediately without waiting for note-off.
                level = 0.0f;
                stage = STAGE_IDLE;
            } else {
                stage = STAGE_HOLD;
            }
        } else if (stage == 3) {
            if (targetLevel <= EPSILON) {
                level = 0.0f;
            }
            stage = STAGE_IDLE;
        }
    }

    public float nextSample() {
        if (stage == STAGE_IDLE) {
            return 0.0f;
        }
        if (stage == STAGE_HOLD) {
            return level;
        }

        if (currentExp) {
            level = targetLevel + (level - targetLevel) * expCoeff;
            samplesRemaining--;
            if (Math.abs(level - targetLevel) <= EPSILON || samplesRemaining <= 0) {
                level = targetLevel;
                advanceAfterStageCompletion();
            }
        } else {
            level += linearStep;
            samplesRemaining--;
            if (samplesRemaining <= 0
                    || (linearStep >= 0.0f && level >= targetLevel)
                    || (linearStep < 0.0f && level <= targetLevel)) {
                level = targetLevel;
                advanceAfterStageCompletion();
            }
        }
        return level;
    }

    /**
     * Advances envelope state by {@code frames} in O(1) closed form (used for fast deterministic seek replay).
     */
    public void advanceSilent(long frames) {
        long rem = frames;
        while (rem > 0L && stage != STAGE_IDLE && stage != STAGE_HOLD) {
            int step = (int) Math.min(rem, Math.max(1, samplesRemaining));
            if (currentExp) {
                level = (float) (targetLevel + (level - targetLevel) * Math.pow(expCoeff, step));
            } else {
                level += linearStep * step;
            }
            samplesRemaining -= step;
            rem -= step;
            if (samplesRemaining <= 0
                    || (currentExp && Math.abs(level - targetLevel) <= EPSILON)
                    || (!currentExp && ((linearStep >= 0.0f && level >= targetLevel)
                    || (linearStep < 0.0f && level <= targetLevel)))) {
                level = targetLevel;
                advanceAfterStageCompletion();
            }
        }
    }

    public boolean isActive() {
        return stage != STAGE_IDLE;
    }

    public boolean isReleasing() {
        return stage == 3;
    }

    public float currentLevel() {
        return level;
    }
}
