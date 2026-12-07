package willow.music.tracker.core.synth;

/**
 * Pure static band-limited oscillator primitives and pitch helpers (zero allocation).
 */
public final class Oscillators {

    public static final double TWO_PI = Math.PI * 2.0;
    public static final double INV_TWO_PI = 1.0 / TWO_PI;

    // 4096-entry linearly interpolated sine table: peak error < 3e-7 (~-130 dB), ~10x faster than Math.sin.
    private static final int SINE_TABLE_SIZE = 4096;
    private static final int SINE_TABLE_MASK = SINE_TABLE_SIZE - 1;
    private static final double[] SINE_TABLE = new double[SINE_TABLE_SIZE + 1];

    static {
        for (int i = 0; i <= SINE_TABLE_SIZE; i++) {
            SINE_TABLE[i] = Math.sin((i * TWO_PI) / SINE_TABLE_SIZE);
        }
    }

    private Oscillators() {
    }

    /**
     * High-precision linearly interpolated sine from phase in cycles (any finite double, wraps cleanly).
     */
    public static double fastSineCycles(double cycles) {
        double scaled = cycles * SINE_TABLE_SIZE;
        int idx = (int) Math.floor(scaled);
        double frac = scaled - idx;
        int i0 = idx & SINE_TABLE_MASK;
        double s0 = SINE_TABLE[i0];
        return s0 + frac * (SINE_TABLE[i0 + 1] - s0);
    }

    /**
     * High-precision linearly interpolated sine from phase in radians (any finite double).
     */
    public static double fastSineRad(double radians) {
        return fastSineCycles(radians * INV_TWO_PI);
    }

    public static double midiNoteToHz(double midiNote) {
        return 440.0 * Math.pow(2.0, (midiNote - 69.0) / 12.0);
    }

    public static double applyCents(double baseHz, double cents) {
        if (cents == 0.0) {
            return baseHz;
        }
        return baseHz * Math.pow(2.0, cents / 1200.0);
    }

    /**
     * Sine wave for phase in [0, 1).
     */
    public static double sine(double phase) {
        return Math.sin(phase * TWO_PI);
    }

    /**
     * Triangle wave for phase in [0, 1).
     */
    public static double triangle(double phase) {
        double v = 4.0 * phase;
        if (phase < 0.25) {
            return v;
        } else if (phase < 0.75) {
            return 2.0 - v;
        } else {
            return v - 4.0;
        }
    }

    /**
     * Anti-aliased PolyBLEP sawtooth wave for phase in [0, 1) and phase increment {@code dt = freq / sampleRate}.
     */
    public static double polyBlepSaw(double phase, double dt) {
        double value = 2.0 * phase - 1.0;
        return value - polyBlep(phase, dt);
    }

    /**
     * Anti-aliased PolyBLEP pulse/PWM wave for phase in [0, 1), {@code dt = freq / sampleRate}, and {@code duty in (0, 1)}.
     */
    public static double polyBlepPulse(double phase, double dt, double duty) {
        double value = phase < duty ? 1.0 : -1.0;
        value += polyBlep(phase, dt);
        double shifted = phase - duty;
        if (shifted < 0.0) {
            shifted += 1.0;
        }
        value -= polyBlep(shifted, dt);
        return value;
    }

    /**
     * 2-sample Polynomial Band-Limited Step (PolyBLEP) residual.
     */
    public static double polyBlep(double t, double dt) {
        if (dt <= 0.0 || dt >= 0.5) {
            return 0.0;
        }
        if (t < dt) {
            double x = t / dt;
            return x + x - x * x - 1.0;
        }
        if (t > 1.0 - dt) {
            double x = (t - 1.0) / dt;
            return x * x + x + x + 1.0;
        }
        return 0.0;
    }
}
