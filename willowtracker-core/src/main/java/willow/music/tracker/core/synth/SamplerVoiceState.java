package willow.music.tracker.core.synth;

import willow.music.tracker.core.dsp.TptSvfFilter;
import willow.music.tracker.core.instrument.FilterDef;
import willow.music.tracker.core.instrument.FilterMode;
import willow.music.tracker.core.instrument.ParamValidation;
import willow.music.tracker.core.instrument.SampleData;
import willow.music.tracker.core.instrument.SamplerPatchDef;

/**
 * Pre-allocated per-voice memory-resident PCM sampler using 4-point cubic Hermite interpolation,
 * seamless sample loop wrapping, per-voice TPT SVF, and ADSR amplitude envelope.
 * Zero disk I/O and zero heap allocation on the audio thread.
 */
public final class SamplerVoiceState {

    private final AdsrEnvelope ampEnv = new AdsrEnvelope();
    private final AdsrEnvelope filterEnv = new AdsrEnvelope();
    private final TptSvfFilter filterL = new TptSvfFilter();
    private final TptSvfFilter filterR = new TptSvfFilter();

    private double playPos;
    private double playRate;
    private boolean sampleFinished;

    private float lastLeft;
    private float lastRight;

    public void reset() {
        ampEnv.reset();
        filterEnv.reset();
        filterL.reset();
        filterR.reset();
        playPos = 0.0;
        playRate = 1.0;
        sampleFinished = true;
        lastLeft = 0.0f;
        lastRight = 0.0f;
    }

    public void trigger(
            SamplerPatchDef patch,
            int midiNote,
            int octaveShift,
            float detuneCents,
            int engineSampleRate) {

        SampleData data = patch.sample();
        this.playPos = 0.0;
        this.sampleFinished = false;

        double rateRatio = data.sampleRate() / (double) engineSampleRate;
        if (!patch.ignorePitch()) {
            double semitones = (midiNote + octaveShift * 12.0) - data.rootMidiNote() + (detuneCents / 100.0);
            rateRatio *= Math.pow(2.0, semitones / 12.0);
        }
        this.playRate = Math.max(0.01, Math.min(32.0, rateRatio));

        filterL.reset();
        filterR.reset();
        ampEnv.trigger(patch.ampEnvelope(), engineSampleRate, true);
        FilterDef f = patch.filter();
        if (f.mode() != FilterMode.NONE && f.envAmountOctaves() != 0.0f) {
            filterEnv.trigger(f.envelope(), engineSampleRate, true);
        } else {
            filterEnv.reset();
        }
    }

    public void release() {
        ampEnv.release();
        filterEnv.release();
    }

    public void advanceSilent(long frames, SamplerPatchDef patch) {
        ampEnv.advanceSilent(frames);
        filterEnv.advanceSilent(frames);
        SampleData data = patch.sample();
        playPos += frames * playRate;
        if (data.loopEnabled()) {
            double loopStart = data.loopStartFrame();
            double loopLen = data.loopEndFrame() - data.loopStartFrame();
            if (playPos >= data.loopEndFrame()) {
                playPos = loopStart + ((playPos - loopStart) % loopLen);
            }
        } else if (playPos >= data.frameCount()) {
            sampleFinished = true;
        }
    }

    public boolean isActive() {
        return !sampleFinished && ampEnv.isActive();
    }

    public boolean isReleasing() {
        return ampEnv.isReleasing();
    }

    public float currentLevel() {
        return isActive() ? ampEnv.currentLevel() : 0.0f;
    }

    public boolean nextStereoSample(
            SamplerPatchDef patch,
            float velocity,
            float cutoffOverrideHz,
            int engineSampleRate) {

        if (sampleFinished) {
            lastLeft = 0.0f;
            lastRight = 0.0f;
            return false;
        }
        float env = ampEnv.nextSample();
        if (!ampEnv.isActive()) {
            lastLeft = 0.0f;
            lastRight = 0.0f;
            return false;
        }

        SampleData data = patch.sample();
        int idx = (int) playPos;
        double frac = playPos - idx;

        float l = hermiteSample(data, true, idx, frac);
        float r = data.isStereo() ? hermiteSample(data, false, idx, frac) : l;

        playPos += playRate;
        if (data.loopEnabled()) {
            int loopEnd = data.loopEndFrame();
            if (playPos >= loopEnd) {
                int loopStart = data.loopStartFrame();
                double loopLen = loopEnd - loopStart;
                playPos = loopStart + ((playPos - loopStart) % loopLen);
            }
        } else if (playPos >= data.frameCount() - 1) {
            sampleFinished = true;
        }

        FilterDef f = patch.filter();
        if (f.mode() != FilterMode.NONE) {
            double baseCutoff = (cutoffOverrideHz > 0.0f) ? cutoffOverrideHz : f.cutoffHz();
            double modOct = f.envAmountOctaves() != 0.0f ? filterEnv.nextSample() * f.envAmountOctaves() : 0.0;
            double cutoff = baseCutoff * Math.pow(2.0, modOct);
            l = filterL.processSample(l, f.mode(), cutoff, f.resonanceQ(), engineSampleRate);
            r = data.isStereo()
                    ? filterR.processSample(r, f.mode(), cutoff, f.resonanceQ(), engineSampleRate)
                    : l;
        }

        float scale = env * velocity;
        lastLeft = ParamValidation.sanitizeSample(l * scale);
        lastRight = ParamValidation.sanitizeSample(r * scale);
        return true;
    }

    public float lastLeft() {
        return lastLeft;
    }

    public float lastRight() {
        return lastRight;
    }

    private static float hermiteSample(SampleData data, boolean isLeft, int idx, double frac) {
        int i0 = wrapIndex(data, idx - 1);
        int i1 = wrapIndex(data, idx);
        int i2 = wrapIndex(data, idx + 1);
        int i3 = wrapIndex(data, idx + 2);

        double y0 = isLeft ? data.sampleLeft(i0) : data.sampleRight(i0);
        double y1 = isLeft ? data.sampleLeft(i1) : data.sampleRight(i1);
        double y2 = isLeft ? data.sampleLeft(i2) : data.sampleRight(i2);
        double y3 = isLeft ? data.sampleLeft(i3) : data.sampleRight(i3);

        // 4-point, 3rd-order Hermite interpolation
        double c0 = y1;
        double c1 = 0.5 * (y2 - y0);
        double c2 = y0 - 2.5 * y1 + 2.0 * y2 - 0.5 * y3;
        double c3 = 0.5 * (y3 - y0) + 1.5 * (y1 - y2);
        return (float) (((c3 * frac + c2) * frac + c1) * frac + c0);
    }

    private static int wrapIndex(SampleData data, int idx) {
        if (data.loopEnabled()) {
            int loopStart = data.loopStartFrame();
            int loopEnd = data.loopEndFrame();
            if (idx >= loopEnd) {
                int len = loopEnd - loopStart;
                return loopStart + ((idx - loopStart) % len);
            }
            if (idx < 0) {
                return 0;
            }
            return idx;
        }
        int last = data.frameCount() - 1;
        if (idx < 0) {
            return 0;
        }
        return Math.min(idx, last);
    }
}
