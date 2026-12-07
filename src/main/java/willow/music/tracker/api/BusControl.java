package willow.music.tracker.api;

/**
 * Interactive bus mixing control interface (lock-free SPSC producer side).
 *
 * <p><b>Threading contract:</b> Control methods ({@link #setBusGain}) are backed by a lock-free
 * Single-Producer Single-Consumer (SPSC) ring buffer. They must be invoked from a single host
 * control thread (or externally serialized by the host if multiple threads issue commands).
 * Host bus gains combine multiplicatively with any cross-pattern {@code BUS_GAIN} automation,
 * guaranteeing strict {@code 0.0f} silence whenever the host mutes a bus.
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
