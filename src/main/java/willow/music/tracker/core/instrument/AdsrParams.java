package willow.music.tracker.core.instrument;

/**
 * Validated ADSR envelope parameters (times in milliseconds, sustain as linear ratio [0..1]).
 */
public record AdsrParams(
        float attackMs,
        float decayMs,
        float sustainLevel,
        float releaseMs) {

    public static final float MAX_TIME_MS = 30_000.0f;

    public AdsrParams {
        ParamValidation.requireFiniteInRange("attackMs", attackMs, 0.0f, MAX_TIME_MS);
        ParamValidation.requireFiniteInRange("decayMs", decayMs, 0.0f, MAX_TIME_MS);
        ParamValidation.requireFiniteInRange("sustainLevel", sustainLevel, 0.0f, 1.0f);
        ParamValidation.requireFiniteInRange("releaseMs", releaseMs, 0.0f, MAX_TIME_MS);
    }

    public static AdsrParams of(float attackMs, float decayMs, float sustainLevel, float releaseMs) {
        return new AdsrParams(attackMs, decayMs, sustainLevel, releaseMs);
    }

    public static AdsrParams percussive(float attackMs, float decayMs) {
        return new AdsrParams(attackMs, decayMs, 0.0f, Math.max(5.0f, decayMs * 0.25f));
    }
}
