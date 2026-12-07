package willow.music.tracker.core.instrument;

import java.util.Arrays;

/**
 * Immutable load-time decoded PCM sample buffer (mono or stereo) resident in memory.
 * Zero disk I/O occurs on the real-time audio thread.
 */
public final class SampleData {

    private final String id;
    private final float[] left;
    private final float[] right;
    private final boolean stereo;
    private final int sampleRate;
    private final int rootMidiNote;
    private final boolean loopEnabled;
    private final int loopStartFrame;
    private final int loopEndFrame;

    private SampleData(
            String id,
            float[] left,
            float[] right,
            boolean stereo,
            int sampleRate,
            int rootMidiNote,
            boolean loopEnabled,
            int loopStartFrame,
            int loopEndFrame) {
        this.id = ParamValidation.requireNonBlank("id", id);
        if (left == null || left.length == 0) {
            throw new IllegalArgumentException("Sample left buffer must not be empty");
        }
        if (stereo && (right == null || right.length != left.length)) {
            throw new IllegalArgumentException("Stereo right buffer must match left buffer length");
        }
        this.left = Arrays.copyOf(left, left.length);
        this.right = stereo ? Arrays.copyOf(right, right.length) : this.left;
        this.stereo = stereo;
        this.sampleRate = ParamValidation.requireRange("sampleRate", sampleRate, 8_000, 192_000);
        this.rootMidiNote = ParamValidation.requireRange("rootMidiNote", rootMidiNote, 0, 127);
        this.loopEnabled = loopEnabled;
        if (loopEnabled) {
            ParamValidation.requireRange("loopStartFrame", loopStartFrame, 0, left.length - 2);
            ParamValidation.requireRange("loopEndFrame", loopEndFrame, loopStartFrame + 1, left.length);
            this.loopStartFrame = loopStartFrame;
            this.loopEndFrame = loopEndFrame;
        } else {
            this.loopStartFrame = 0;
            this.loopEndFrame = left.length;
        }
    }

    public static SampleData mono(String id, float[] pcm, int sampleRate, int rootMidiNote) {
        return new SampleData(id, pcm, null, false, sampleRate, rootMidiNote, false, 0, pcm.length);
    }

    public static SampleData monoLooped(
            String id, float[] pcm, int sampleRate, int rootMidiNote, int loopStart, int loopEnd) {
        return new SampleData(id, pcm, null, false, sampleRate, rootMidiNote, true, loopStart, loopEnd);
    }

    public static SampleData stereo(String id, float[] left, float[] right, int sampleRate, int rootMidiNote) {
        return new SampleData(id, left, right, true, sampleRate, rootMidiNote, false, 0, left.length);
    }

    public static SampleData stereoLooped(
            String id, float[] left, float[] right, int sampleRate, int rootMidiNote, int loopStart, int loopEnd) {
        return new SampleData(id, left, right, true, sampleRate, rootMidiNote, true, loopStart, loopEnd);
    }

    public String id() {
        return id;
    }

    public int frameCount() {
        return left.length;
    }

    public boolean isStereo() {
        return stereo;
    }

    public int sampleRate() {
        return sampleRate;
    }

    public int rootMidiNote() {
        return rootMidiNote;
    }

    public boolean loopEnabled() {
        return loopEnabled;
    }

    public int loopStartFrame() {
        return loopStartFrame;
    }

    public int loopEndFrame() {
        return loopEndFrame;
    }

    public float sampleLeft(int index) {
        return left[index];
    }

    public float sampleRight(int index) {
        return right[index];
    }
}
