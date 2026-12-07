package willow.music.tracker.core.sequencer;

import willow.music.tracker.core.instrument.ParamValidation;

/**
 * Immutable track configuration routing notes to an instrument and a target mix bus.
 */
public record TrackDef(
        int index,
        String name,
        String busName,
        String instrumentId,
        float gain,
        float pan,
        int polyphonyLimit) {

    public TrackDef {
        ParamValidation.requireRange("index", index, 0, 255);
        ParamValidation.requireNonBlank("name", name);
        ParamValidation.requireNonBlank("busName", busName);
        ParamValidation.requireNonBlank("instrumentId", instrumentId);
        ParamValidation.requireFiniteInRange("gain", gain, 0.0f, 2.0f);
        ParamValidation.requireFiniteInRange("pan", pan, -1.0f, 1.0f);
        ParamValidation.requireRange("polyphonyLimit", polyphonyLimit, 1, 1024);
    }

    public static TrackDef of(int index, String name, String busName, String instrumentId, int polyphonyLimit) {
        return new TrackDef(index, name, busName, instrumentId, 1.0f, 0.0f, polyphonyLimit);
    }
}
