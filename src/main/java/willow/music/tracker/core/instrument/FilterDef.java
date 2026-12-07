package willow.music.tracker.core.instrument;

import willow.music.tracker.core.dsp.TptSvfFilter;

import java.util.Objects;

/**
 * Validated per-voice filter configuration with optional filter envelope modulation and key tracking.
 */
public record FilterDef(
        TptSvfFilter.Mode mode,
        float cutoffHz,
        float resonanceQ,
        AdsrParams envelope,
        float envAmountOctaves,
        float keyTracking) {

    public static final FilterDef NONE = new FilterDef(
            TptSvfFilter.Mode.NONE, 18_000.0f, 0.7071f, AdsrParams.of(0.0f, 0.0f, 1.0f, 0.0f), 0.0f, 0.0f);

    public FilterDef {
        Objects.requireNonNull(mode, "mode");
        ParamValidation.requireFiniteInRange("cutoffHz", cutoffHz, 20.0f, 20_000.0f);
        ParamValidation.requireFiniteInRange("resonanceQ", resonanceQ, 0.5f, 10.0f);
        Objects.requireNonNull(envelope, "envelope");
        ParamValidation.requireFiniteInRange("envAmountOctaves", envAmountOctaves, -6.0f, 6.0f);
        ParamValidation.requireFiniteInRange("keyTracking", keyTracking, 0.0f, 1.0f);
    }

    public static FilterDef of(TptSvfFilter.Mode mode, float cutoffHz, float resonanceQ) {
        return new FilterDef(mode, cutoffHz, resonanceQ, AdsrParams.of(0.0f, 0.0f, 0.0f, 0.0f), 0.0f, 0.0f);
    }

    public static FilterDef of(
            TptSvfFilter.Mode mode,
            float cutoffHz,
            float resonanceQ,
            AdsrParams env,
            float envAmountOctaves,
            float keyTracking) {
        return new FilterDef(mode, cutoffHz, resonanceQ, env, envAmountOctaves, keyTracking);
    }
}
