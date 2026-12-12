package willow.music.tracker.api;

/**
 * Stable handle for host-side interactive mixing of a specific bus (M5 §7.3).
 *
 * <p>Avoids hardcoded track indices; hosts look up buses by stable bus ID or name.
 */
public interface BusHandle {

    String id();

    String name();

    int index();

    /**
     * Smoothly ramps the host post-FX gain in [0.0, 2.0] over {@code rampMs} milliseconds.
     * Combines multiplicatively with song {@code BUS_GAIN} automation.
     */
    void setHostGain(float targetGain, float rampMs);

    /**
     * Updates the Mid/Side stereo width of this bus in [0.0, 2.0] lock-free without restarting audio.
     */
    void setStereoWidth(float width, boolean immediate);

    float currentGain();
}
