package willow.music.tracker.core.instrument;

import java.util.Objects;

/**
 * Immutable sampler instrument patch referencing memory-resident {@link SampleData}
 * and/or a declarative {@code proceduralAssetId} resolved at compile/load time (M4 §6.2).
 */
public final class SamplerPatchDef {

    private final SampleData sample;
    private final String proceduralAssetId;
    private final AdsrParams ampEnvelope;
    private final FilterDef filter;
    private final boolean ignorePitch;

    public SamplerPatchDef(SampleData sample, AdsrParams ampEnvelope, FilterDef filter, boolean ignorePitch) {
        this(sample, "", ampEnvelope, filter, ignorePitch);
    }

    public SamplerPatchDef(
            SampleData sample,
            String proceduralAssetId,
            AdsrParams ampEnvelope,
            FilterDef filter,
            boolean ignorePitch) {
        String normId = proceduralAssetId == null ? "" : proceduralAssetId.trim();
        if (sample == null && normId.isEmpty()) {
            throw new IllegalArgumentException("SamplerPatchDef requires either SampleData or proceduralAssetId");
        }
        this.sample = sample;
        this.proceduralAssetId = normId;
        this.ampEnvelope = Objects.requireNonNull(ampEnvelope, "ampEnvelope");
        this.filter = filter != null ? filter : FilterDef.NONE;
        this.ignorePitch = ignorePitch;
    }

    public static SamplerPatchDef pitched(SampleData sample, AdsrParams ampEnvelope, FilterDef filter) {
        return new SamplerPatchDef(sample, "", ampEnvelope, filter, false);
    }

    public static SamplerPatchDef oneShot(SampleData sample, AdsrParams ampEnvelope) {
        return new SamplerPatchDef(sample, "", ampEnvelope, FilterDef.NONE, true);
    }

    public static SamplerPatchDef proceduralOneShot(String proceduralAssetId, AdsrParams ampEnvelope) {
        return new SamplerPatchDef(null, ParamValidation.requireNonBlank("proceduralAssetId", proceduralAssetId),
                ampEnvelope, FilterDef.NONE, true);
    }

    public static SamplerPatchDef proceduralPitched(String proceduralAssetId, AdsrParams ampEnvelope, FilterDef filter) {
        return new SamplerPatchDef(null, ParamValidation.requireNonBlank("proceduralAssetId", proceduralAssetId),
                ampEnvelope, filter, false);
    }

    public SamplerPatchDef withResolvedSample(SampleData resolved) {
        return new SamplerPatchDef(Objects.requireNonNull(resolved, "resolved"), proceduralAssetId, ampEnvelope, filter, ignorePitch);
    }

    public SampleData sample() {
        return sample;
    }

    public String proceduralAssetId() {
        return proceduralAssetId;
    }

    public boolean isProcedural() {
        return !proceduralAssetId.isEmpty();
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
