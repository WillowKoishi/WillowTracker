package willow.music.tracker.core.synth;

import willow.music.tracker.core.instrument.AdsrParams;

/**
 * Stateful, zero-allocation per-voice ADSR envelope generator with linear attack
 * and smooth exponential decay/release curves.
 */
public final class AdsrEnvelope {

    public enum Stage {
        IDLE,
        ATTACK,
        DECAY,
        SUSTAIN,
        RELEASE
    }

    private static final float SILENCE_THRESHOLD = 1.0e-4f;
    private static final double EXP_TIME_CONSTANT_DIVISOR = 5.0; // e^-5 ~= 0.0067 at nominal duration

    private Stage stage = Stage.IDLE;
    private float level = 0.0f;
    private float attackStep = 1.0f;
    private float decayCoeff = 0.0f;
    private float sustainLevel = 0.0f;
    private float releaseCoeff = 0.0f;

    public void reset() {
        this.stage = Stage.IDLE;
        this.level = 0.0f;
    }

    public void trigger(AdsrParams params, int sampleRate, boolean resetLevelToZero) {
        if (resetLevelToZero) {
            this.level = 0.0f;
        }
        this.sustainLevel = params.sustainLevel();

        double attackSamples = (params.attackMs() * 0.001) * sampleRate;
        if (attackSamples < 1.0) {
            this.level = 1.0f;
            this.attackStep = 1.0f;
            enterDecay(params, sampleRate);
        } else {
            this.attackStep = (float) ((1.0 - this.level) / attackSamples);
            if (this.attackStep <= 0.0f) {
                this.level = 1.0f;
                enterDecay(params, sampleRate);
            } else {
                this.stage = Stage.ATTACK;
                computeDecayAndRelease(params, sampleRate);
            }
        }
    }

    private void enterDecay(AdsrParams params, int sampleRate) {
        computeDecayAndRelease(params, sampleRate);
        double decaySamples = (params.decayMs() * 0.001) * sampleRate;
        if (decaySamples < 1.0) {
            this.level = this.sustainLevel;
            this.stage = this.sustainLevel <= SILENCE_THRESHOLD ? Stage.IDLE : Stage.SUSTAIN;
            if (this.stage == Stage.IDLE) {
                this.level = 0.0f;
            }
        } else {
            this.stage = Stage.DECAY;
        }
    }

    private void computeDecayAndRelease(AdsrParams params, int sampleRate) {
        double decaySamples = (params.decayMs() * 0.001) * sampleRate;
        this.decayCoeff = decaySamples < 1.0
                ? 0.0f
                : (float) Math.exp(-EXP_TIME_CONSTANT_DIVISOR / decaySamples);

        double releaseSamples = (params.releaseMs() * 0.001) * sampleRate;
        this.releaseCoeff = releaseSamples < 1.0
                ? 0.0f
                : (float) Math.exp(-EXP_TIME_CONSTANT_DIVISOR / releaseSamples);
    }

    public void release() {
        if (this.stage != Stage.IDLE) {
            if (this.releaseCoeff <= 0.0f) {
                this.level = 0.0f;
                this.stage = Stage.IDLE;
            } else {
                this.stage = Stage.RELEASE;
            }
        }
    }

    public float nextSample() {
        switch (stage) {
            case IDLE -> {
                return 0.0f;
            }
            case ATTACK -> {
                level += attackStep;
                if (level >= 1.0f) {
                    level = 1.0f;
                    stage = (decayCoeff <= 0.0f)
                            ? (sustainLevel <= SILENCE_THRESHOLD ? Stage.IDLE : Stage.SUSTAIN)
                            : Stage.DECAY;
                    if (stage == Stage.SUSTAIN) {
                        level = sustainLevel;
                    } else if (stage == Stage.IDLE) {
                        level = 0.0f;
                    }
                }
                return level;
            }
            case DECAY -> {
                level = sustainLevel + (level - sustainLevel) * decayCoeff;
                if (Math.abs(level - sustainLevel) <= SILENCE_THRESHOLD) {
                    level = sustainLevel;
                    if (sustainLevel <= SILENCE_THRESHOLD) {
                        level = 0.0f;
                        stage = Stage.IDLE;
                    } else {
                        stage = Stage.SUSTAIN;
                    }
                }
                return level;
            }
            case SUSTAIN -> {
                return level;
            }
            case RELEASE -> {
                level *= releaseCoeff;
                if (level <= SILENCE_THRESHOLD) {
                    level = 0.0f;
                    stage = Stage.IDLE;
                }
                return level;
            }
        }
        return 0.0f;
    }

    /**
     * Advances envelope state by {@code samples} without generating audio (used for deterministic seek replay).
     */
    public void advanceSilent(long samples) {
        for (long i = 0; i < samples && stage != Stage.IDLE; i++) {
            nextSample();
            if (stage == Stage.SUSTAIN) {
                break;
            }
        }
    }

    public Stage stage() {
        return stage;
    }

    public float currentLevel() {
        return level;
    }

    public boolean isActive() {
        return stage != Stage.IDLE;
    }

    public boolean isReleasing() {
        return stage == Stage.RELEASE;
    }
}
