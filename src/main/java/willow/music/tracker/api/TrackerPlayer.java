package willow.music.tracker.api;

/**
 * Real-time / offline audio renderer for a loaded WillowTracker module.
 *
 * <p>Host thread may call transport and {@link BusControl} methods lock-free.
 * Audio thread calls {@link #render(float[], float[], int, int)} with steady-state zero heap allocation.
 */
public interface TrackerPlayer extends BusControl {

    /**
     * Renders {@code frames} stereo samples into {@code left[offset..offset+frames)} and
     * {@code right[offset..offset+frames)}. Overwrites the destination slice.
     */
    void render(float[] left, float[] right, int offset, int frames);

    void play();

    void pause();

    void stop();

    void seekToTick(long tick);

    boolean isPlaying();

    boolean isFinished();

    long getCurrentSampleFrame();

    long getCurrentTick();

    int getActiveVoiceCount();

    int getSampleRate();
}
