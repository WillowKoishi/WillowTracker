package willow.music.tracker.core.instrument;

import java.util.Objects;

/**
 * Versioned, immutable, parameter-validated instrument definition.
 *
 * <p>M1 foundation supports anti-aliased basic waveforms, ADSR, mono/poly/legato,
 * portamento, choke groups, and optional exponential pitch sweep (for basic percussion).
 * M2/M3 extend this model with 6-OP PM/FM, 3-OSC subtractive + TPT SVF, and sampler definitions.
 */
public final class InstrumentDef {

    public static final int FORMAT_VERSION = 1;

    private final int formatVersion;
    private final String id;
    private final String name;
    private final SynthType synthType;
    private final Waveform waveform;
    private final FmPatchDef fmPatch;
    private final SubtractivePatchDef subtractivePatch;
    private final SamplerPatchDef samplerPatch;
    private final Fc14Patch fc14Patch;
    private final float pulseDuty;
    private final float gain;
    private final float detuneCents;
    private final int octaveShift;
    private final AdsrParams ampEnvelope;
    private final VoiceMode voiceMode;
    private final float portamentoMs;
    private final int chokeGroup;
    private final boolean pitchSweepEnabled;
    private final float pitchSweepStartHz;
    private final float pitchSweepEndHz;
    private final float pitchSweepDecayMs;

    private InstrumentDef(Builder builder) {
        this.formatVersion = FORMAT_VERSION;
        this.id = ParamValidation.requireNonBlank("id", builder.id);
        this.name = ParamValidation.requireNonBlank("name", builder.name);
        this.synthType = Objects.requireNonNull(builder.synthType, "synthType");
        this.waveform = Objects.requireNonNull(builder.waveform, "waveform");
        this.fmPatch = builder.fmPatch;
        this.subtractivePatch = builder.subtractivePatch;
        this.samplerPatch = builder.samplerPatch;
        this.fc14Patch = builder.fc14Patch;
        if (this.synthType == SynthType.FM && this.fmPatch == null) {
            throw new IllegalArgumentException("FM instrument requires non-null fmPatch");
        }
        if (this.synthType == SynthType.SUBTRACTIVE && this.subtractivePatch == null) {
            throw new IllegalArgumentException("SUBTRACTIVE instrument requires non-null subtractivePatch");
        }
        if (this.synthType == SynthType.SAMPLER && this.samplerPatch == null) {
            throw new IllegalArgumentException("SAMPLER instrument requires non-null samplerPatch");
        }
        this.pulseDuty = ParamValidation.requireFiniteInRange("pulseDuty", builder.pulseDuty, 0.05f, 0.95f);
        this.gain = ParamValidation.requireFiniteInRange("gain", builder.gain, 0.0f, 2.0f);
        this.detuneCents = ParamValidation.requireFiniteInRange("detuneCents", builder.detuneCents, -1200.0f, 1200.0f);
        this.octaveShift = ParamValidation.requireRange("octaveShift", builder.octaveShift, -4, 4);
        this.ampEnvelope = Objects.requireNonNull(builder.ampEnvelope, "ampEnvelope");
        this.voiceMode = Objects.requireNonNull(builder.voiceMode, "voiceMode");
        this.portamentoMs = ParamValidation.requireFiniteInRange("portamentoMs", builder.portamentoMs, 0.0f, 5_000.0f);
        this.chokeGroup = ParamValidation.requireRange("chokeGroup", builder.chokeGroup, 0, 64);
        this.pitchSweepEnabled = builder.pitchSweepEnabled;
        this.pitchSweepStartHz = ParamValidation.requireFiniteInRange(
                "pitchSweepStartHz", builder.pitchSweepStartHz, 10.0f, 20_000.0f);
        this.pitchSweepEndHz = ParamValidation.requireFiniteInRange(
                "pitchSweepEndHz", builder.pitchSweepEndHz, 10.0f, 20_000.0f);
        this.pitchSweepDecayMs = ParamValidation.requireFiniteInRange(
                "pitchSweepDecayMs", builder.pitchSweepDecayMs, 1.0f, 5_000.0f);
    }

    public static Builder builder(String id) {
        return new Builder(id);
    }

    public int formatVersion() {
        return formatVersion;
    }

    public String id() {
        return id;
    }

    public String name() {
        return name;
    }

    public SynthType synthType() {
        return synthType;
    }

    public Waveform waveform() {
        return waveform;
    }

    public FmPatchDef fmPatch() {
        return fmPatch;
    }

    public SubtractivePatchDef subtractivePatch() {
        return subtractivePatch;
    }

    public SamplerPatchDef samplerPatch() {
        return samplerPatch;
    }

    public Fc14Patch fc14Patch() { return fc14Patch; }

    public float pulseDuty() {
        return pulseDuty;
    }

    public float gain() {
        return gain;
    }

    public float detuneCents() {
        return detuneCents;
    }

    public int octaveShift() {
        return octaveShift;
    }

    public AdsrParams ampEnvelope() {
        return ampEnvelope;
    }

    public VoiceMode voiceMode() {
        return voiceMode;
    }

    public float portamentoMs() {
        return portamentoMs;
    }

    public int chokeGroup() {
        return chokeGroup;
    }

    public boolean pitchSweepEnabled() {
        return pitchSweepEnabled;
    }

    public float pitchSweepStartHz() {
        return pitchSweepStartHz;
    }

    public float pitchSweepEndHz() {
        return pitchSweepEndHz;
    }

    public float pitchSweepDecayMs() {
        return pitchSweepDecayMs;
    }

    public static final class Builder {
        private final String id;
        private String name;
        private SynthType synthType = SynthType.BASIC;
        private Waveform waveform = Waveform.SINE;
        private FmPatchDef fmPatch = null;
        private SubtractivePatchDef subtractivePatch = null;
        private SamplerPatchDef samplerPatch = null;
        private Fc14Patch fc14Patch;
        private float pulseDuty = 0.5f;
        private float gain = 0.8f;
        private float detuneCents = 0.0f;
        private int octaveShift = 0;
        private AdsrParams ampEnvelope = AdsrParams.of(5.0f, 120.0f, 0.7f, 120.0f);
        private VoiceMode voiceMode = VoiceMode.POLY;
        private float portamentoMs = 0.0f;
        private int chokeGroup = 0;
        private boolean pitchSweepEnabled = false;
        private float pitchSweepStartHz = 140.0f;
        private float pitchSweepEndHz = 48.0f;
        private float pitchSweepDecayMs = 35.0f;

        private Builder(String id) {
            this.id = id;
            this.name = id;
        }

        public Builder name(String name) {
            this.name = name;
            return this;
        }

        public Builder waveform(Waveform waveform) {
            this.synthType = SynthType.BASIC;
            this.waveform = waveform;
            return this;
        }

        public Builder fmPatch(FmPatchDef fmPatch) {
            this.synthType = SynthType.FM;
            this.fmPatch = Objects.requireNonNull(fmPatch, "fmPatch");
            return this;
        }

        public Builder subtractivePatch(SubtractivePatchDef subtractivePatch) {
            this.synthType = SynthType.SUBTRACTIVE;
            this.subtractivePatch = Objects.requireNonNull(subtractivePatch, "subtractivePatch");
            return this;
        }

        public Builder samplerPatch(SamplerPatchDef samplerPatch) {
            this.synthType = SynthType.SAMPLER;
            this.samplerPatch = Objects.requireNonNull(samplerPatch, "samplerPatch");
            return this;
        }

        public Builder fc14Patch(Fc14Patch patch) {
            this.synthType = SynthType.FC14;
            this.fc14Patch = Objects.requireNonNull(patch, "fc14Patch");
            return this;
        }

        public Builder pulseDuty(float pulseDuty) {
            this.pulseDuty = pulseDuty;
            return this;
        }

        public Builder gain(float gain) {
            this.gain = gain;
            return this;
        }

        public Builder detuneCents(float detuneCents) {
            this.detuneCents = detuneCents;
            return this;
        }

        public Builder octaveShift(int octaveShift) {
            this.octaveShift = octaveShift;
            return this;
        }

        public Builder ampEnvelope(AdsrParams ampEnvelope) {
            this.ampEnvelope = ampEnvelope;
            return this;
        }

        public Builder voiceMode(VoiceMode voiceMode) {
            this.voiceMode = voiceMode;
            return this;
        }

        public Builder portamentoMs(float portamentoMs) {
            this.portamentoMs = portamentoMs;
            return this;
        }

        public Builder chokeGroup(int chokeGroup) {
            this.chokeGroup = chokeGroup;
            return this;
        }

        public Builder pitchSweep(float startHz, float endHz, float decayMs) {
            this.pitchSweepEnabled = true;
            this.pitchSweepStartHz = startHz;
            this.pitchSweepEndHz = endHz;
            this.pitchSweepDecayMs = decayMs;
            return this;
        }

        public InstrumentDef build() {
            return new InstrumentDef(this);
        }
    }
}
