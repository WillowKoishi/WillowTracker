package willow.music.tracker.core.synth;

import willow.music.tracker.core.instrument.FmOperatorDef;
import willow.music.tracker.core.instrument.FmPatchDef;
import willow.music.tracker.core.instrument.LfoParams;
import willow.music.tracker.core.instrument.ParamValidation;

/**
 * Standard Yamaha DX7 32-algorithm routing table mapped onto WillowTracker's general 6-OP DAG engine
 * plus controlled delayed feedback (ADR-004).
 *
 * <p>All algorithms are numbered 1..32; internal operator indices are 0..5 (OP1=0 .. OP6=5).
 */
public final class Dx7Algorithms {

    public record Routing(
            int algorithmNumber,
            int[][] edges,       // pairs of {srcOp0Based, dstOp0Based}
            int[] carriers,      // 0-based carrier operator indices
            int feedbackSrcOp,   // 0-based delayed feedback source
            int feedbackDstOp) { // 0-based delayed feedback destination
    }

    private static final Routing[] TABLE = new Routing[32];

    static {
        // Helper uses 1-based DX7 operator numbers (1..6) for readability and converts to 0-based.
        reg(1,  edges(6,5, 5,4, 4,3, 2,1),             carriers(1,3),           6, 6);
        reg(2,  edges(6,5, 5,4, 4,3, 2,1),             carriers(1,3),           2, 2);
        reg(3,  edges(6,5, 5,4, 3,2, 2,1),             carriers(1,4),           6, 6);
        reg(4,  edges(6,5, 5,4, 3,2, 2,1),             carriers(1,4),           4, 6);
        reg(5,  edges(6,5, 4,3, 2,1),                  carriers(1,3,5),         6, 6);
        reg(6,  edges(6,5, 4,3, 2,1),                  carriers(1,3,5),         5, 6);
        reg(7,  edges(6,5, 5,3, 4,3, 2,1),             carriers(1,3),           6, 6);
        reg(8,  edges(6,5, 5,3, 4,3, 2,1),             carriers(1,3),           4, 4);
        reg(9,  edges(6,5, 5,3, 4,3, 2,1),             carriers(1,3),           2, 2);
        reg(10, edges(6,4, 5,4, 3,2, 2,1),             carriers(1,4),           3, 3);
        reg(11, edges(6,4, 5,4, 3,2, 2,1),             carriers(1,4),           6, 6);
        reg(12, edges(6,3, 5,3, 4,3, 2,1),             carriers(1,3),           2, 2);
        reg(13, edges(6,3, 5,3, 4,3, 2,1),             carriers(1,3),           6, 6);
        reg(14, edges(6,4, 5,4, 4,3, 2,1),             carriers(1,3),           6, 6);
        reg(15, edges(6,4, 5,4, 4,3, 2,1),             carriers(1,3),           2, 2);
        reg(16, edges(6,5, 5,1, 4,3, 3,1, 2,1),        carriers(1),             6, 6);
        reg(17, edges(6,5, 5,1, 4,3, 3,1, 2,1),        carriers(1),             2, 2);
        reg(18, edges(6,5, 5,4, 4,1, 3,1, 2,1),        carriers(1),             3, 3);
        reg(19, edges(6,5, 6,4, 3,2, 2,1),             carriers(1,4,5),         6, 6);
        reg(20, edges(6,4, 5,4, 3,2, 3,1),             carriers(1,2,4),         3, 3);
        reg(21, edges(6,5, 6,4, 3,2, 3,1),             carriers(1,2,4,5),       3, 3);
        reg(22, edges(6,5, 6,4, 6,3, 2,1),             carriers(1,3,4,5),       6, 6);
        reg(23, edges(6,5, 6,4, 3,2),                  carriers(1,2,4,5),       6, 6);
        reg(24, edges(6,5, 6,4, 6,3),                  carriers(1,2,3,4,5),     6, 6);
        reg(25, edges(6,5, 6,4),                       carriers(1,2,3,4,5),     6, 6);
        reg(26, edges(6,4, 5,4, 3,2),                  carriers(1,2,4),         6, 6);
        reg(27, edges(6,4, 5,4, 3,2),                  carriers(1,2,4),         3, 3);
        reg(28, edges(5,4, 4,3, 2,1),                  carriers(1,3,6),         5, 5);
        reg(29, edges(6,5, 4,3),                       carriers(1,2,3,5),       6, 6);
        reg(30, edges(5,4, 4,3),                       carriers(1,2,3,6),       5, 5);
        reg(31, edges(6,5),                            carriers(1,2,3,4,5),     6, 6);
        reg(32, edges(),                               carriers(1,2,3,4,5,6),   6, 6);
    }

    private Dx7Algorithms() {
    }

    public static Routing get(int algorithmNumber1Based) {
        ParamValidation.requireRange("algorithmNumber", algorithmNumber1Based, 1, 32);
        return TABLE[algorithmNumber1Based - 1];
    }

    /**
     * Builds an {@link FmPatchDef} using the specified DX7 algorithm (1..32), 6 operator definitions,
     * delayed feedback depth in radians, and optional vibrato LFO.
     *
     * <p>For modulator edges {@code src -> dst}, the modulation index defaults to {@code 1.0 rad}
     * scaled dynamically by {@code operators[src].outputLevel()} so each modulator's output level
     * directly represents its peak modulation index in radians.
     */
    public static FmPatchDef buildPatch(
            int algorithmNumber1Based,
            FmOperatorDef[] operators,
            float feedbackRad,
            LfoParams vibrato) {
        if (operators == null || operators.length != FmPatchDef.MAX_OPERATORS) {
            throw new IllegalArgumentException("Exactly 6 operators required");
        }
        Routing routing = get(algorithmNumber1Based);
        FmPatchDef.Builder builder = FmPatchDef.builder()
                .algorithmHint(algorithmNumber1Based)
                .vibrato(vibrato != null ? vibrato : LfoParams.OFF);

        for (int i = 0; i < FmPatchDef.MAX_OPERATORS; i++) {
            builder.operator(i, operators[i]);
        }
        for (int[] edge : routing.edges()) {
            builder.connect(edge[0], edge[1], 1.0f);
        }
        // Normalize parallel carrier sum smoothly by 1/sqrt(numCarriers) to prevent excessive gain stacking.
        float carrierNorm = (float) (1.0 / Math.sqrt(routing.carriers().length));
        for (int c : routing.carriers()) {
            builder.carrier(c, carrierNorm);
        }
        if (feedbackRad > 0.0f) {
            builder.delayedFeedback(routing.feedbackSrcOp(), routing.feedbackDstOp(), feedbackRad);
        }
        return builder.build();
    }

    private static void reg(int alg, int[][] edges, int[] carriers, int fbSrc1, int fbDst1) {
        TABLE[alg - 1] = new Routing(alg, edges, carriers, fbSrc1 - 1, fbDst1 - 1);
    }

    private static int[][] edges(int... pairs1Based) {
        int count = pairs1Based.length / 2;
        int[][] result = new int[count][2];
        for (int i = 0; i < count; i++) {
            result[i][0] = pairs1Based[i * 2] - 1;
            result[i][1] = pairs1Based[i * 2 + 1] - 1;
        }
        return result;
    }

    private static int[] carriers(int... ops1Based) {
        int[] result = new int[ops1Based.length];
        for (int i = 0; i < ops1Based.length; i++) {
            result[i] = ops1Based[i] - 1;
        }
        return result;
    }
}
