package willow.music.tracker.api;

/**
 * Real-time / offline audio renderer for a loaded WillowTracker module.
 *
 * <p><b>Strict SPSC Threading Contract:</b>
 * <ul>
 *   <li>Single Host Producer Thread: calls transport ({@link #play}, {@link #pause}, {@link #stop},
 *       {@link #seekToTick}) and {@link BusControl} methods lock-free without blocking audio.</li>
 *   <li>Single Audio Consumer Thread: calls {@link #render(float[], float[], int, int)} with
 *       steady-state zero heap allocation.</li>
 * </ul>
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
