package willow.music.tracker.core.instrument;

import java.util.Arrays;
import java.util.Objects;

/**
 * Immutable 3-Oscillator subtractive synthesizer patch definition with per-voice TPT SVF,
 * Amp ADSR, Filter ADSR, optional subtle drive saturation, and vibrato LFO.
 */
public final class SubtractivePatchDef {

    public static final int MAX_OSCILLATORS = 3;

    public record OscSlot(
            boolean enabled,
            Waveform waveform,
            float gain,
            float pulseDuty,
            int octaveShift,
            float detuneCents) {

        public static final OscSlot OFF = new OscSlot(false, Waveform.SINE, 0.0f, 0.5f, 0, 0.0f);

        public OscSlot {
            Objects.requireNonNull(waveform, "waveform");
            ParamValidation.requireFiniteInRange("gain", gain, 0.0f, 2.0f);
            ParamValidation.requireFiniteInRange("pulseDuty", pulseDuty, 0.05f, 0.95f);
            ParamValidation.requireRange("octaveShift", octaveShift, -4, 4);
            ParamValidation.requireFiniteInRange("detuneCents", detuneCents, -1200.0f, 1200.0f);
        }

        public static OscSlot of(Waveform waveform, float gain, float pulseDuty, int octaveShift, float detuneCents) {
            return new OscSlot(true, waveform, gain, pulseDuty, octaveShift, detuneCents);
        }
    }

    private final OscSlot[] oscillators;
    private final AdsrParams ampEnvelope;
    private final FilterDef filter;
    private final float drive;
    private final LfoParams vibrato;

    private SubtractivePatchDef(Builder b) {
        this.oscillators = new OscSlot[MAX_OSCILLATORS];
        boolean anyEnabled = false;
        for (int i = 0; i < MAX_OSCILLATORS; i++) {
            this.oscillators[i] = b.oscillators[i] != null ? b.oscillators[i] : OscSlot.OFF;
            if (this.oscillators[i].enabled() && this.oscillators[i].gain() > 0.0f) {
                anyEnabled = true;
            }
        }
        if (!anyEnabled) {
            throw new IllegalArgumentException("SubtractivePatchDef must have at least one enabled oscillator");
        }
        this.ampEnvelope = Objects.requireNonNull(b.ampEnvelope, "ampEnvelope");
        this.filter = Objects.requireNonNull(b.filter, "filter");
        this.drive = ParamValidation.requireFiniteInRange("drive", b.drive, 1.0f, 6.0f);
        this.vibrato = Objects.requireNonNull(b.vibrato, "vibrato");
    }

    public static Builder builder() {
        return new Builder();
    }

    public OscSlot oscillator(int index) {
        return oscillators[index];
    }

    public AdsrParams ampEnvelope() {
        return ampEnvelope;
    }

    public FilterDef filter() {
        return filter;
    }

    public float drive() {
        return drive;
    }

    public LfoParams vibrato() {
        return vibrato;
    }

    public static final class Builder {
        private final OscSlot[] oscillators = new OscSlot[MAX_OSCILLATORS];
        private AdsrParams ampEnvelope = AdsrParams.of(5.0f, 150.0f, 0.75f, 120.0f);
        private FilterDef filter = FilterDef.NONE;
        private float drive = 1.0f;
        private LfoParams vibrato = LfoParams.OFF;

        public Builder() {
            Arrays.fill(oscillators, OscSlot.OFF);
        }

        public Builder osc(int index, OscSlot slot) {
            ParamValidation.requireRange("oscIndex", index, 0, MAX_OSCILLATORS - 1);
            this.oscillators[index] = Objects.requireNonNull(slot, "slot");
            return this;
        }

        public Builder ampEnvelope(AdsrParams ampEnvelope) {
            this.ampEnvelope = ampEnvelope;
            return this;
        }

        public Builder filter(FilterDef filter) {
            this.filter = filter;
            return this;
        }

        public Builder drive(float drive) {
            this.drive = drive;
            return this;
        }

        public Builder vibrato(LfoParams vibrato) {
            this.vibrato = vibrato;
            return this;
        }

        public SubtractivePatchDef build() {
            return new SubtractivePatchDef(this);
        }
    }
}
