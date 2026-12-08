package willow.music.tracker.core;

/** UI-side value decoded from one atomically published audio-thread word. */
public record TrackRuntimeStatus(int lastCommand, int midiNote, int velocityPercent,
                                 int activeVoices, int releasingVoices, int cutoffHz, boolean playing) {
    public static final int NONE = 0;
    public static final int NOTE_ON = 1;
    public static final int NOTE_OFF = 2;

    public static TrackRuntimeStatus decode(long word) {
        return new TrackRuntimeStatus((int) (word & 3), (int) ((word >>> 2) & 127),
                (int) ((word >>> 9) & 127), (int) ((word >>> 16) & 2047),
                (int) ((word >>> 27) & 2047), (int) ((word >>> 38) & 65535),
                (word & (1L << 54)) != 0);
    }
}
