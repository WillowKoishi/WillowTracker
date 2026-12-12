package willow.music.tracker.model;

import willow.music.tracker.core.instrument.ParamValidation;

import java.util.List;
import java.util.Objects;

/**
 * Unified declarative parameter metadata driving UI rendering, validation, serialization,
 * and compile-time binding (M3 §5.1).
 *
 * <p>Explicitly distinguishes UI display scale ({@link ScaleType}), automation curve interpolation,
 * and DSP smoothing ({@code smoothingMs}) — the three are never conflated.
 */
public record ParameterSpec(
        String id,
        String displayNameKey,
        String unit,
        ParameterScope scope,
        double min,
        double max,
        double defaultValue,
        double step,
        ScaleType displayScale,
        boolean automatable,
        double smoothingMs,
        UpdatePolicy updatePolicy,
        List<String> enumLabels) {

    public enum ScaleType {
        LINEAR,
        LOGARITHMIC,
        DISCRETE,
        BOOLEAN
    }

    public enum UpdatePolicy {
        /** Smoothly updated on the real-time audio thread without device restart. */
        REALTIME_SMOOTHED,
        /** Updated atomically on the real-time audio thread at block/event boundary. */
        REALTIME_STEP,
        /** Structural parameter requiring off-thread recompile or DSP rebuild. */
        RECOMPILE_REQUIRED
    }

    public enum ParameterScope {
        TRACK,
        BUS,
        EFFECT,
        VOICE,
        MASTER
    }

    public ParameterSpec {
        ParamValidation.requireNonBlank("id", id);
        ParamValidation.requireNonBlank("displayNameKey", displayNameKey);
        unit = unit == null ? "" : unit;
        Objects.requireNonNull(scope, "scope");
        if (!Double.isFinite(min) || !Double.isFinite(max) || max < min) {
            throw new IllegalArgumentException("Invalid parameter range [" + min + ", " + max + "] for " + id);
        }
        if (!Double.isFinite(defaultValue) || defaultValue < min || defaultValue > max) {
            throw new IllegalArgumentException("Default value " + defaultValue + " outside [" + min + ", " + max + "] for " + id);
        }
        if (!Double.isFinite(step) || step < 0.0) {
            throw new IllegalArgumentException("Invalid step " + step + " for " + id);
        }
        Objects.requireNonNull(displayScale, "displayScale");
        if (!Double.isFinite(smoothingMs) || smoothingMs < 0.0 || smoothingMs > 5000.0) {
            throw new IllegalArgumentException("Invalid smoothingMs " + smoothingMs + " for " + id);
        }
        Objects.requireNonNull(updatePolicy, "updatePolicy");
        enumLabels = enumLabels == null ? List.of() : List.copyOf(enumLabels);
    }

    public double validate(double value) {
        if (!Double.isFinite(value) || value < min || value > max) {
            throw new IllegalArgumentException(
                    "Parameter '" + id + "' value " + value + " out of range [" + min + ", " + max + "]");
        }
        return value;
    }

    public float validateFloat(float value) {
        return (float) validate(value);
    }

    public double clamp(double value) {
        if (!Double.isFinite(value)) return defaultValue;
        return Math.max(min, Math.min(max, value));
    }

    /** Normalized UI slider position in [0, 1] honoring LINEAR or LOGARITHMIC display scale. */
    public double toNormalized(double value) {
        double c = clamp(value);
        if (max <= min) return 0.0;
        if (displayScale == ScaleType.LOGARITHMIC && min > 0.0) {
            return Math.log(c / min) / Math.log(max / min);
        }
        return (c - min) / (max - min);
    }

    /** Maps normalized UI slider position in [0, 1] back to physical parameter value. */
    public double fromNormalized(double norm) {
        double t = Math.max(0.0, Math.min(1.0, Double.isFinite(norm) ? norm : 0.0));
        double raw = (displayScale == ScaleType.LOGARITHMIC && min > 0.0)
                ? min * Math.pow(max / min, t)
                : min + (max - min) * t;
        if (step > 0.0) {
            raw = min + Math.round((raw - min) / step) * step;
        }
        return clamp(raw);
    }

    public static ParameterSpec continuous(
            String id, String displayNameKey, String unit, ParameterScope scope,
            double min, double max, double defaultValue, ScaleType scale,
            boolean automatable, double smoothingMs, UpdatePolicy policy) {
        return new ParameterSpec(id, displayNameKey, unit, scope, min, max, defaultValue,
                0.0, scale, automatable, smoothingMs, policy, List.of());
    }
}
