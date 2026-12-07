package willow.music.tracker.core.automation;

import willow.music.tracker.core.sequencer.TempoMap;

import java.util.List;

/**
 * Load-time compiled flat primitive automation evaluator enabling zero-allocation,
 * sample-accurate cross-pattern evaluation with smooth parameter transitions.
 */
public final class CompiledAutomation {

    private final int laneCount;
    private final AutomationCurve.TargetType[] targetTypes;
    private final int[] targetIndices;
    private final long[][] pointFrames;
    private final float[][] pointValues;
    private final AutomationCurve.Interpolation[][] pointModes;

    private CompiledAutomation(List<AutomationCurve> curves, TempoMap.Compiled tempoMap) {
        this.laneCount = curves.size();
        this.targetTypes = new AutomationCurve.TargetType[laneCount];
        this.targetIndices = new int[laneCount];
        this.pointFrames = new long[laneCount][];
        this.pointValues = new float[laneCount][];
        this.pointModes = new AutomationCurve.Interpolation[laneCount][];

        for (int i = 0; i < laneCount; i++) {
            AutomationCurve c = curves.get(i);
            targetTypes[i] = c.targetType();
            targetIndices[i] = c.targetIndex();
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
        return new CompiledAutomation(curves, tempoMap);
    }

    public int laneCount() {
        return laneCount;
    }

    public AutomationCurve.TargetType targetType(int lane) {
        return targetTypes[lane];
    }

    public int targetIndex(int lane) {
        return targetIndices[lane];
    }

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
        double t = (songFrame - f0) / (double) Math.max(1L, f1 - f0);
        return AutomationCurve.interpolate(values[lo], values[lo + 1], t, pointModes[lane][lo]);
    }
}
