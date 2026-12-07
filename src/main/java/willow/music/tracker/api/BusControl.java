package willow.music.tracker.api;

/**
 * Interactive bus mixing control interface (safe to call from host/game thread).
 */
public interface BusControl {

    /**
     * Smoothly ramps the post-FX gain of the named bus to {@code targetGain} over {@code rampMs} milliseconds.
     *
     * @param busName    registered bus name (e.g. "melody", "harmony", "bass", "modulation", "rhythm")
     * @param targetGain linear gain in [0.0, 2.0]
     * @param rampMs     ramp duration in milliseconds (>= 0.0)
     */
    void setBusGain(String busName, float targetGain, float rampMs);

    /**
     * Smoothly ramps the post-FX gain of the bus at {@code busIndex}.
     */
    void setBusGain(int busIndex, float targetGain, float rampMs);

    /**
     * Returns the bus index for {@code busName}, or {@code -1} if not present.
     */
    int getBusIndex(String busName);

    /**
     * Returns the current instantaneous post-FX gain of the bus.
     */
    float getBusGain(int busIndex);
}
