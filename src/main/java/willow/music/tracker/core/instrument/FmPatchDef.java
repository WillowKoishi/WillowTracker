package willow.music.tracker.core.instrument;

import java.util.Arrays;
import java.util.Objects;

/**
 * Immutable 6-Operator Phase-Modulation (PM/FM) patch definition backed by a validated
 * Directed Acyclic Graph (DAG) modulation matrix plus controlled delayed feedback.
 *
 * <p>Operators are indexed 0..5 corresponding to OP1..OP6.
 */
public final class FmPatchDef {

    public static final int MAX_OPERATORS = 6;
    public static final float MAX_MOD_INDEX_RAD = 12.0f;
    public static final float MAX_DELAYED_FEEDBACK_RAD = 2.5f;

    private final FmOperatorDef[] operators;
    private final float[][] modMatrixRad; // [src][dst] in radians
    private final float[] carrierGains;
    private final int[] evalOrder;        // precomputed topological order (modulators -> carriers)
    private final int[] activeEvalOrder;  // enabled operators only, in topological order
    private final int[][] modSrcOps;      // sparse incoming modulator indices per dst op
    private final float[][] modSrcDepths; // sparse incoming modulation depths (rad) per dst op
    private final int feedbackSrcOp;      // optional cross-op delayed feedback source (-1 if none)
    private final int feedbackDstOp;      // optional cross-op delayed feedback dest (-1 if none)
    private final float delayedFeedbackRad;
    private final LfoParams vibrato;
    private final float breathNoiseGain;
    private final int algorithmHint;      // 0 = custom DAG, 1..32 = DX7 algorithm number

    private FmPatchDef(Builder b) {
        this.operators = new FmOperatorDef[MAX_OPERATORS];
        this.carrierGains = new float[MAX_OPERATORS];
        this.modMatrixRad = new float[MAX_OPERATORS][MAX_OPERATORS];

        boolean anyCarrier = false;
        for (int i = 0; i < MAX_OPERATORS; i++) {
            this.operators[i] = b.operators[i] != null ? b.operators[i] : FmOperatorDef.DISABLED;
            this.carrierGains[i] = ParamValidation.requireFiniteInRange("carrierGains[" + i + "]", b.carrierGains[i], 0.0f, 4.0f);
            if (this.operators[i].enabled() && this.carrierGains[i] > 0.0f) {
                anyCarrier = true;
            }
            for (int j = 0; j < MAX_OPERATORS; j++) {
                float depth = ParamValidation.requireFiniteInRange(
                        "modMatrixRad[" + i + "][" + j + "]", b.modMatrixRad[i][j], 0.0f, MAX_MOD_INDEX_RAD);
                if (i == j && depth > 0.0f) {
                    throw new IllegalArgumentException(
                            "Self-loop in modMatrixRad[" + i + "][" + i + "] is disallowed; use feedbackIndexRad instead");
                }
                this.modMatrixRad[i][j] = depth;
            }
        }
        if (!anyCarrier) {
            throw new IllegalArgumentException("FmPatchDef must have at least one enabled carrier with gain > 0");
        }

        // Validate DAG acyclicity and precompute zero-allocation evaluation order via Kahn's algorithm.
        this.evalOrder = computeTopologicalOrder(this.modMatrixRad);

        // Precompute sparse enabled evaluation order & incoming modulation edge lists for hot-loop speed.
        int enabledCnt = 0;
        for (int op : this.evalOrder) {
            if (this.operators[op].enabled()) enabledCnt++;
        }
        this.activeEvalOrder = new int[enabledCnt];
        int aeIdx = 0;
        for (int op : this.evalOrder) {
            if (this.operators[op].enabled()) this.activeEvalOrder[aeIdx++] = op;
        }
        this.modSrcOps = new int[MAX_OPERATORS][];
        this.modSrcDepths = new float[MAX_OPERATORS][];
        for (int dst = 0; dst < MAX_OPERATORS; dst++) {
            int inCount = 0;
            for (int src = 0; src < MAX_OPERATORS; src++) {
                if (this.operators[src].enabled() && this.modMatrixRad[src][dst] > 0.0f) inCount++;
            }
            int[] srcs = new int[inCount];
            float[] depths = new float[inCount];
            int k = 0;
            for (int src = 0; src < MAX_OPERATORS; src++) {
                float d = this.modMatrixRad[src][dst];
                if (this.operators[src].enabled() && d > 0.0f) {
                    srcs[k] = src;
                    depths[k] = d;
                    k++;
                }
            }
            this.modSrcOps[dst] = srcs;
            this.modSrcDepths[dst] = depths;
        }

        if (b.feedbackSrcOp >= 0 || b.feedbackDstOp >= 0) {
            this.feedbackSrcOp = ParamValidation.requireRange("feedbackSrcOp", b.feedbackSrcOp, 0, MAX_OPERATORS - 1);
            this.feedbackDstOp = ParamValidation.requireRange("feedbackDstOp", b.feedbackDstOp, 0, MAX_OPERATORS - 1);
        } else {
            this.feedbackSrcOp = -1;
            this.feedbackDstOp = -1;
        }
        this.delayedFeedbackRad = ParamValidation.requireFiniteInRange(
                "delayedFeedbackRad", b.delayedFeedbackRad, 0.0f, MAX_DELAYED_FEEDBACK_RAD);
        this.vibrato = Objects.requireNonNull(b.vibrato, "vibrato");
        this.breathNoiseGain = ParamValidation.requireFiniteInRange("breathNoiseGain", b.breathNoiseGain, 0.0f, 0.5f);
        this.algorithmHint = ParamValidation.requireRange("algorithmHint", b.algorithmHint, 0, 32);
    }

    private static int[] computeTopologicalOrder(float[][] matrix) {
        int[] inDegree = new int[MAX_OPERATORS];
        for (int src = 0; src < MAX_OPERATORS; src++) {
            for (int dst = 0; dst < MAX_OPERATORS; dst++) {
                if (matrix[src][dst] > 0.0f) {
                    inDegree[dst]++;
                }
            }
        }
        int[] order = new int[MAX_OPERATORS];
        int head = 0;
        int tail = 0;
        for (int i = 0; i < MAX_OPERATORS; i++) {
            if (inDegree[i] == 0) {
                order[tail++] = i;
            }
        }
        while (head < tail) {
            int u = order[head++];
            for (int v = 0; v < MAX_OPERATORS; v++) {
                if (matrix[u][v] > 0.0f) {
                    inDegree[v]--;
                    if (inDegree[v] == 0) {
                        order[tail++] = v;
                    }
                }
            }
        }
        if (tail != MAX_OPERATORS) {
            throw new IllegalArgumentException("FM modulation matrix contains a cycle; DAG topology required");
        }
        return order;
    }

    public static Builder builder() {
        return new Builder();
    }

    public FmOperatorDef operator(int index) {
        return operators[index];
    }

    public float modDepthRad(int src, int dst) {
        return modMatrixRad[src][dst];
    }

    public float carrierGain(int opIndex) {
        return carrierGains[opIndex];
    }

    public int evalOrderAt(int step) {
        return evalOrder[step];
    }

    public int[] activeEvalOrderRef() {
        return activeEvalOrder;
    }

    public int[] modSrcOpsRef(int dstOp) {
        return modSrcOps[dstOp];
    }

    public float[] modSrcDepthsRef(int dstOp) {
        return modSrcDepths[dstOp];
    }

    public int[] evalOrderCopy() {
        return Arrays.copyOf(evalOrder, MAX_OPERATORS);
    }

    public int feedbackSrcOp() {
        return feedbackSrcOp;
    }

    public int feedbackDstOp() {
        return feedbackDstOp;
    }

    public float delayedFeedbackRad() {
        return delayedFeedbackRad;
    }

    public LfoParams vibrato() {
        return vibrato;
    }

    public float breathNoiseGain() {
        return breathNoiseGain;
    }

    public int algorithmHint() {
        return algorithmHint;
    }

    public static final class Builder {
        private final FmOperatorDef[] operators = new FmOperatorDef[MAX_OPERATORS];
        private final float[][] modMatrixRad = new float[MAX_OPERATORS][MAX_OPERATORS];
        private final float[] carrierGains = new float[MAX_OPERATORS];
        private int feedbackSrcOp = -1;
        private int feedbackDstOp = -1;
        private float delayedFeedbackRad = 0.0f;
        private LfoParams vibrato = LfoParams.OFF;
        private float breathNoiseGain = 0.0f;
        private int algorithmHint = 0;

        public Builder() {
            Arrays.fill(operators, FmOperatorDef.DISABLED);
        }

        public Builder operator(int opIndex0Based, FmOperatorDef op) {
            ParamValidation.requireRange("opIndex", opIndex0Based, 0, MAX_OPERATORS - 1);
            this.operators[opIndex0Based] = Objects.requireNonNull(op, "op");
            return this;
        }

        public Builder carrier(int opIndex0Based, float gain) {
            ParamValidation.requireRange("opIndex", opIndex0Based, 0, MAX_OPERATORS - 1);
            this.carrierGains[opIndex0Based] = gain;
            return this;
        }

        public Builder connect(int srcOp0Based, int dstOp0Based, float modIndexRad) {
            ParamValidation.requireRange("srcOp", srcOp0Based, 0, MAX_OPERATORS - 1);
            ParamValidation.requireRange("dstOp", dstOp0Based, 0, MAX_OPERATORS - 1);
            this.modMatrixRad[srcOp0Based][dstOp0Based] = modIndexRad;
            return this;
        }

        public Builder delayedFeedback(int srcOp0Based, int dstOp0Based, float feedbackRad) {
            this.feedbackSrcOp = srcOp0Based;
            this.feedbackDstOp = dstOp0Based;
            this.delayedFeedbackRad = feedbackRad;
            return this;
        }

        public Builder vibrato(LfoParams vibrato) {
            this.vibrato = vibrato;
            return this;
        }

        public Builder breathNoiseGain(float breathNoiseGain) {
            this.breathNoiseGain = breathNoiseGain;
            return this;
        }

        public Builder algorithmHint(int algorithmHint) {
            this.algorithmHint = algorithmHint;
            return this;
        }

        public FmPatchDef build() {
            return new FmPatchDef(this);
        }
    }
}
