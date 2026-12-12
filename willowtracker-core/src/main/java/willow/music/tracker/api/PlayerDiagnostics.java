package willow.music.tracker.api;

import willow.music.tracker.core.TrackRuntimeStatus;
import willow.music.tracker.core.diagnostics.TimingStats;

/**
 * Optional public diagnostics, oscilloscope capture, and stem capture view for {@link TrackerPlayer}.
 * Allows Editor and Tools to inspect runtime telemetry without depending on internal player classes.
 */
public interface PlayerDiagnostics {

    int SCOPE_WINDOW_SIZE = 128;

    void setTrackScopesEnabled(boolean enabled);

    void setBusScopesEnabled(boolean enabled);

    void setRenderTimingsEnabled(boolean enabled);

    float copyTrackWaveform(int trackIndex, float[] dst);

    void copyBusWaveform(int busIndex, float[] dst);

    TrackRuntimeStatus trackRuntimeStatus(int trackIndex);

    TimingStats blockTimings();

    long getDroppedCommandCount();

    long getCoalescedCommandCount();

    void setStemCaptureEnabled(boolean enabled);

    void copyLastBusStem(int busIndex, float[] left, float[] right, int offset, int frames);
}
