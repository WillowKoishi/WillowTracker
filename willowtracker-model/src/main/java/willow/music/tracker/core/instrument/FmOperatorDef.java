package willow.music.tracker.core.instrument;

import java.util.Objects;

/**
 * Immutable configuration for a single FM/PM Operator (up to 6 per patch).
 */
public final class FmOperatorDef {

    public static final FmOperatorDef DISABLED = builder().enabled(false).outputLevel(0.0f).build();

    private final boolean enabled;
    private final boolean fixedFrequency;
    private final double frequencyRatio;
    private final double fixedFrequencyHz;
    private final float detuneCents;
    private final float outputLevel;
    private final MultiStageEnvelopeParams envelope;
    private final float velocitySensitivity;
    private final float keyRateScaling;
    private final int keyLevelBreakMidi;
    private final float keyLevelLeftDbPerOct;
    private final float keyLevelRightDbPerOct;
    private final float feedbackIndexRad;

    private FmOperatorDef(Builder b) {
        this.enabled = b.enabled;
        this.fixedFrequency = b.fixedFrequency;
        this.frequencyRatio = ParamValidation.requireFiniteInRange("frequencyRatio", b.frequencyRatio, 0.01, 64.0);
        this.fixedFrequencyHz = ParamValidation.requireFiniteInRange("fixedFrequencyHz", b.fixedFrequencyHz, 0.5, 20_000.0);
        this.detuneCents = ParamValidation.requireFiniteInRange("detuneCents", b.detuneCents, -100.0f, 100.0f);
        this.outputLevel = ParamValidation.requireFiniteInRange("outputLevel", b.outputLevel, 0.0f, 8.0f);
        this.envelope = Objects.requireNonNull(b.envelope, "envelope");
        this.velocitySensitivity = ParamValidation.requireFiniteInRange("velocitySensitivity", b.velocitySensitivity, 0.0f, 1.0f);
        this.keyRateScaling = ParamValidation.requireFiniteInRange("keyRateScaling", b.keyRateScaling, 0.0f, 1.0f);
        this.keyLevelBreakMidi = ParamValidation.requireRange("keyLevelBreakMidi", b.keyLevelBreakMidi, 0, 127);
        this.keyLevelLeftDbPerOct = ParamValidation.requireFiniteInRange("keyLevelLeftDbPerOct", b.keyLevelLeftDbPerOct, -24.0f, 24.0f);
        this.keyLevelRightDbPerOct = ParamValidation.requireFiniteInRange("keyLevelRightDbPerOct", b.keyLevelRightDbPerOct, -24.0f, 24.0f);
        // Strictly bounded delayed feedback index in radians to guarantee numeric stability.
        this.feedbackIndexRad = ParamValidation.requireFiniteInRange("feedbackIndexRad", b.feedbackIndexRad, 0.0f, 2.5f);
    }

    public static Builder builder() {
        return new Builder();
    }

    public boolean enabled() {
        return enabled;
    }

    public boolean fixedFrequency() {
        return fixedFrequency;
    }

    public double frequencyRatio() {
        return frequencyRatio;
    }

    public double fixedFrequencyHz() {
        return fixedFrequencyHz;
    }

    public float detuneCents() {
        return detuneCents;
    }

    public float outputLevel() {
        return outputLevel;
    }

    public MultiStageEnvelopeParams envelope() {
        return envelope;
    }

    public float velocitySensitivity() {
        return velocitySensitivity;
    }

    public float keyRateScaling() {
        return keyRateScaling;
    }

    public int keyLevelBreakMidi() {
        return keyLevelBreakMidi;
    }

    public float keyLevelLeftDbPerOct() {
        return keyLevelLeftDbPerOct;
    }

    public float keyLevelRightDbPerOct() {
        return keyLevelRightDbPerOct;
    }

    public float feedbackIndexRad() {
        return feedbackIndexRad;
    }

    public static final class Builder {
        private boolean enabled = true;
        private boolean fixedFrequency = false;
        private double frequencyRatio = 1.0;
        private double fixedFrequencyHz = 440.0;
        private float detuneCents = 0.0f;
        private float outputLevel = 1.0f;
        private MultiStageEnvelopeParams envelope = MultiStageEnvelopeParams.fromAdsr(10.0f, 150.0f, 0.8f, 150.0f);
        private float velocitySensitivity = 0.5f;
        private float keyRateScaling = 0.0f;
        private int keyLevelBreakMidi = 60;
        private float keyLevelLeftDbPerOct = 0.0f;
        private float keyLevelRightDbPerOct = 0.0f;
        private float feedbackIndexRad = 0.0f;

        public Builder enabled(boolean enabled) {
            this.enabled = enabled;
            return this;
        }

        public Builder ratio(double ratio) {
            this.fixedFrequency = false;
            this.frequencyRatio = ratio;
            return this;
        }

        public Builder fixedHz(double hz) {
            this.fixedFrequency = true;
            this.fixedFrequencyHz = hz;
            return this;
        }

        public Builder detuneCents(float detuneCents) {
            this.detuneCents = detuneCents;
            return this;
        }

        public Builder outputLevel(float outputLevel) {
            this.outputLevel = outputLevel;
            return this;
        }

        public Builder envelope(MultiStageEnvelopeParams envelope) {
            this.envelope = envelope;
            return this;
        }

        public Builder adsr(float attackMs, float decayMs, float sustain, float releaseMs) {
            this.envelope = MultiStageEnvelopeParams.fromAdsr(attackMs, decayMs, sustain, releaseMs);
            return this;
        }

        public Builder velocitySensitivity(float velocitySensitivity) {
            this.velocitySensitivity = velocitySensitivity;
            return this;
        }

        public Builder keyRateScaling(float keyRateScaling) {
            this.keyRateScaling = keyRateScaling;
            return this;
        }

        public Builder keyLevelScaling(int breakMidi, float leftDbPerOct, float rightDbPerOct) {
            this.keyLevelBreakMidi = breakMidi;
            this.keyLevelLeftDbPerOct = leftDbPerOct;
            this.keyLevelRightDbPerOct = rightDbPerOct;
            return this;
        }

        public Builder feedbackIndexRad(float feedbackIndexRad) {
            this.feedbackIndexRad = feedbackIndexRad;
            return this;
        }

        public FmOperatorDef build() {
            return new FmOperatorDef(this);
        }
    }
}
