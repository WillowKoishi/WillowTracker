package willow.music.tracker.core.instrument;

/**
 * Validated LFO modulation parameters (supports delayed fade-in vibrato such as FM Flute 5 Hz ±6 cents @ 180 ms delay).
 */
public record LfoParams(
        float rateHz,
        float depthCents,
        float delayMs,
        float fadeInMs) {

    public static final LfoParams OFF = new LfoParams(0.0f, 0.0f, 0.0f, 0.0f);

    public LfoParams {
        ParamValidation.requireFiniteInRange("rateHz", rateHz, 0.0f, 50.0f);
        ParamValidation.requireFiniteInRange("depthCents", depthCents, 0.0f, 1200.0f);
        ParamValidation.requireFiniteInRange("delayMs", delayMs, 0.0f, 10_000.0f);
        ParamValidation.requireFiniteInRange("fadeInMs", fadeInMs, 0.0f, 10_000.0f);
    }

    public static LfoParams vibrato(float rateHz, float depthCents, float delayMs, float fadeInMs) {
        return new LfoParams(rateHz, depthCents, delayMs, fadeInMs);
    }

    public boolean isEnabled() {
        return rateHz > 0.0f && depthCents > 0.0f;
    }
}
