package willow.music.tracker.core.automation;

import willow.music.tracker.core.instrument.ParamValidation;
import willow.music.tracker.model.ParameterRegistry;
import willow.music.tracker.model.ParameterSpec;
import willow.music.tracker.model.ParameterTarget;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Cross-pattern parameter automation lane supporting STEP, LINEAR, and LOGARITHMIC interpolation,
 * plus both legacy index-based addressing and M3 stable ID-based {@link ParameterTarget} addressing.
 */
public final class AutomationCurve {

    public enum TargetType {
        TRACK_FILTER_CUTOFF_HZ(0, ParameterRegistry.TRACK_FILTER_CUTOFF),
        BUS_GAIN(1, ParameterRegistry.BUS_GAIN),
        TRACK_GAIN(2, ParameterRegistry.TRACK_GAIN),
        BUS_WIDTH(3, ParameterRegistry.BUS_WIDTH),
        TRACK_PAN(4, ParameterRegistry.TRACK_PAN),
        EFFECT_WET(5, ParameterRegistry.EFFECT_WET);

        private final int wireId;
        private final String parameterId;

        TargetType(int wireId, String parameterId) {
            this.wireId = wireId;
            this.parameterId = parameterId;
        }

        public int wireId() { return wireId; }
        public String parameterId() { return parameterId; }

        public static TargetType fromWireId(int wireId) {
            for (TargetType t : values()) {
                if (t.wireId == wireId) return t;
            }
            throw new IllegalArgumentException("Unknown AutomationCurve.TargetType wireId: " + wireId);
        }

        public static TargetType fromParameterTarget(ParameterTarget target) {
            return switch (target.parameterId()) {
                case ParameterRegistry.TRACK_FILTER_CUTOFF -> TRACK_FILTER_CUTOFF_HZ;
                case ParameterRegistry.BUS_GAIN -> BUS_GAIN;
                case ParameterRegistry.TRACK_GAIN -> TRACK_GAIN;
                case ParameterRegistry.BUS_WIDTH -> BUS_WIDTH;
                case ParameterRegistry.TRACK_PAN -> TRACK_PAN;
                case ParameterRegistry.EFFECT_WET -> EFFECT_WET;
                default -> throw new IllegalArgumentException("Unsupported automated parameter: " + target.parameterId());
            };
        }
    }

    public enum Interpolation {
        STEP(0),
        LINEAR(1),
        LOG(2);

        private final int wireId;

        Interpolation(int wireId) { this.wireId = wireId; }
        public int wireId() { return wireId; }

        public static Interpolation fromWireId(int wireId) {
            for (Interpolation i : values()) {
                if (i.wireId == wireId) return i;
            }
            throw new IllegalArgumentException("Unknown Interpolation wireId: " + wireId);
        }
    }

    public record Point(long tick, float value, Interpolation interpolation) {
        public Point {
            ParamValidation.requireRange("tick", tick, 0L, Long.MAX_VALUE / 4);
            ParamValidation.requireFiniteInRange("value", value, -20_000.0f, 20_000.0f);
            Objects.requireNonNull(interpolation, "interpolation");
        }
    }

    private final TargetType targetType;
    private final int targetIndex;
    private final ParameterTarget stableTarget; // optional M3 stable ID target
    private final List<Point> points;

    private AutomationCurve(TargetType targetType, int targetIndex, ParameterTarget stableTarget, List<Point> points) {
        this.targetType = Objects.requireNonNull(targetType, "targetType");
        this.stableTarget = stableTarget;
        if (stableTarget != null) {
            ParameterSpec spec = ParameterRegistry.require(stableTarget.parameterId());
            if (!spec.automatable()) {
                throw new IllegalArgumentException("Parameter is not automatable: " + stableTarget.parameterId());
            }
            this.targetIndex = Math.max(-1, targetIndex);
        } else {
            this.targetIndex = ParamValidation.requireRange("targetIndex", targetIndex, 0, 255);
        }

        if (points == null || points.isEmpty()) {
            throw new IllegalArgumentException("AutomationCurve requires at least one control point");
        }
        ParameterSpec spec = ParameterRegistry.require(targetType.parameterId());
        List<Point> sorted = new ArrayList<>(points);
        sorted.sort(Comparator.comparingLong(Point::tick));
        for (Point p : sorted) {
            spec.validate(p.value());
        }
        this.points = List.copyOf(sorted);
    }

    public static Builder trackFilterCutoff(int trackIndex) {
        return new Builder(TargetType.TRACK_FILTER_CUTOFF_HZ, trackIndex, null);
    }

    public static Builder busGain(int busIndex) {
        return new Builder(TargetType.BUS_GAIN, busIndex, null);
    }

    public static Builder trackGain(int trackIndex) {
        return new Builder(TargetType.TRACK_GAIN, trackIndex, null);
    }

    public static Builder trackPan(int trackIndex) {
        return new Builder(TargetType.TRACK_PAN, trackIndex, null);
    }

    public static Builder busWidth(int busIndex) {
        return new Builder(TargetType.BUS_WIDTH, busIndex, null);
    }

    /** M3 stable ID-based automation builder (resilient to track/bus/effect reordering and renaming). */
    public static Builder forTarget(ParameterTarget target) {
        Objects.requireNonNull(target, "target");
        ParameterSpec spec = ParameterRegistry.require(target.parameterId());
        if (!spec.automatable()) {
            throw new IllegalArgumentException("Parameter is not automatable: " + target.parameterId());
        }
        TargetType tt = TargetType.fromParameterTarget(target);
        return new Builder(tt, -1, target);
    }

    public TargetType targetType() {
        return targetType;
    }

    public int targetIndex() {
        return targetIndex;
    }

    public ParameterTarget stableTarget() {
        return stableTarget;
    }

    public boolean hasStableTarget() {
        return stableTarget != null;
    }

    public List<Point> points() {
        return points;
    }

    /**
     * Pure analytical evaluation at musical tick (useful for testing & offline inspection).
     * Duplicate ticks resolve deterministically to the last point at that tick.
     */
    public float evaluateAtTick(long tick) {
        int n = points.size();
        if (tick < points.get(0).tick()) {
            return points.get(0).value();
        }
        if (tick >= points.get(n - 1).tick()) {
            return points.get(n - 1).value();
        }
        int lo = 0;
        int hi = n - 1;
        while (lo + 1 < hi) {
            int mid = (lo + hi) >>> 1;
            if (points.get(mid).tick() <= tick) {
                lo = mid;
            } else {
                hi = mid;
            }
        }
        Point a = points.get(lo);
        Point b = points.get(lo + 1);
        if (b.tick() <= a.tick()) {
            return b.value();
        }
        double t = (tick - a.tick()) / (double) (b.tick() - a.tick());
        return interpolate(a.value(), b.value(), t, a.interpolation());
    }

    public static float interpolate(float v0, float v1, double t, Interpolation mode) {
        if (t <= 0.0) {
            return v0;
        }
        if (t >= 1.0) {
            return v1;
        }
        return switch (mode) {
            case STEP -> v0;
            case LINEAR -> (float) (v0 + (v1 - v0) * t);
            case LOG -> {
                if (v0 <= 0.0f || v1 <= 0.0f) {
                    yield (float) (v0 + (v1 - v0) * t);
                }
                yield (float) (v0 * Math.pow(v1 / (double) v0, t));
            }
        };
    }

    public static final class Builder {
        private final TargetType targetType;
        private final int targetIndex;
        private final ParameterTarget stableTarget;
        private final List<Point> points = new ArrayList<>();

        private Builder(TargetType targetType, int targetIndex, ParameterTarget stableTarget) {
            this.targetType = targetType;
            this.targetIndex = targetIndex;
            this.stableTarget = stableTarget;
        }

        public Builder point(long tick, float value, Interpolation interpolation) {
            points.add(new Point(tick, value, interpolation));
            return this;
        }

        public Builder linear(long tick, float value) {
            return point(tick, value, Interpolation.LINEAR);
        }

        public Builder log(long tick, float value) {
            return point(tick, value, Interpolation.LOG);
        }

        public Builder step(long tick, float value) {
            return point(tick, value, Interpolation.STEP);
        }

        public AutomationCurve build() {
            return new AutomationCurve(targetType, targetIndex, stableTarget, points);
        }
    }
}
