package willow.music.tracker.core.dsp;

/**
 * Stereo real-time audio effect interface.
 *
 * <p>All allocations must happen inside {@link #prepare(int, int)}.
 * {@link #process(float[], float[], int, int)} must be strictly zero-allocation and finite-safe.
 */
public interface AudioEffect {

    void prepare(int sampleRate, int maxBlockSize);

    void process(float[] left, float[] right, int offset, int frames);

    void reset();

    /**
     * Optional real-time wet mix update in [0, 1] for effects supporting wet/dry modulation (M3/M5).
     * Must be strictly zero-allocation on the audio thread.
     */
    default void setWet(float wet) {
        // Default no-op for effects without a wet/dry mix parameter (e.g. EQ, Balance).
    }
}
