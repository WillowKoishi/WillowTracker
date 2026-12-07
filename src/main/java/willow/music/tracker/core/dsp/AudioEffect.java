package willow.music.tracker.core.dsp;

/**
 * Stereo block-processing DSP effect interface (zero-allocation during {@link #process}).
 */
public interface AudioEffect {

    void prepare(int sampleRate, int maxBlockSize);

    void process(float[] left, float[] right, int offset, int frames);

    void reset();
}
