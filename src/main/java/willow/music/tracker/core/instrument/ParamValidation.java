package willow.music.tracker.core.instrument;

/**
 * Parameter validation utilities enforcing explicit finite bounds across the engine.
 */
public final class ParamValidation {

    private ParamValidation() {
    }

    public static float requireFiniteInRange(String name, float value, float min, float max) {
        if (!Float.isFinite(value) || value < min || value > max) {
            throw new IllegalArgumentException(
                    name + " must be finite in [" + min + ", " + max + "], got: " + value);
        }
        return value;
    }

    public static double requireFiniteInRange(String name, double value, double min, double max) {
        if (!Double.isFinite(value) || value < min || value > max) {
            throw new IllegalArgumentException(
                    name + " must be finite in [" + min + ", " + max + "], got: " + value);
        }
        return value;
    }

    public static int requireRange(String name, int value, int min, int max) {
        if (value < min || value > max) {
            throw new IllegalArgumentException(
                    name + " must be in [" + min + ", " + max + "], got: " + value);
        }
        return value;
    }

    public static long requireRange(String name, long value, long min, long max) {
        if (value < min || value > max) {
            throw new IllegalArgumentException(
                    name + " must be in [" + min + ", " + max + "], got: " + value);
        }
        return value;
    }

    public static String requireNonBlank(String name, String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be null or blank");
        }
        return value;
    }

    public static float sanitizeSample(float sample) {
        if (!Float.isFinite(sample)) {
            return 0.0f;
        }
        // Flush denormals to zero to avoid CPU slowdowns in DSP loops.
        return Math.abs(sample) < 1.0e-30f ? 0.0f : sample;
    }
}
