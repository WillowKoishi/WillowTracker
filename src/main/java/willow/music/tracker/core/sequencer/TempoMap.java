package willow.music.tracker.core.sequencer;

import willow.music.tracker.core.instrument.ParamValidation;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Piecewise-constant tempo map supporting exact, drift-free tick-to-sample-frame conversion.
 */
public final class TempoMap {

    public static final double MIN_BPM = 20.0;
    public static final double MAX_BPM = 400.0;

    public record TempoChange(long tick, double bpm) {
        public TempoChange {
            ParamValidation.requireRange("tick", tick, 0L, Long.MAX_VALUE / 4);
            ParamValidation.requireFiniteInRange("bpm", bpm, MIN_BPM, MAX_BPM);
        }
    }

    private final List<TempoChange> changes;

    private TempoMap(List<TempoChange> changes) {
        if (changes.isEmpty()) {
            throw new IllegalArgumentException("TempoMap must contain at least one tempo entry at tick 0");
        }
        List<TempoChange> sorted = new ArrayList<>(changes);
        sorted.sort(Comparator.comparingLong(TempoChange::tick));
        if (sorted.get(0).tick() != 0L) {
            throw new IllegalArgumentException("First tempo entry must be at tick 0, got: " + sorted.get(0).tick());
        }
        // Deduplicate entries at the same tick, keeping the last defined value.
        List<TempoChange> deduped = new ArrayList<>(sorted.size());
        for (TempoChange tc : sorted) {
            if (!deduped.isEmpty() && deduped.get(deduped.size() - 1).tick() == tc.tick()) {
                deduped.set(deduped.size() - 1, tc);
            } else {
                deduped.add(tc);
            }
        }
        this.changes = List.copyOf(deduped);
    }

    public static TempoMap constant(double bpm) {
        return new TempoMap(List.of(new TempoChange(0L, bpm)));
    }

    public static TempoMap of(List<TempoChange> changes) {
        return new TempoMap(changes);
    }

    public List<TempoChange> changes() {
        return changes;
    }

    public double getBpmAtTick(long tick) {
        int idx = findSegmentByTick(tick);
        return changes.get(idx).bpm();
    }

    private int findSegmentByTick(long tick) {
        int lo = 0;
        int hi = changes.size() - 1;
        while (lo < hi) {
            int mid = (lo + hi + 1) >>> 1;
            if (changes.get(mid).tick() <= tick) {
                lo = mid;
            } else {
                hi = mid - 1;
            }
        }
        return lo;
    }

    /**
     * Binds this tempo map to a specific {@code sampleRate} and {@code ppq}, precomputing exact segment frame origins.
     */
    public Compiled compile(int sampleRate, int ppq) {
        ParamValidation.requireRange("sampleRate", sampleRate, 8_000, 192_000);
        ParamValidation.requireRange("ppq", ppq, 24, 3840);
        int n = changes.size();
        long[] segTicks = new long[n];
        double[] segBpm = new double[n];
        double[] segStartFrames = new double[n];
        double[] segSamplesPerTick = new double[n];

        double cumulativeFrames = 0.0;
        for (int i = 0; i < n; i++) {
            TempoChange tc = changes.get(i);
            if (i > 0) {
                long deltaTicks = tc.tick() - segTicks[i - 1];
                cumulativeFrames += deltaTicks * segSamplesPerTick[i - 1];
            }
            segTicks[i] = tc.tick();
            segBpm[i] = tc.bpm();
            segStartFrames[i] = cumulativeFrames;
            segSamplesPerTick[i] = (sampleRate * 60.0) / (tc.bpm() * ppq);
        }
        return new Compiled(segTicks, segBpm, segStartFrames, segSamplesPerTick);
    }

    /**
     * Precomputed sample-rate-bound tempo table with O(log N) drift-free lookups and zero allocation.
     */
    public static final class Compiled {
        private final long[] segTicks;
        private final double[] segBpm;
        private final double[] segStartFrames;
        private final double[] segSamplesPerTick;

        private Compiled(long[] segTicks, double[] segBpm, double[] segStartFrames, double[] segSamplesPerTick) {
            this.segTicks = segTicks;
            this.segBpm = segBpm;
            this.segStartFrames = segStartFrames;
            this.segSamplesPerTick = segSamplesPerTick;
        }

        public double tickToExactFrame(long tick) {
            if (tick <= 0L) {
                return 0.0;
            }
            int idx = findSegmentByTick(tick);
            return segStartFrames[idx] + (tick - segTicks[idx]) * segSamplesPerTick[idx];
        }

        public long tickToFrame(long tick) {
            return Math.round(tickToExactFrame(tick));
        }

        public long frameToTick(long frame) {
            if (frame <= 0L) {
                return 0L;
            }
            int idx = findSegmentByFrame(frame);
            double ticksInSeg = (frame - segStartFrames[idx]) / segSamplesPerTick[idx];
            return segTicks[idx] + Math.round(ticksInSeg);
        }

        public double bpmAtTick(long tick) {
            return segBpm[findSegmentByTick(tick)];
        }

        private int findSegmentByTick(long tick) {
            int lo = 0;
            int hi = segTicks.length - 1;
            while (lo < hi) {
                int mid = (lo + hi + 1) >>> 1;
                if (segTicks[mid] <= tick) {
                    lo = mid;
                } else {
                    hi = mid - 1;
                }
            }
            return lo;
        }

        private int findSegmentByFrame(long frame) {
            int lo = 0;
            int hi = segStartFrames.length - 1;
            while (lo < hi) {
                int mid = (lo + hi + 1) >>> 1;
                if (segStartFrames[mid] <= frame) {
                    lo = mid;
                } else {
                    hi = mid - 1;
                }
            }
            return lo;
        }
    }
}
