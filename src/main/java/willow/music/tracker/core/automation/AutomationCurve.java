package willow.music.tracker.core.automation;

import willow.music.tracker.core.instrument.ParamValidation;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Cross-pattern parameter automation lane supporting STEP, LINEAR, and LOGARITHMIC interpolation.
 * Frequency parameters (e.g., filter cutoff Hz) should prefer {@link Interpolation#LOG}.
 */
public final class AutomationCurve {

    public enum TargetType {
        TRACK_FILTER_CUTOFF_HZ,
        BUS_GAIN,
        TRACK_GAIN,
        BUS_WIDTH
    }

    public enum Interpolation {
        STEP,
        LINEAR,
        LOG
    }

    public record Point(long tick, float value, Interpolation interpolation) {
        public Point {
            ParamValidation.requireRange("tick", tick, 0L, Long.MAX_VALUE / 4);
            ParamValidation.requireFiniteInRange("value", value, 0.0f, 20_000.0f);
            Objects.requireNonNull(interpolation, "interpolation");
        }
    }

    private final TargetType targetType;
    private final int targetIndex;
    private final List<Point> points;

    private AutomationCurve(TargetType targetType, int targetIndex, List<Point> points) {
        this.targetType = Objects.requireNonNull(targetType, "targetType");
        this.targetIndex = ParamValidation.requireRange("targetIndex", targetIndex, 0, 255);
        if (points == null || points.isEmpty()) {
            throw new IllegalArgumentException("AutomationCurve requires at least one control point");
        }
        List<Point> sorted = new ArrayList<>(points);
        sorted.sort(Comparator.comparingLong(Point::tick));
        for (Point p : sorted) {
            if (targetType == TargetType.TRACK_FILTER_CUTOFF_HZ) {
                ParamValidation.requireFiniteInRange("cutoffHz", p.value(), 20.0f, 20_000.0f);
            } else {
                ParamValidation.requireFiniteInRange("busGain", p.value(), 0.0f, 2.0f);
            }
        }
        this.points = List.copyOf(sorted);
    }

    public static Builder trackFilterCutoff(int trackIndex) {
        return new Builder(TargetType.TRACK_FILTER_CUTOFF_HZ, trackIndex);
    }

    public static Builder busGain(int busIndex) {
        return new Builder(TargetType.BUS_GAIN, busIndex);
    }
    public static Builder trackGain(int trackIndex) { return new Builder(TargetType.TRACK_GAIN,trackIndex); }
    public static Builder busWidth(int busIndex) { return new Builder(TargetType.BUS_WIDTH,busIndex); }

    public TargetType targetType() {
        return targetType;
    }

    public int targetIndex() {
        return targetIndex;
    }

    public List<Point> points() {
        return points;
    }

    /**
     * Pure analytical evaluation at musical tick (useful for testing & offline inspection).
     */
    public float evaluateAtTick(long tick) {
        int n = points.size();
        if (tick <= points.get(0).tick()) {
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
        double t = (tick - a.tick()) / (double) Math.max(1L, b.tick() - a.tick());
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
        private final List<Point> points = new ArrayList<>();

        private Builder(TargetType targetType, int targetIndex) {
            this.targetType = targetType;
            this.targetIndex = targetIndex;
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
            return new AutomationCurve(targetType, targetIndex, points);
        }
    }
}
