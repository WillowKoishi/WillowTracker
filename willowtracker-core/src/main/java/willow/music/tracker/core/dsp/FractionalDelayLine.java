package willow.music.tracker.core.dsp;

import willow.music.tracker.core.instrument.ParamValidation;

import java.util.Arrays;

/**
 * Shared power-of-two circular delay line supporting linear and 4-point Hermite fractional reads
 * with zero heap allocation during processing.
 */
public final class FractionalDelayLine {

    private float[] buffer;
    private int mask;
    private int writeIndex;

    public FractionalDelayLine(int maxDelaySamples) {
        int cap = nextPowerOfTwo(Math.max(16, maxDelaySamples + 4));
        this.buffer = new float[cap];
        this.mask = cap - 1;
        this.writeIndex = 0;
    }

    public void resizeIfNeeded(int maxDelaySamples) {
        int needed = nextPowerOfTwo(Math.max(16, maxDelaySamples + 4));
        if (buffer.length < needed) {
            this.buffer = new float[needed];
            this.mask = needed - 1;
            this.writeIndex = 0;
        }
    }

    public void reset() {
        Arrays.fill(buffer, 0.0f);
        writeIndex = 0;
    }

    public void write(float sample) {
        buffer[writeIndex] = ParamValidation.sanitizeSample(sample);
        writeIndex = (writeIndex + 1) & mask;
    }

    /**
     * Reads sample delayed by {@code delaySamples} (fractional >= 1.0) using linear interpolation.
     */
    public float readLinear(double delaySamples) {
        double maxDelay = mask - 2;
        double clamped = Math.max(0.0, Math.min(maxDelay, delaySamples));
        int intDelay = (int) clamped;
        double frac = clamped - intDelay;

        int i0 = (writeIndex - 1 - intDelay) & mask;
        int i1 = (writeIndex - 2 - intDelay) & mask;
        return (float) (buffer[i0] + frac * (buffer[i1] - buffer[i0]));
    }

    /**
     * Reads sample delayed by {@code delaySamples} (fractional >= 1.0) using 4-point cubic Hermite interpolation.
     */
    public float readHermite(double delaySamples) {
        double maxDelay = mask - 3;
        double clamped = Math.max(1.0, Math.min(maxDelay, delaySamples));
        int intDelay = (int) clamped;
        double frac = clamped - intDelay;

        // Going backwards in time: writeIndex-1 is newest
        int idxM1 = (writeIndex - intDelay) & mask;
        int idx0 = (writeIndex - 1 - intDelay) & mask;
        int idx1 = (writeIndex - 2 - intDelay) & mask;
        int idx2 = (writeIndex - 3 - intDelay) & mask;

        double y0 = buffer[idxM1];
        double y1 = buffer[idx0];
        double y2 = buffer[idx1];
        double y3 = buffer[idx2];

        double c0 = y1;
        double c1 = 0.5 * (y2 - y0);
        double c2 = y0 - 2.5 * y1 + 2.0 * y2 - 0.5 * y3;
        double c3 = 0.5 * (y3 - y0) + 1.5 * (y1 - y2);
        return (float) (((c3 * frac + c2) * frac + c1) * frac + c0);
    }

    private static int nextPowerOfTwo(int v) {
        int n = 1;
        while (n < v) {
            n <<= 1;
        }
        return n;
    }
}
