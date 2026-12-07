package willow.music.tracker.core.sequencer;

import willow.music.tracker.core.instrument.ParamValidation;

/**
 * Places a referenced {@link Pattern} onto a track at {@code startTick}, optionally repeating {@code repeatCount} times.
 */
public record ArrangementEntry(
        int trackIndex,
        String patternId,
        long startTick,
        int repeatCount) {

    public ArrangementEntry {
        ParamValidation.requireRange("trackIndex", trackIndex, 0, 255);
        ParamValidation.requireNonBlank("patternId", patternId);
        ParamValidation.requireRange("startTick", startTick, 0L, Long.MAX_VALUE / 4);
        ParamValidation.requireRange("repeatCount", repeatCount, 1, 10_000);
    }

    public static ArrangementEntry of(int trackIndex, String patternId, long startTick) {
        return new ArrangementEntry(trackIndex, patternId, startTick, 1);
    }

    public static ArrangementEntry repeat(int trackIndex, String patternId, long startTick, int repeatCount) {
        return new ArrangementEntry(trackIndex, patternId, startTick, repeatCount);
    }
}
