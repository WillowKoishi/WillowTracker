package willow.music.tracker.api;

import willow.music.tracker.model.ParameterTarget;

/**
 * Lock-free SPSC real-time parameter editing interface (M3/M5 §7.1).
 *
 * <p>All updates enqueue bounded primitive commands consumed on the audio thread with smooth transitions,
 * never reopening or restarting the host audio output device.
 */
public interface ParameterControl {

    /** Resolves a stable {@link ParameterTarget} to its compiled integer slot (-1 if unknown). Off-audio-thread. */
    default int resolveParameterSlot(ParameterTarget target) {
        return -1;
    }

    /** Enqueues a lock-free real-time update for a pre-bound parameter slot. */
    default boolean setParameter(int slot, float value, float rampMs) {
        return false;
    }

    /** Live track gain update in [0.0, 2.0] without restarting playback. */
    default boolean setTrackGain(int trackIndex, float gain) {
        return false;
    }

    /** Live track stereo pan update in [-1.0, 1.0] without restarting playback. */
    default boolean setTrackPan(int trackIndex, float pan) {
        return false;
    }

    /** Live track filter cutoff Hz preview/override in [20, 20000] without restarting playback. */
    default boolean setTrackFilterCutoff(int trackIndex, float cutoffHz) {
        return false;
    }

    /** Clears an interactive track cutoff preview override so automation/patch cutoff resumes cleanly. */
    default boolean clearTrackFilterCutoffOverride(int trackIndex) {
        return false;
    }

    /** Live bus Mid/Side stereo width update in [0.0, 2.0] without restarting playback. */
    default boolean setBusWidth(int busIndex, float width, boolean immediate) {
        return false;
    }

    /** Live bus effect wet mix update in [0.0, 1.0] without restarting playback. */
    default boolean setEffectWet(int busIndex, int effectIndex, float wet) {
        return false;
    }
}
