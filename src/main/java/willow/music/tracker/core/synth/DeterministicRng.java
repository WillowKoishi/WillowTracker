package willow.music.tracker.core.synth;

/**
 * Fast, deterministic, zero-allocation PRNG (SplitMix64-seeded xorshift64*) for reproducible noise synthesis.
 */
public final class DeterministicRng {

    private long state;

    public DeterministicRng(long seed) {
        reseed(seed);
    }

    public void reseed(long seed) {
        long z = seed + 0x9E3779B97F4A7C15L;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        z = z ^ (z >>> 31);
        this.state = (z == 0L) ? 0x6C8E9CF570932BD5L : z;
    }

    public long nextLong() {
        long x = state;
        x ^= (x >>> 12);
        x ^= (x << 25);
        x ^= (x >>> 27);
        state = x;
        return x * 0x2545F4914F6CDD1DL;
    }

    /**
     * Returns a deterministic pseudo-random float uniformly distributed in [-1.0f, 1.0f].
     */
    public float nextBipolarFloat() {
        // Use top 24 bits signed -> [-1.0, 1.0)
        int signed24 = (int) (nextLong() >> 40);
        return signed24 * (1.0f / 8_388_608.0f);
    }
}
