package willow.music.tracker.core.automation;

import willow.music.tracker.core.sequencer.ModuleData;
import willow.music.tracker.core.sequencer.TempoMap;
import willow.music.tracker.model.ParameterTarget;

import java.util.List;

/**
 * Load-time compiled flat primitive automation evaluator enabling zero-allocation,
 * sample-accurate cross-pattern evaluation with smooth parameter transitions.
 *
 * <p>Resolves both legacy index-based and M3 stable ID-based {@link ParameterTarget} lanes
 * into integer target indices at compile time so the audio thread performs zero lookups.
 */
public final class CompiledAutomation {

    private final int laneCount;
    private final AutomationCurve.TargetType[] targetTypes;
    private final int[] targetIndices;
    private final int[] secondaryIndices;
    private final long[][] pointFrames;
    private final float[][] pointValues;
    private final AutomationCurve.Interpolation[][] pointModes;

    private CompiledAutomation(List<AutomationCurve> curves, ModuleData moduleOrNull, TempoMap.Compiled tempoMap) {
        this.laneCount = curves.size();
        this.targetTypes = new AutomationCurve.TargetType[laneCount];
        this.targetIndices = new int[laneCount];
        this.secondaryIndices = new int[laneCount];
        this.pointFrames = new long[laneCount][];
        this.pointValues = new float[laneCount][];
        this.pointModes = new AutomationCurve.Interpolation[laneCount][];

        for (int i = 0; i < laneCount; i++) {
            AutomationCurve c = curves.get(i);
            targetTypes[i] = c.targetType();
            if (c.hasStableTarget()) {
                if (moduleOrNull == null) {
                    throw new IllegalArgumentException("Stable automation target requires ModuleData for resolution: " + c.stableTarget());
                }
                ParameterTarget t = c.stableTarget();
                switch (t.scope()) {
                    case TRACK -> {
                        int idx = moduleOrNull.resolveTrackIndexById(t.targetId());
                        if (idx < 0) throw new IllegalArgumentException("Unresolved automation trackId: " + t.targetId());
                        targetIndices[i] = idx;
                        secondaryIndices[i] = -1;
                    }
                    case BUS -> {
                        int idx = moduleOrNull.resolveBusIndexByIdOrName(t.targetId());
                        if (idx < 0) throw new IllegalArgumentException("Unresolved automation busId: " + t.targetId());
                        targetIndices[i] = idx;
                        secondaryIndices[i] = -1;
                    }
                    case EFFECT -> {
                        int bIdx = moduleOrNull.resolveBusIndexByIdOrName(t.targetId());
                        int eIdx = moduleOrNull.resolveEffectIndexById(bIdx, t.effectId());
                        if (bIdx < 0 || eIdx < 0) {
                            throw new IllegalArgumentException("Unresolved effect automation target: " + t);
                        }
                        targetIndices[i] = bIdx;
                        secondaryIndices[i] = eIdx;
                    }
                    default -> throw new IllegalArgumentException("Unsupported automation target scope: " + t.scope());
                }
            } else {
                targetIndices[i] = c.targetIndex();
                secondaryIndices[i] = -1;
            }

            List<AutomationCurve.Point> pts = c.points();
            int n = pts.size();
            pointFrames[i] = new long[n];
            pointValues[i] = new float[n];
            pointModes[i] = new AutomationCurve.Interpolation[n];
            for (int j = 0; j < n; j++) {
                AutomationCurve.Point p = pts.get(j);
                pointFrames[i][j] = tempoMap.tickToFrame(p.tick());
                pointValues[i][j] = p.value();
                pointModes[i][j] = p.interpolation();
            }
        }
    }

    public static CompiledAutomation compile(List<AutomationCurve> curves, TempoMap.Compiled tempoMap) {
        return new CompiledAutomation(curves, null, tempoMap);
    }

    public static CompiledAutomation compile(ModuleData module, TempoMap.Compiled tempoMap) {
        return new CompiledAutomation(module.automations(), module, tempoMap);
    }

    public int laneCount() { return laneCount; }
    public AutomationCurve.TargetType targetType(int lane) { return targetTypes[lane]; }
    public int targetIndex(int lane) { return targetIndices[lane]; }
    public int secondaryIndex(int lane) { return secondaryIndices[lane]; }

    public float evaluateAtSongFrame(int lane, long songFrame) {
        long[] frames = pointFrames[lane];
        float[] values = pointValues[lane];
        int n = frames.length;
        if (songFrame <= frames[0]) {
            return values[0];
        }
        if (songFrame >= frames[n - 1]) {
            return values[n - 1];
        }
        int lo = 0;
        int hi = n - 1;
        while (lo + 1 < hi) {
            int mid = (lo + hi) >>> 1;
            if (frames[mid] <= songFrame) {
                lo = mid;
            } else {
                hi = mid;
            }
        }
        long f0 = frames[lo];
        long f1 = frames[lo + 1];
        if (f1 <= f0) {
            return values[lo + 1];
        }
        double t = (songFrame - f0) / (double) (f1 - f0);
        return AutomationCurve.interpolate(values[lo], values[lo + 1], t, pointModes[lane][lo]);
    }
}
