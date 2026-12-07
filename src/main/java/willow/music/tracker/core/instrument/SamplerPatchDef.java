package willow.music.tracker.core.instrument;

import java.util.Objects;

/**
 * Immutable sampler instrument patch referencing memory-resident {@link SampleData},
 * amp envelope, optional per-voice filter, and pitch fine tuning.
 */
public final class SamplerPatchDef {

    private final SampleData sample;
    private final AdsrParams ampEnvelope;
    private final FilterDef filter;
    private final boolean ignorePitch;

    public SamplerPatchDef(SampleData sample, AdsrParams ampEnvelope, FilterDef filter, boolean ignorePitch) {
        this.sample = Objects.requireNonNull(sample, "sample");
        this.ampEnvelope = Objects.requireNonNull(ampEnvelope, "ampEnvelope");
        this.filter = filter != null ? filter : FilterDef.NONE;
        this.ignorePitch = ignorePitch;
    }

    public static SamplerPatchDef pitched(SampleData sample, AdsrParams ampEnvelope, FilterDef filter) {
        return new SamplerPatchDef(sample, ampEnvelope, filter, false);
    }

    public static SamplerPatchDef oneShot(SampleData sample, AdsrParams ampEnvelope) {
        return new SamplerPatchDef(sample, ampEnvelope, FilterDef.NONE, true);
    }

    public SampleData sample() {
        return sample;
    }

    public AdsrParams ampEnvelope() {
        return ampEnvelope;
    }

    public FilterDef filter() {
        return filter;
    }

    public boolean ignorePitch() {
        return ignorePitch;
    }
}
