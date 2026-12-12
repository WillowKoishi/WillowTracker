package willow.music.tracker.model;

/**
 * Neutral format and sound-default constants shared across Model, Core, and Codec.
 * Prevents the pure data model layer from depending on Core's runtime {@code EngineConfig}.
 */
public final class ModelDefaults {

    public static final int DEFAULT_PPQ = 960;
    public static final int DEFAULT_SAMPLE_RATE = 48_000;
    public static final long DEFAULT_MASTER_SEED = 0x57494C4C4F575452L;
    /** ~ -6.02 dB master mix headroom before limiter. */
    public static final float DEFAULT_MASTER_HEADROOM_GAIN = 0.5f;
    /** ~ -1.0 dBFS limiter ceiling (10^(-1/20)). */
    public static final float DEFAULT_MASTER_LIMITER_CEILING = 0.8912509f;
    public static final float DEFAULT_LIMITER_ATTACK_MS = 0.3f;
    public static final float DEFAULT_LIMITER_RELEASE_MS = 80.0f;

    private ModelDefaults() {
    }
}
