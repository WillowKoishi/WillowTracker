package willow.music.tracker.core.synth;

import willow.music.tracker.core.instrument.FmOperatorDef;
import willow.music.tracker.core.instrument.FmPatchDef;
import willow.music.tracker.core.instrument.ParamValidation;

/**
 * Pre-allocated per-voice runtime state for the 6-Operator PM/FM synthesis engine.
 *
 * <p>Evaluates operators in precomputed topological DAG order with 2-sample averaged delayed
 * feedback (suppressing Nyquist hunting), independent 4-stage envelopes, keyboard scaling,
 * velocity response, delayed vibrato LFO, and optional subtle breath noise.
 */
public final class FmVoiceState {

    private static final int N = FmPatchDef.MAX_OPERATORS;
    private static final double TWO_PI = Oscillators.TWO_PI;

    private final double[] phases = new double[N];
    private final float[] currentOut = new float[N];
    private final float[] prevOut1 = new float[N];
    private final float[] prevOut2 = new float[N];
    private final MultiStageEnvelope[] opEnvs = new MultiStageEnvelope[N];
    private final float[] opVelScale = new float[N];
    private final float[] opKeyLevelScale = new float[N];
    private final double[] opDetuneFactor = new double[N];

    private final Lfo vibratoLfo = new Lfo();
    private float breathHpPrevIn;
    private float breathHpPrevOut;
    private float breathLpState;

    public FmVoiceState() {
        for (int i = 0; i < N; i++) {
            opEnvs[i] = new MultiStageEnvelope();
        }
    }

    public void reset() {
        for (int i = 0; i < N; i++) {
            phases[i] = 0.0;
            currentOut[i] = 0.0f;
            prevOut1[i] = 0.0f;
            prevOut2[i] = 0.0f;
            opEnvs[i].reset();
            opVelScale[i] = 1.0f;
            opKeyLevelScale[i] = 1.0f;
            opDetuneFactor[i] = 1.0;
        }
        vibratoLfo.reset();
        breathHpPrevIn = 0.0f;
        breathHpPrevOut = 0.0f;
        breathLpState = 0.0f;
    }

    public void trigger(
            FmPatchDef patch,
            int midiNote,
            float velocity,
            int sampleRate,
            boolean resetPhasesAndEnvelopes) {

        if (resetPhasesAndEnvelopes) {
            for (int i = 0; i < N; i++) {
                phases[i] = 0.0;
                currentOut[i] = 0.0f;
                prevOut1[i] = 0.0f;
                prevOut2[i] = 0.0f;
            }
            breathHpPrevIn = 0.0f;
            breathHpPrevOut = 0.0f;
            breathLpState = 0.0f;
            vibratoLfo.trigger(patch.vibrato(), sampleRate);
        }

        for (int i = 0; i < N; i++) {
            FmOperatorDef op = patch.operator(i);
            if (!op.enabled()) {
                opEnvs[i].reset();
                continue;
            }

            // Velocity sensitivity: 0 -> fixed 1.0, 1 -> proportional to velocity
            float vs = op.velocitySensitivity();
            opVelScale[i] = (1.0f - vs) + vs * velocity;

            // Keyboard level scaling around break key
            double octDiff = (midiNote - op.keyLevelBreakMidi()) / 12.0;
            float slopeDb = octDiff < 0.0 ? op.keyLevelLeftDbPerOct() : op.keyLevelRightDbPerOct();
            double dbDelta = Math.abs(octDiff) * slopeDb;
            double levelScale = Math.pow(10.0, dbDelta / 20.0);
            opKeyLevelScale[i] = (float) Math.max(0.05, Math.min(4.0, levelScale));

            // Keyboard rate scaling: higher pitches run slightly faster envelopes
            double rateOct = Math.max(0.0, (midiNote - 36) / 48.0);
            float rateScale = 1.0f + (float) (op.keyRateScaling() * rateOct * 1.5);

            opDetuneFactor[i] = op.detuneCents() == 0.0f
                    ? 1.0
                    : Math.pow(2.0, op.detuneCents() / 1200.0);

            if (resetPhasesAndEnvelopes || !opEnvs[i].isActive() || opEnvs[i].isReleasing()) {
                opEnvs[i].trigger(op.envelope(), sampleRate, rateScale, resetPhasesAndEnvelopes);
            }
        }
    }

    public void release() {
        for (int i = 0; i < N; i++) {
            opEnvs[i].release();
        }
    }

    public void advanceSilent(long frames, FmPatchDef patch, double baseFreqHz, int sampleRate) {
        final double invSr = 1.0 / Math.max(1, sampleRate);
        for (int i = 0; i < N; i++) {
            opEnvs[i].advanceSilent(frames);
            FmOperatorDef op = patch.operator(i);
            if (op.enabled()) {
                double opFreqHz = op.fixedFrequency()
                        ? op.fixedFrequencyHz()
                        : (baseFreqHz * op.frequencyRatio() * opDetuneFactor[i]);
                double dt = Math.min(0.49, opFreqHz * invSr);
                double nextPh = phases[i] + dt * frames;
                phases[i] = nextPh - Math.floor(nextPh);
            }
        }
        vibratoLfo.advanceSilent(frames);
    }

    /**
     * Returns true if any enabled carrier operator envelope is still active.
     */
    public boolean isAnyCarrierActive(FmPatchDef patch) {
        for (int i = 0; i < N; i++) {
            if (patch.carrierGain(i) > 0.0f && patch.operator(i).enabled() && opEnvs[i].isActive()) {
                return true;
            }
        }
        return false;
    }

    public boolean areAllCarriersReleasing(FmPatchDef patch) {
        boolean found = false;
        for (int i = 0; i < N; i++) {
            if (patch.carrierGain(i) > 0.0f && patch.operator(i).enabled() && opEnvs[i].isActive()) {
                found = true;
                if (!opEnvs[i].isReleasing()) {
                    return false;
                }
            }
        }
        return found;
    }

    public float currentCarrierEnergy(FmPatchDef patch) {
        float energy = 0.0f;
        for (int i = 0; i < N; i++) {
            float cg = patch.carrierGain(i);
            if (cg > 0.0f && patch.operator(i).enabled()) {
                energy += opEnvs[i].currentLevel() * cg * patch.operator(i).outputLevel();
            }
        }
        return energy;
    }

    public float nextSample(FmPatchDef patch, double baseFreqHz, int sampleRate, DeterministicRng rng) {
        final double invSr = 1.0 / sampleRate;

        // Delayed pitch vibrato LFO
        float vibCents = vibratoLfo.nextCents();
        double effectiveBaseHz = (vibCents == 0.0f)
                ? baseFreqHz
                : Oscillators.applyCents(baseFreqHz, vibCents);

        final int crossFbSrc = patch.feedbackSrcOp();
        final int crossFbDst = patch.feedbackDstOp();
        final float crossFbRad = patch.delayedFeedbackRad();

        float carrierSum = 0.0f;
        float primaryCarrierEnv = 0.0f;

        // Evaluate enabled operators strictly in precomputed sparse DAG topological order.
        final int[] activeOrder = patch.activeEvalOrderRef();
        for (int step = 0; step < activeOrder.length; step++) {
            int opIdx = activeOrder[step];
            FmOperatorDef op = patch.operator(opIdx);

            float env = opEnvs[opIdx].nextSample();
            if (env <= 0.0f && !opEnvs[opIdx].isActive()) {
                currentOut[opIdx] = 0.0f;
                prevOut2[opIdx] = prevOut1[opIdx];
                prevOut1[opIdx] = 0.0f;
                continue;
            }

            // Sum sparse phase modulation inputs from upstream operators (already computed in this tick)
            double phaseMod = 0.0;
            int[] srcs = patch.modSrcOpsRef(opIdx);
            float[] depths = patch.modSrcDepthsRef(opIdx);
            for (int k = 0; k < srcs.length; k++) {
                phaseMod += currentOut[srcs[k]] * depths[k];
            }

            // Controlled 2-sample averaged delayed self-feedback on operator
            float selfFb = op.feedbackIndexRad();
            if (selfFb > 0.0f) {
                phaseMod += 0.5 * (prevOut1[opIdx] + prevOut2[opIdx]) * selfFb;
            }

            // Controlled 2-sample averaged cross-operator delayed feedback (e.g. DX7 Alg 4/6 or custom)
            if (crossFbDst == opIdx && crossFbSrc >= 0 && crossFbRad > 0.0f) {
                phaseMod += 0.5 * (prevOut1[crossFbSrc] + prevOut2[crossFbSrc]) * crossFbRad;
            }

            double opFreqHz = op.fixedFrequency()
                    ? op.fixedFrequencyHz()
                    : (effectiveBaseHz * op.frequencyRatio() * opDetuneFactor[opIdx]);

            double dt = opFreqHz * invSr;
            if (dt > 0.49) {
                dt = 0.49;
            }

            float amp = env * op.outputLevel() * opVelScale[opIdx] * opKeyLevelScale[opIdx];
            float out = (float) Oscillators.fastSineCycles(phases[opIdx] + phaseMod * Oscillators.INV_TWO_PI) * amp;
            out = ParamValidation.sanitizeSample(out);

            double nextPh = phases[opIdx] + dt;
            if (nextPh >= 1.0) {
                nextPh -= 1.0;
                if (nextPh >= 1.0) nextPh -= Math.floor(nextPh);
            }
            phases[opIdx] = nextPh;

            currentOut[opIdx] = out;

            float cg = patch.carrierGain(opIdx);
            if (cg > 0.0f) {
                carrierSum += out * cg;
                if (env > primaryCarrierEnv) {
                    primaryCarrierEnv = env;
                }
            }
        }

        // Commit delayed feedback history at end of tick
        for (int i = 0; i < N; i++) {
            prevOut2[i] = prevOut1[i];
            prevOut1[i] = currentOut[i];
        }

        // Optional subtle band-shaped breath noise (e.g., for FM Flute)
        float breathGain = patch.breathNoiseGain();
        if (breathGain > 0.0f && primaryCarrierEnv > 0.0f) {
            float rawNoise = rng.nextBipolarFloat();
            // Lightweight 1-pole HP (~1.2 kHz) + 1-pole LP (~4.5 kHz) breath shaper
            float hp = 0.85f * (breathHpPrevOut + rawNoise - breathHpPrevIn);
            breathHpPrevIn = rawNoise;
            breathHpPrevOut = ParamValidation.sanitizeSample(hp);
            breathLpState = ParamValidation.sanitizeSample(breathLpState + 0.35f * (hp - breathLpState));
            carrierSum += breathLpState * breathGain * primaryCarrierEnv;
        }

        return carrierSum;
    }
}
