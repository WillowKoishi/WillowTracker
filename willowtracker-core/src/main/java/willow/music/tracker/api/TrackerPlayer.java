package willow.music.tracker.api;

/**
 * Real-time / offline audio renderer for a loaded WillowTracker module.
 *
 * <p><b>Strict SPSC Threading Contract:</b>
 * <ul>
 *   <li>Single Host Producer Thread: calls transport ({@link #play}, {@link #pause}, {@link #stop},
 *       {@link #seekToTick}), {@link BusControl}, and {@link ParameterControl} methods lock-free without blocking audio.</li>
 *   <li>Single Audio Consumer Thread: calls {@link #render(float[], float[], int, int)} with
 *       steady-state zero heap allocation.</li>
 * </ul>
 */
public interface TrackerPlayer extends BusControl, ParameterControl {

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

    /**
     * Returns a stable {@link BusHandle} by bus ID or bus name (M5 §7.3).
     *
     * @throws IllegalArgumentException if no bus with that ID/name exists
     */
    default BusHandle bus(String busIdOrName) {
        int idx = getBusIndex(busIdOrName);
        if (idx < 0) {
            throw new IllegalArgumentException("Unknown bus: " + busIdOrName);
        }
        return new BusHandle() {
            @Override public String id() { return busIdOrName; }
            @Override public String name() { return busIdOrName; }
            @Override public int index() { return idx; }
            @Override public void setHostGain(float targetGain, float rampMs) { setBusGain(idx, targetGain, rampMs); }
            @Override public void setStereoWidth(float width, boolean immediate) { setBusWidth(idx, width, immediate); }
            @Override public float currentGain() { return getBusGain(idx); }
        };
    }

    /** Optional diagnostics, scopes, and stem capture view (returns null if unsupported by custom mocks). */
    default PlayerDiagnostics diagnostics() {
        return null;
    }
}
