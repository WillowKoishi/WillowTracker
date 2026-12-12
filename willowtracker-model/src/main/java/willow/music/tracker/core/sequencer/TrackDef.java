package willow.music.tracker.core.sequencer;

import willow.music.tracker.core.instrument.ParamValidation;

/**
 * Immutable track configuration with a stable persistent {@code id}, routing notes to an instrument and bus.
 */
public record TrackDef(
        String id,
        int index,
        String name,
        String busName,
        String instrumentId,
        float gain,
        float pan,
        int polyphonyLimit) {

    public TrackDef {
        ParamValidation.requireNonBlank("id", id);
        ParamValidation.requireRange("index", index, 0, 255);
        ParamValidation.requireNonBlank("name", name);
        ParamValidation.requireNonBlank("busName", busName);
        ParamValidation.requireNonBlank("instrumentId", instrumentId);
        ParamValidation.requireFiniteInRange("gain", gain, 0.0f, 2.0f);
        ParamValidation.requireFiniteInRange("pan", pan, -1.0f, 1.0f);
        ParamValidation.requireRange("polyphonyLimit", polyphonyLimit, 1, 1024);
    }

    /** Backwards-compatible constructor assigning a deterministic stable ID from track index. */
    public TrackDef(
            int index,
            String name,
            String busName,
            String instrumentId,
            float gain,
            float pan,
            int polyphonyLimit) {
        this("track_" + index, index, name, busName, instrumentId, gain, pan, polyphonyLimit);
    }

    public static TrackDef of(int index, String name, String busName, String instrumentId, int polyphonyLimit) {
        return new TrackDef("track_" + index, index, name, busName, instrumentId, 1.0f, 0.0f, polyphonyLimit);
    }

    public static TrackDef withId(
            String id, int index, String name, String busName, String instrumentId,
            float gain, float pan, int polyphonyLimit) {
        return new TrackDef(id, index, name, busName, instrumentId, gain, pan, polyphonyLimit);
    }

    public TrackDef withIndex(int newIndex) {
        return new TrackDef(id, newIndex, name, busName, instrumentId, gain, pan, polyphonyLimit);
    }

    public TrackDef withGain(float newGain) {
        return new TrackDef(id, index, name, busName, instrumentId, newGain, pan, polyphonyLimit);
    }

    public TrackDef withPan(float newPan) {
        return new TrackDef(id, index, name, busName, instrumentId, gain, newPan, polyphonyLimit);
    }
}
