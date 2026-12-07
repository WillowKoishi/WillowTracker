package willow.music.tracker.core.instrument;

import java.util.Arrays;

/**
 * Immutable 4-stage Rate/Level envelope definition capable of representing both
 * standard ADSR and authentic DX7 4-stage Rate/Level envelopes without flattening DX7 into ADSR.
 *
 * <p>Stage semantics (0-indexed):
 * <ul>
 *   <li>Starts at {@code initialLevel} (DX7 L4, usually 0.0).</li>
 *   <li>Stage 0: ramps to {@code levels[0]} (DX7 L1 / ADSR peak 1.0) over {@code timesMs[0]}.</li>
 *   <li>Stage 1: ramps to {@code levels[1]} (DX7 L2 / ADSR sustain) over {@code timesMs[1]}.</li>
 *   <li>Stage 2: ramps to {@code levels[2]} (DX7 L3 / sustain hold) over {@code timesMs[2]}, then holds while gate is on.</li>
 *   <li>Stage 3 (Release): on note-off, ramps to {@code levels[3]} (DX7 L4, usually 0.0) over {@code timesMs[3]}.</li>
 * </ul>
 */
public final class MultiStageEnvelopeParams {

    public static final int STAGE_COUNT = 4;
    public static final float MAX_STAGE_TIME_MS = 60_000.0f;

    private final float initialLevel;
    private final float[] timesMs;
    private final float[] levels;
    private final boolean[] exponential;

    public MultiStageEnvelopeParams(
            float initialLevel,
            float[] timesMs,
            float[] levels,
            boolean[] exponential) {
        this.initialLevel = ParamValidation.requireFiniteInRange("initialLevel", initialLevel, 0.0f, 1.0f);
        if (timesMs == null || timesMs.length != STAGE_COUNT
                || levels == null || levels.length != STAGE_COUNT
                || exponential == null || exponential.length != STAGE_COUNT) {
            throw new IllegalArgumentException("All envelope arrays must have length " + STAGE_COUNT);
        }
        this.timesMs = new float[STAGE_COUNT];
        this.levels = new float[STAGE_COUNT];
        this.exponential = new boolean[STAGE_COUNT];
        for (int i = 0; i < STAGE_COUNT; i++) {
            this.timesMs[i] = ParamValidation.requireFiniteInRange("timesMs[" + i + "]", timesMs[i], 0.0f, MAX_STAGE_TIME_MS);
            this.levels[i] = ParamValidation.requireFiniteInRange("levels[" + i + "]", levels[i], 0.0f, 1.0f);
            this.exponential[i] = exponential[i];
        }
    }

    public static MultiStageEnvelopeParams fromAdsr(AdsrParams adsr) {
        return new MultiStageEnvelopeParams(
                0.0f,
                new float[]{adsr.attackMs(), adsr.decayMs(), 0.0f, adsr.releaseMs()},
                new float[]{1.0f, adsr.sustainLevel(), adsr.sustainLevel(), 0.0f},
                new boolean[]{false, true, false, true}
        );
    }

    public static MultiStageEnvelopeParams fromAdsr(float attackMs, float decayMs, float sustain, float releaseMs) {
        return fromAdsr(AdsrParams.of(attackMs, decayMs, sustain, releaseMs));
    }

    public static MultiStageEnvelopeParams dx7Stages(
            float t1Ms, float l1,
            float t2Ms, float l2,
            float t3Ms, float l3,
            float t4Ms, float l4) {
        return new MultiStageEnvelopeParams(
                l4,
                new float[]{t1Ms, t2Ms, t3Ms, t4Ms},
                new float[]{l1, l2, l3, l4},
                new boolean[]{false, true, true, true}
        );
    }

    public float initialLevel() {
        return initialLevel;
    }

    public float timeMs(int stage) {
        return timesMs[stage];
    }

    public float level(int stage) {
        return levels[stage];
    }

    public boolean isExponential(int stage) {
        return exponential[stage];
    }

    public float[] timesMsCopy() {
        return Arrays.copyOf(timesMs, STAGE_COUNT);
    }

    public float[] levelsCopy() {
        return Arrays.copyOf(levels, STAGE_COUNT);
    }
}
