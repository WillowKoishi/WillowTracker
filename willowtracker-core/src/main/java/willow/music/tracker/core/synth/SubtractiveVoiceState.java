package willow.music.tracker.core.synth;

import willow.music.tracker.core.dsp.TptSvfFilter;
import willow.music.tracker.core.instrument.FilterDef;
import willow.music.tracker.core.instrument.FilterMode;
import willow.music.tracker.core.instrument.ParamValidation;
import willow.music.tracker.core.instrument.SubtractivePatchDef;
import willow.music.tracker.core.instrument.Waveform;

/**
 * Pre-allocated per-voice runtime state for the 3-Oscillator Subtractive synthesizer
 * with per-voice TPT SVF (12/24 dB), Amp ADSR, Filter ADSR, vibrato LFO, and soft drive.
 */
public final class SubtractiveVoiceState {

    private static final int MAX_OSC = SubtractivePatchDef.MAX_OSCILLATORS;

    private final double[] phases = new double[MAX_OSC];
    private final double[] oscFreqFactors = new double[MAX_OSC];
    private final AdsrEnvelope ampEnv = new AdsrEnvelope();
    private final AdsrEnvelope filterEnv = new AdsrEnvelope();
    private final TptSvfFilter filter = new TptSvfFilter();
    private final Lfo vibratoLfo = new Lfo();

    private double keyTrackFactor = 1.0;

    public void reset() {
        for (int i = 0; i < MAX_OSC; i++) {
            phases[i] = 0.0;
            oscFreqFactors[i] = 1.0;
        }
        ampEnv.reset();
        filterEnv.reset();
        filter.reset();
        vibratoLfo.reset();
        keyTrackFactor = 1.0;
    }

    public void trigger(
            SubtractivePatchDef patch,
            int midiNote,
            int sampleRate,
            boolean resetPhasesAndEnvelopes) {

        for (int i = 0; i < MAX_OSC; i++) {
            SubtractivePatchDef.OscSlot slot = patch.oscillator(i);
            double octMult = Math.pow(2.0, slot.octaveShift());
            double detMult = slot.detuneCents() == 0.0f ? 1.0 : Math.pow(2.0, slot.detuneCents() / 1200.0);
            oscFreqFactors[i] = octMult * detMult;
            if (resetPhasesAndEnvelopes) {
                // Slight deterministic initial phase spread between detuned oscillators avoids harsh cancel spikes
                phases[i] = (i * 0.13) % 1.0;
            }
        }

        FilterDef f = patch.filter();
        if (f.keyTracking() > 0.0f) {
            keyTrackFactor = Math.pow(2.0, ((midiNote - 60) / 12.0) * f.keyTracking());
        } else {
            keyTrackFactor = 1.0;
        }

        if (resetPhasesAndEnvelopes) {
            filter.reset();
            vibratoLfo.trigger(patch.vibrato(), sampleRate);
            ampEnv.trigger(patch.ampEnvelope(), sampleRate, true);
            if (f.mode() != FilterMode.NONE && f.envAmountOctaves() != 0.0f) {
                filterEnv.trigger(f.envelope(), sampleRate, true);
            } else {
                filterEnv.reset();
            }
        } else if (!ampEnv.isActive() || ampEnv.isReleasing()) {
            ampEnv.trigger(patch.ampEnvelope(), sampleRate, false);
            if (f.mode() != FilterMode.NONE && f.envAmountOctaves() != 0.0f) {
                filterEnv.trigger(f.envelope(), sampleRate, false);
            }
        }
    }

    public void release() {
        ampEnv.release();
        filterEnv.release();
    }

    public void advanceSilent(long frames, SubtractivePatchDef patch, double baseFreqHz, int sampleRate) {
        ampEnv.advanceSilent(frames);
        filterEnv.advanceSilent(frames);
        vibratoLfo.advanceSilent(frames);
        final double invSr = 1.0 / Math.max(1, sampleRate);
        for (int i = 0; i < MAX_OSC; i++) {
            SubtractivePatchDef.OscSlot slot = patch.oscillator(i);
            if (slot.enabled() && slot.gain() > 0.0f) {
                double dt = Math.min(0.49, baseFreqHz * oscFreqFactors[i] * invSr);
                double nextPh = phases[i] + dt * frames;
                phases[i] = nextPh - Math.floor(nextPh);
            }
        }
    }

    public boolean isActive() {
        return ampEnv.isActive();
    }

    public boolean isReleasing() {
        return ampEnv.isReleasing();
    }

    public float currentLevel() {
        return ampEnv.currentLevel();
    }

    /**
     * Generates one filtered subtractive sample.
     *
     * @param cutoffOverrideHz if {@code > 0}, overrides the patch's base filter cutoff (for live automation).
     */
    public float nextSample(
            SubtractivePatchDef patch,
            double baseFreqHz,
            float velocity,
            float cutoffOverrideHz,
            int sampleRate,
            DeterministicRng rng) {

        float env = ampEnv.nextSample();
        if (!ampEnv.isActive()) {
            return 0.0f;
        }

        float vibCents = vibratoLfo.nextCents();
        double effectiveBaseHz = (vibCents == 0.0f) ? baseFreqHz : Oscillators.applyCents(baseFreqHz, vibCents);
        double invSr = 1.0 / sampleRate;

        double oscMix = 0.0;
        for (int i = 0; i < MAX_OSC; i++) {
            SubtractivePatchDef.OscSlot slot = patch.oscillator(i);
            if (!slot.enabled() || slot.gain() <= 0.0f) {
                continue;
            }
            double freq = effectiveBaseHz * oscFreqFactors[i];
            double dt = freq * invSr;
            if (dt > 0.49) {
                dt = 0.49;
            }
            Waveform wf = slot.waveform();
            double s = switch (wf) {
                case SINE -> Oscillators.sine(phases[i]);
                case TRIANGLE -> Oscillators.triangle(phases[i]);
                case SAW -> Oscillators.polyBlepSaw(phases[i], dt);
                case PULSE -> Oscillators.polyBlepPulse(phases[i], dt, slot.pulseDuty());
                case NOISE -> rng.nextBipolarFloat();
            };
            phases[i] += dt;
            if (phases[i] >= 1.0) {
                phases[i] -= Math.floor(phases[i]);
            }
            oscMix += s * slot.gain();
        }

        float signal = (float) oscMix;

        // Optional subtle analog drive saturation before filter
        float drive = patch.drive();
        if (drive > 1.0f) {
            signal = (float) Math.tanh(signal * drive) / (float) Math.tanh(drive);
        }

        // Per-voice TPT SVF with Filter ADSR modulation
        FilterDef f = patch.filter();
        if (f.mode() != FilterMode.NONE) {
            double baseCutoff = (cutoffOverrideHz > 0.0f) ? cutoffOverrideHz : f.cutoffHz();
            double modOctaves = 0.0;
            if (f.envAmountOctaves() != 0.0f) {
                float fEnvVal = filterEnv.nextSample();
                modOctaves = fEnvVal * f.envAmountOctaves();
            }
            double cutoff = baseCutoff * keyTrackFactor * Math.pow(2.0, modOctaves);
            signal = filter.processSample(signal, f.mode(), cutoff, f.resonanceQ(), sampleRate);
        }

        return ParamValidation.sanitizeSample(signal * env * velocity);
    }
}
