package willow.music.tracker.core.voice;

import willow.music.tracker.core.instrument.FmPatchDef;
import willow.music.tracker.core.instrument.InstrumentDef;
import willow.music.tracker.core.instrument.ParamValidation;
import willow.music.tracker.core.instrument.SamplerPatchDef;
import willow.music.tracker.core.instrument.SubtractivePatchDef;
import willow.music.tracker.core.instrument.SynthType;
import willow.music.tracker.core.instrument.Waveform;
import willow.music.tracker.core.synth.AdsrEnvelope;
import willow.music.tracker.core.synth.DeterministicRng;
import willow.music.tracker.core.synth.Fc14VoiceState;
import willow.music.tracker.core.synth.FmVoiceState;
import willow.music.tracker.core.synth.Oscillators;
import willow.music.tracker.core.synth.SamplerVoiceState;
import willow.music.tracker.core.synth.SubtractiveVoiceState;

/**
 * Pre-allocated mutable audio-thread voice slot supporting anti-aliased foundation waveforms,
 * ADSR amplitude envelope, portamento pitch glide, exponential pitch sweep, choke fade,
 * and anti-click steal residual smoothing.
 */
public final class Voice {

    private static final float CHOKE_FADE_MS = 3.0f;
    private static final float DECLICK_FADE_MS = 3.0f;

    private final AdsrEnvelope ampEnv = new AdsrEnvelope();
    private final FmVoiceState fmState = new FmVoiceState();
    private final SubtractiveVoiceState subState = new SubtractiveVoiceState();
    private final SamplerVoiceState samplerState = new SamplerVoiceState();
    private final Fc14VoiceState fc14State = new Fc14VoiceState();
    private final DeterministicRng noiseRng = new DeterministicRng(1L);

    private boolean active;
    private int trackIndex;
    private int busIndex;
    private int noteId;
    private int midiNote;
    private float velocity;
    private int chokeGroup;
    private long ageOrder;

    private InstrumentDef instrument;
    private double phase;
    private double currentFreqHz;
    private double targetFreqHz;
    private double portamentoCoeff;

    private boolean pitchSweepActive;
    private double pitchSweepFreqHz;
    private double pitchSweepTargetHz;
    private double pitchSweepCoeff;

    private boolean choking;
    private float chokeGain;
    private float chokeStep;

    private float lastOutputSample;
    private float declickResidual;
    private float declickStep;
    private int declickRemaining;

    public void reset() {
        this.active = false;
        this.choking = false;
        this.chokeGain = 1.0f;
        this.chokeStep = 0.0f;
        this.lastOutputSample = 0.0f;
        this.declickResidual = 0.0f;
        this.declickStep = 0.0f;
        this.declickRemaining = 0;
        this.phase = 0.0;
        this.ampEnv.reset();
        this.fmState.reset();
        this.subState.reset();
        this.samplerState.reset();
        this.instrument = null;
    }

    public void triggerNew(
            int trackIndex,
            int busIndex,
            InstrumentDef instrument,
            int noteId,
            int midiNote,
            float velocity,
            long ageOrder,
            long rngSeed,
            int sampleRate,
            boolean stolen) {

        if (stolen && this.active) {
            int declickSamples = Math.max(1, Math.round(sampleRate * (DECLICK_FADE_MS * 0.001f)));
            this.declickResidual = this.lastOutputSample;
            this.declickStep = this.declickResidual / declickSamples;
            this.declickRemaining = declickSamples;
        } else {
            this.declickResidual = 0.0f;
            this.declickStep = 0.0f;
            this.declickRemaining = 0;
        }

        this.active = true;
        this.trackIndex = trackIndex;
        this.busIndex = busIndex;
        this.instrument = instrument;
        this.noteId = noteId;
        this.midiNote = midiNote;
        this.velocity = velocity;
        this.chokeGroup = instrument.chokeGroup();
        this.ageOrder = ageOrder;

        this.choking = false;
        this.chokeGain = 1.0f;
        this.chokeStep = 0.0f;

        this.phase = 0.0;
        this.noiseRng.reseed(rngSeed);

        double freq = computeTargetFreqHz(instrument, midiNote);
        this.currentFreqHz = freq;
        this.targetFreqHz = freq;
        this.portamentoCoeff = 0.0;

        configurePitchSweep(instrument, sampleRate);
        switch (instrument.synthType()) {
            case FM -> this.fmState.trigger(instrument.fmPatch(), midiNote, velocity, sampleRate, true);
            case SUBTRACTIVE -> this.subState.trigger(instrument.subtractivePatch(), midiNote, sampleRate, true);
            case SAMPLER -> this.samplerState.trigger(
                    instrument.samplerPatch(), midiNote, instrument.octaveShift(), instrument.detuneCents(), sampleRate);
            case FC14 -> triggerFc14(sampleRate);
            case BASIC -> this.ampEnv.trigger(instrument.ampEnvelope(), sampleRate, true);
        }
    }

    /**
     * Updates an already-active voice for MONO or LEGATO retrigger/glide on the same track.
     */
    public void retargetMono(
            InstrumentDef instrument,
            int noteId,
            int midiNote,
            float velocity,
            long ageOrder,
            int sampleRate,
            boolean retriggerEnvelope) {

        this.instrument = instrument;
        this.noteId = noteId;
        this.midiNote = midiNote;
        this.velocity = velocity;
        this.chokeGroup = instrument.chokeGroup();
        this.ageOrder = ageOrder;
        this.choking = false;
        this.chokeGain = 1.0f;
        this.chokeStep = 0.0f;

        this.targetFreqHz = computeTargetFreqHz(instrument, midiNote);
        if (instrument.portamentoMs() <= 0.0f) {
            this.currentFreqHz = this.targetFreqHz;
            this.portamentoCoeff = 0.0;
        } else {
            double glideSamples = (instrument.portamentoMs() * 0.001) * sampleRate;
            this.portamentoCoeff = Math.exp(-5.0 / Math.max(1.0, glideSamples));
        }

        configurePitchSweep(instrument, sampleRate);
        switch (instrument.synthType()) {
            case FM -> this.fmState.trigger(instrument.fmPatch(), midiNote, velocity, sampleRate, retriggerEnvelope);
            case SUBTRACTIVE -> this.subState.trigger(instrument.subtractivePatch(), midiNote, sampleRate, retriggerEnvelope);
            case SAMPLER -> this.samplerState.trigger(
                    instrument.samplerPatch(), midiNote, instrument.octaveShift(), instrument.detuneCents(), sampleRate);
            case FC14 -> triggerFc14(sampleRate);
            case BASIC -> {
                if (retriggerEnvelope || this.ampEnv.isReleasing() || !this.ampEnv.isActive()) {
                    this.ampEnv.trigger(instrument.ampEnvelope(), sampleRate, false);
                }
            }
        }
    }

    private void triggerFc14(int sampleRate) {
        fc14State.trigger(instrument.fc14Patch(), midiNote, instrument.octaveShift(), instrument.detuneCents(), sampleRate);
    }

    public void setFc14PitchChanges(Fc14VoiceState.PitchChange[] changes) {
        fc14State.pitchChanges(changes);
    }

    private void configurePitchSweep(InstrumentDef inst, int sampleRate) {
        if (inst.pitchSweepEnabled()) {
            this.pitchSweepActive = true;
            this.pitchSweepFreqHz = inst.pitchSweepStartHz();
            this.pitchSweepTargetHz = inst.pitchSweepEndHz();
            double sweepSamples = (inst.pitchSweepDecayMs() * 0.001) * sampleRate;
            this.pitchSweepCoeff = Math.exp(-5.0 / Math.max(1.0, sweepSamples));
        } else {
            this.pitchSweepActive = false;
        }
    }

    private static double computeTargetFreqHz(InstrumentDef inst, int midiNote) {
        double shiftedNote = midiNote + inst.octaveShift() * 12.0;
        double baseHz = Oscillators.midiNoteToHz(shiftedNote);
        return Oscillators.applyCents(baseHz, inst.detuneCents());
    }

    public void release() {
        if (active && instrument != null) {
            switch (instrument.synthType()) {
                case FM -> fmState.release();
                case SUBTRACTIVE -> subState.release();
                case SAMPLER -> samplerState.release();
                case FC14 -> active = false;
                case BASIC -> ampEnv.release();
            }
        }
    }

    public void choke(int sampleRate) {
        if (active && !choking) {
            this.choking = true;
            int chokeSamples = Math.max(1, Math.round(sampleRate * (CHOKE_FADE_MS * 0.001f)));
            this.chokeStep = this.chokeGain / chokeSamples;
        }
    }

    public void advanceSilent(long frames, int sampleRate) {
        if (!active || instrument == null) {
            return;
        }
        switch (instrument.synthType()) {
            case FM -> {
                fmState.advanceSilent(frames, instrument.fmPatch(), currentFreqHz, sampleRate);
                if (!fmState.isAnyCarrierActive(instrument.fmPatch())) {
                    active = false;
                }
            }
            case SUBTRACTIVE -> {
                subState.advanceSilent(frames, instrument.subtractivePatch(), currentFreqHz, sampleRate);
                if (!subState.isActive()) {
                    active = false;
                }
            }
            case SAMPLER -> {
                samplerState.advanceSilent(frames, instrument.samplerPatch());
                if (!samplerState.isActive()) {
                    active = false;
                }
            }
            case FC14 -> fc14State.advanceSilent(frames);
            case BASIC -> {
                ampEnv.advanceSilent(frames);
                double dt = Math.min(0.49, currentFreqHz / Math.max(1, sampleRate));
                double nextPh = phase + dt * frames;
                phase = nextPh - Math.floor(nextPh);
                if (!ampEnv.isActive()) {
                    active = false;
                }
            }
        }
    }

    /**
     * Renders {@code frames} samples and accumulates into {@code busLeft/busRight[offset..offset+frames)}.
     */
    public void renderAdd(
            float[] busLeft,
            float[] busRight,
            int offset,
            int frames,
            float trackLeftGain,
            float trackRightGain,
            int sampleRate) {
        renderAdd(busLeft, busRight, offset, frames, trackLeftGain, trackRightGain, 0.0f, sampleRate);
    }

    /**
     * Renders {@code frames} samples and accumulates into {@code busLeft/busRight[offset..offset+frames)}.
     *
     * @param trackFilterCutoffOverrideHz if {@code > 0}, overrides per-voice base filter cutoff (for live automation).
     */
    public void renderAdd(
            float[] busLeft,
            float[] busRight,
            int offset,
            int frames,
            float trackLeftGain,
            float trackRightGain,
            float trackFilterCutoffOverrideHz,
            int sampleRate) {
        renderAdd(busLeft, busRight, null, offset, frames, trackLeftGain, trackRightGain,
                trackFilterCutoffOverrideHz, sampleRate);
    }

    /**
     * Renders {@code frames} samples and accumulates into {@code busLeft/busRight[offset..offset+frames)}
     * and optionally into a pre-allocated mono per-track oscilloscope tap {@code trackMonoOut}.
     */
    public void renderAdd(
            float[] busLeft,
            float[] busRight,
            float[] trackMonoOut,
            int offset,
            int frames,
            float trackLeftGain,
            float trackRightGain,
            float trackFilterCutoffOverrideHz,
            int sampleRate) {

        if (!active) {
            return;
        }

        final InstrumentDef inst = this.instrument;
        switch (inst.synthType()) {
            case FM -> {
                renderFmAdd(inst, busLeft, busRight, trackMonoOut, offset, frames, trackLeftGain, trackRightGain, sampleRate);
                return;
            }
            case SUBTRACTIVE -> {
                renderSubtractiveAdd(
                        inst, busLeft, busRight, trackMonoOut, offset, frames,
                        trackLeftGain, trackRightGain, trackFilterCutoffOverrideHz, sampleRate);
                return;
            }
            case SAMPLER -> {
                renderSamplerAdd(
                        inst, busLeft, busRight, trackMonoOut, offset, frames,
                        trackLeftGain, trackRightGain, trackFilterCutoffOverrideHz, sampleRate);
                return;
            }
            case FC14 -> {
                renderFc14Add(busLeft, busRight, trackMonoOut, offset, frames, trackLeftGain, trackRightGain);
                return;
            }
            case BASIC -> {
                // Fall through to M1 basic oscillator loop below
            }
        }

        final Waveform waveform = inst.waveform();
        final double duty = inst.pulseDuty();
        final float baseGain = inst.gain() * this.velocity;
        final double invSampleRate = 1.0 / sampleRate;

        for (int i = 0; i < frames; i++) {
            float env = ampEnv.nextSample();
            if (!ampEnv.isActive() && declickRemaining == 0) {
                active = false;
                lastOutputSample = 0.0f;
                return;
            }

            // Portamento glide (exponential approach toward target frequency)
            if (portamentoCoeff > 0.0 && Math.abs(currentFreqHz - targetFreqHz) > 1.0e-4) {
                currentFreqHz = targetFreqHz + (currentFreqHz - targetFreqHz) * portamentoCoeff;
            } else {
                currentFreqHz = targetFreqHz;
            }

            double freq = currentFreqHz;
            if (pitchSweepActive) {
                freq = pitchSweepFreqHz;
                pitchSweepFreqHz = pitchSweepTargetHz + (pitchSweepFreqHz - pitchSweepTargetHz) * pitchSweepCoeff;
            }

            double dt = freq * invSampleRate;
            if (dt > 0.49) {
                dt = 0.49;
            }

            double oscSample = switch (waveform) {
                case SINE -> Oscillators.sine(phase);
                case TRIANGLE -> Oscillators.triangle(phase);
                case SAW -> Oscillators.polyBlepSaw(phase, dt);
                case PULSE -> Oscillators.polyBlepPulse(phase, dt, duty);
                case NOISE -> noiseRng.nextBipolarFloat();
            };

            phase += dt;
            if (phase >= 1.0) {
                phase -= Math.floor(phase);
            }

            float sample = (float) oscSample * env * baseGain;

            if (choking) {
                sample *= chokeGain;
                chokeGain -= chokeStep;
                if (chokeGain <= 0.0f) {
                    chokeGain = 0.0f;
                    active = false;
                    lastOutputSample = 0.0f;
                    return;
                }
            }

            if (declickRemaining > 0) {
                sample += declickResidual;
                declickResidual -= declickStep;
                declickRemaining--;
                if (declickRemaining == 0) {
                    declickResidual = 0.0f;
                }
            }

            sample = ParamValidation.sanitizeSample(sample);
            lastOutputSample = sample;

            int idx = offset + i;
            float lOut = sample * trackLeftGain;
            float rOut = sample * trackRightGain;
            busLeft[idx] += lOut;
            busRight[idx] += rOut;
            if (trackMonoOut != null) {
                trackMonoOut[idx] += 0.5f * (lOut + rOut);
            }
        }
    }

    private void renderFmAdd(
            InstrumentDef inst,
            float[] busLeft,
            float[] busRight,
            float[] trackMonoOut,
            int offset,
            int frames,
            float trackLeftGain,
            float trackRightGain,
            int sampleRate) {

        final FmPatchDef patch = inst.fmPatch();
        final float instGain = inst.gain();

        for (int i = 0; i < frames; i++) {
            if (!fmState.isAnyCarrierActive(patch) && declickRemaining == 0) {
                active = false;
                lastOutputSample = 0.0f;
                return;
            }

            if (portamentoCoeff > 0.0 && Math.abs(currentFreqHz - targetFreqHz) > 1.0e-4) {
                currentFreqHz = targetFreqHz + (currentFreqHz - targetFreqHz) * portamentoCoeff;
            } else {
                currentFreqHz = targetFreqHz;
            }

            float sample = fmState.nextSample(patch, currentFreqHz, sampleRate, noiseRng) * instGain;

            if (choking) {
                sample *= chokeGain;
                chokeGain -= chokeStep;
                if (chokeGain <= 0.0f) {
                    chokeGain = 0.0f;
                    active = false;
                    lastOutputSample = 0.0f;
                    return;
                }
            }

            if (declickRemaining > 0) {
                sample += declickResidual;
                declickResidual -= declickStep;
                declickRemaining--;
                if (declickRemaining == 0) {
                    declickResidual = 0.0f;
                }
            }

            sample = ParamValidation.sanitizeSample(sample);
            lastOutputSample = sample;

            int idx = offset + i;
            float lOut = sample * trackLeftGain;
            float rOut = sample * trackRightGain;
            busLeft[idx] += lOut;
            busRight[idx] += rOut;
            if (trackMonoOut != null) {
                trackMonoOut[idx] += 0.5f * (lOut + rOut);
            }
        }
    }

    private void renderSubtractiveAdd(
            InstrumentDef inst,
            float[] busLeft,
            float[] busRight,
            float[] trackMonoOut,
            int offset,
            int frames,
            float trackLeftGain,
            float trackRightGain,
            float cutoffOverrideHz,
            int sampleRate) {

        final SubtractivePatchDef patch = inst.subtractivePatch();
        final float instGain = inst.gain();

        for (int i = 0; i < frames; i++) {
            if (!subState.isActive() && declickRemaining == 0) {
                active = false;
                lastOutputSample = 0.0f;
                return;
            }

            if (portamentoCoeff > 0.0 && Math.abs(currentFreqHz - targetFreqHz) > 1.0e-4) {
                currentFreqHz = targetFreqHz + (currentFreqHz - targetFreqHz) * portamentoCoeff;
            } else {
                currentFreqHz = targetFreqHz;
            }

            float sample = subState.nextSample(patch, currentFreqHz, velocity, cutoffOverrideHz, sampleRate, noiseRng) * instGain;

            if (choking) {
                sample *= chokeGain;
                chokeGain -= chokeStep;
                if (chokeGain <= 0.0f) {
                    chokeGain = 0.0f;
                    active = false;
                    lastOutputSample = 0.0f;
                    return;
                }
            }

            if (declickRemaining > 0) {
                sample += declickResidual;
                declickResidual -= declickStep;
                declickRemaining--;
                if (declickRemaining == 0) {
                    declickResidual = 0.0f;
                }
            }

            sample = ParamValidation.sanitizeSample(sample);
            lastOutputSample = sample;

            int idx = offset + i;
            float lOut = sample * trackLeftGain;
            float rOut = sample * trackRightGain;
            busLeft[idx] += lOut;
            busRight[idx] += rOut;
            if (trackMonoOut != null) {
                trackMonoOut[idx] += 0.5f * (lOut + rOut);
            }
        }
    }

    private void renderSamplerAdd(
            InstrumentDef inst,
            float[] busLeft,
            float[] busRight,
            float[] trackMonoOut,
            int offset,
            int frames,
            float trackLeftGain,
            float trackRightGain,
            float cutoffOverrideHz,
            int sampleRate) {

        final SamplerPatchDef patch = inst.samplerPatch();
        final float instGain = inst.gain();

        for (int i = 0; i < frames; i++) {
            boolean alive = samplerState.nextStereoSample(patch, velocity, cutoffOverrideHz, sampleRate);
            if (!alive && declickRemaining == 0) {
                active = false;
                lastOutputSample = 0.0f;
                return;
            }

            float l = samplerState.lastLeft() * instGain;
            float r = samplerState.lastRight() * instGain;

            if (choking) {
                l *= chokeGain;
                r *= chokeGain;
                chokeGain -= chokeStep;
                if (chokeGain <= 0.0f) {
                    chokeGain = 0.0f;
                    active = false;
                    lastOutputSample = 0.0f;
                    return;
                }
            }

            if (declickRemaining > 0) {
                l += declickResidual;
                r += declickResidual;
                declickResidual -= declickStep;
                declickRemaining--;
                if (declickRemaining == 0) {
                    declickResidual = 0.0f;
                }
            }

            l = ParamValidation.sanitizeSample(l);
            r = ParamValidation.sanitizeSample(r);
            lastOutputSample = 0.5f * (l + r);

            int idx = offset + i;
            float lOut = l * trackLeftGain;
            float rOut = r * trackRightGain;
            busLeft[idx] += lOut;
            busRight[idx] += rOut;
            if (trackMonoOut != null) {
                trackMonoOut[idx] += 0.5f * (lOut + rOut);
            }
        }
    }

    private void renderFc14Add(float[] left, float[] right, float[] scope, int offset, int frames,
                               float leftGain, float rightGain) {
        float gain = instrument.gain() * velocity;
        for (int i = offset; i < offset + frames; i++) {
            float sample = fc14State.nextSample() * gain;
            if (declickRemaining > 0) {
                sample += declickResidual;
                declickResidual -= declickStep;
                declickRemaining--;
            }
            if (choking) {
                sample *= chokeGain;
                chokeGain -= chokeStep;
                if (chokeGain <= 0) { active = false; return; }
            }
            lastOutputSample = sample;
            float l = sample * leftGain, r = sample * rightGain;
            left[i] += l;
            right[i] += r;
            if (scope != null) scope[i] += (l + r) * 0.5f;
        }
    }

    public boolean isActive() {
        return active;
    }

    public boolean isReleasingOrChoking() {
        if (choking) {
            return true;
        }
        if (instrument == null) {
            return false;
        }
        return switch (instrument.synthType()) {
            case FM -> fmState.areAllCarriersReleasing(instrument.fmPatch());
            case SUBTRACTIVE -> subState.isReleasing();
            case SAMPLER -> samplerState.isReleasing();
            case FC14 -> false;
            case BASIC -> ampEnv.isReleasing();
        };
    }

    public float currentEnergy() {
        if (!active || instrument == null) {
            return 0.0f;
        }
        float chokeMult = choking ? chokeGain : 1.0f;
        return switch (instrument.synthType()) {
            case FM -> fmState.currentCarrierEnergy(instrument.fmPatch()) * chokeMult;
            case SUBTRACTIVE -> subState.currentLevel() * chokeMult * velocity;
            case SAMPLER -> samplerState.currentLevel() * chokeMult * velocity;
            case FC14 -> fc14State.currentLevel() * chokeMult * velocity;
            case BASIC -> ampEnv.currentLevel() * chokeMult * velocity;
        };
    }

    public int trackIndex() {
        return trackIndex;
    }

    public int busIndex() {
        return busIndex;
    }

    public int noteId() {
        return noteId;
    }

    public int midiNote() {
        return midiNote;
    }

    public int chokeGroup() {
        return chokeGroup;
    }

    public long ageOrder() {
        return ageOrder;
    }
}
