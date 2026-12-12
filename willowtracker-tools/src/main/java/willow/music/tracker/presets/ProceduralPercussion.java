package willow.music.tracker.presets;

import willow.music.tracker.core.dsp.TptSvfFilter;
import willow.music.tracker.core.instrument.AdsrParams;
import willow.music.tracker.core.instrument.InstrumentDef;
import willow.music.tracker.core.instrument.ParamValidation;
import willow.music.tracker.core.instrument.SampleData;
import willow.music.tracker.core.instrument.SamplerPatchDef;
import willow.music.tracker.core.instrument.VoiceMode;
import willow.music.tracker.core.synth.DeterministicRng;
import willow.music.tracker.core.synth.Oscillators;

/**
 * Pure procedural percussion & auxiliary transition synthesizer (v3 — Round-3 Elastic Transients & Air).
 *
 * <p>Generates deterministic PCM buffers at load time using seeded noise, pitch-swept sine oscillators,
 * metallic inharmonic pulse banks, and TPT SVF filters — tuned for punchy, elastic French House drums
 * with crisp native 2–8 kHz snare wire & hi-hat sparkle (zero master audio sampling).
 */
public final class ProceduralPercussion {

    public static final int HAT_CHOKE_GROUP = 1;

    private ProceduralPercussion() {
    }

    /**
     * 4.1 Kick (v5) — Tight, elastic French House analog kick matched to reference 52 Hz peak:
     * snappy pitch drop 142 -> 51.0 Hz (21 ms), tight round 240 ms sub decay, punchy 86 Hz chest,
     * and crisp 1.6 kHz warm beater transient for buoyant rhythmic elasticity.
     */
    public static InstrumentDef kick(int sampleRate, long seed) {
        return kick(sampleRate, seed, 142.0, 51.0, 20.0, 215.0);
    }

    /** Pitch glide and amplitude decay times are in milliseconds (five time constants). */
    public static InstrumentDef kick(int sampleRate, long seed, double startHz, double endHz,
                                     double glideMs, double decayMs) {
        int frames = (int) Math.ceil(sampleRate * 0.46);
        float[] pcm = new float[frames];
        double freq = startHz;
        double targetFreq = endHz;
        double pitchCoeff = Math.exp(-5.0 / (sampleRate * (glideMs * 0.001)));
        double ampCoeff = Math.exp(-5.0 / (sampleRate * (decayMs * 0.001)));
        double punchCoeff = Math.exp(-5.0 / (sampleRate * 0.044));
        double clickCoeff = Math.exp(-5.0 / (sampleRate * 0.0045));
        double phase = 0.0;
        double punchPhase = 0.0;
        double amp = 1.0;
        double punchAmp = 1.0;
        double clickEnv = 1.0;
        DeterministicRng rng = new DeterministicRng(seed ^ 0x4B49434BL);
        TptSvfFilter beaterBpf = new TptSvfFilter();

        for (int i = 0; i < frames; i++) {
            double body = Math.sin(phase * Oscillators.TWO_PI) * amp;
            double chestPunch = Math.sin(punchPhase * Oscillators.TWO_PI) * punchAmp * 0.22;
            float beater = beaterBpf.processSample(
                    rng.nextBipolarFloat(), TptSvfFilter.Mode.BPF12, 1600.0, 0.9, sampleRate);
            double transientClick = beater * 0.24 * clickEnv;
            double s = Math.tanh((body + chestPunch + transientClick) * 1.28) * 0.96;
            pcm[i] = ParamValidation.sanitizeSample((float) s);

            phase += freq / sampleRate;
            if (phase >= 1.0) phase -= Math.floor(phase);
            punchPhase += 86.0 / sampleRate;
            if (punchPhase >= 1.0) punchPhase -= 1.0;
            freq = targetFreq + (freq - targetFreq) * pitchCoeff;
            amp *= ampCoeff;
            punchAmp *= punchCoeff;
            clickEnv *= clickCoeff;
        }
        applyMicroFadeOut(pcm, Math.min(64, frames));
        SampleData data = SampleData.mono("vq_kick_pcm", pcm, sampleRate, 36);
        return InstrumentDef.builder("vq_kick")
                .name("复古底鼓 (French House Kick)")
                .samplerPatch(SamplerPatchDef.oneShot(data, AdsrParams.of(0.0f, 440.0f, 1.0f, 18.0f)))
                .gain(1.22f)
                .voiceMode(VoiceMode.MONO)
                .build();
    }

    /**
     * 4.2 Snare / Clap (v3) — Crisp, airy, snappy vintage 707/909-style snare:
     * tight 205 Hz shell tone + 2.2 kHz snare body + silky 3.8–10.5 kHz snare wire air crack
     * with subtle vintage double-clap micro-flam for genuine transient snap & 2–8 kHz air.
     */
    public static InstrumentDef snare(int sampleRate, long seed) {
        int frames = (int) Math.ceil(sampleRate * 0.32);
        float[] pcm = new float[frames];
        DeterministicRng rng = new DeterministicRng(seed ^ 0x534E4152L);
        TptSvfFilter bodyBpf = new TptSvfFilter();
        TptSvfFilter wireHpf = new TptSvfFilter();
        TptSvfFilter wireLpf = new TptSvfFilter();

        double noiseAmp = 1.0;
        double noiseCoeff = Math.exp(-5.0 / (sampleRate * 0.135));
        double wireAmp = 1.0;
        double wireCoeff = Math.exp(-5.0 / (sampleRate * 0.115));
        double toneAmp = 1.0;
        double toneCoeff = Math.exp(-5.0 / (sampleRate * 0.062));

        double ph1 = 0.0;
        double ph2 = 0.0;
        int flam1 = (int) (sampleRate * 0.007);
        int flam2 = (int) (sampleRate * 0.015);

        for (int i = 0; i < frames; i++) {
            float rawNoise = rng.nextBipolarFloat();
            // Shift snare body to 1.8 kHz to reinforce Groove 1-2 kHz presence while curbing >7.2 kHz hiss
            float snareBody = bodyBpf.processSample(rawNoise, TptSvfFilter.Mode.BPF12, 1800.0, 0.92, sampleRate);
            float wireHi = wireHpf.processSample(rawNoise, TptSvfFilter.Mode.HPF12, 3400.0, 0.85, sampleRate);
            float snareWire = wireLpf.processSample(wireHi, TptSvfFilter.Mode.LPF12, 7200.0, 0.80, sampleRate);

            if (i == flam1 || i == flam2) {
                noiseAmp = Math.min(1.0, noiseAmp + 0.20);
                wireAmp = Math.min(1.0, wireAmp + 0.14);
            }

            double tone = (0.72 * Math.sin(ph1 * Oscillators.TWO_PI) + 0.28 * Math.sin(ph2 * Oscillators.TWO_PI)) * toneAmp;
            double s = snareBody * 1.24 * noiseAmp + snareWire * 0.34 * wireAmp + tone * 0.58;
            pcm[i] = ParamValidation.sanitizeSample((float) Math.tanh(s * 1.18) * 0.88f);

            ph1 += 205.0 / sampleRate;
            ph2 += 340.0 / sampleRate;
            if (ph1 >= 1.0) ph1 -= 1.0;
            if (ph2 >= 1.0) ph2 -= 1.0;
            noiseAmp *= noiseCoeff;
            wireAmp *= wireCoeff;
            toneAmp *= toneCoeff;
        }
        applyMicroFadeOut(pcm, Math.min(64, frames));
        SampleData data = SampleData.mono("vq_snare_pcm", pcm, sampleRate, 38);
        return InstrumentDef.builder("vq_snare")
                .name("温暖军鼓/拍手 (Vintage Snare)")
                .samplerPatch(SamplerPatchDef.oneShot(data, AdsrParams.of(0.0f, 300.0f, 1.0f, 20.0f)))
                .gain(0.84f)
                .voiceMode(VoiceMode.POLY)
                .build();
    }

    /**
     * 4.3 Closed Hat (v3) — Crisp silky 909-style closed hi-hat (HPF 4.0 kHz + LPF 13.5 kHz),
     * 50 ms decay, shares {@link #HAT_CHOKE_GROUP} with Open Hat for authentic 4–8 kHz shimmer.
     */
    public static InstrumentDef closedHat(int sampleRate, long seed) {
        SampleData data = renderHatSample("vq_ch_pcm", sampleRate, seed ^ 0x43484154L, 0.044, 0.13, 4400.0, 10200.0);
        return InstrumentDef.builder("vq_closed_hat")
                .name("闭合踩镲 (Closed Hat)")
                .samplerPatch(SamplerPatchDef.oneShot(data, AdsrParams.of(0.0f, 120.0f, 1.0f, 10.0f)))
                .gain(0.45f)
                .chokeGroup(HAT_CHOKE_GROUP)
                .voiceMode(VoiceMode.POLY)
                .build();
    }

    /**
     * 4.4 Open Hat (v4) — Airy sparkling off-beat French House open hi-hat (HPF 4.5 kHz + LPF 11.0 kHz),
     * 245 ms decay, shares {@link #HAT_CHOKE_GROUP} with Closed Hat.
     */
    public static InstrumentDef openHat(int sampleRate, long seed) {
        SampleData data = renderHatSample("vq_oh_pcm", sampleRate, seed ^ 0x4F484154L, 0.245, 0.50, 4500.0, 11000.0);
        return InstrumentDef.builder("vq_open_hat")
                .name("开放踩镲 (Open Hat)")
                .samplerPatch(SamplerPatchDef.oneShot(data, AdsrParams.of(0.0f, 480.0f, 1.0f, 20.0f)))
                .gain(0.60f)
                .chokeGroup(HAT_CHOKE_GROUP)
                .voiceMode(VoiceMode.POLY)
                .build();
    }

    /**
     * Track 10 Aux/Transition — Deterministic filtered airy noise sweep for breakdown/climax transitions.
     */
    public static InstrumentDef auxTransition(int sampleRate, long seed) {
        int frames = (int) Math.ceil(sampleRate * 2.20);
        float[] pcmL = new float[frames];
        float[] pcmR = new float[frames];
        DeterministicRng rng = new DeterministicRng(seed ^ 0x41555854L);
        TptSvfFilter filtL = new TptSvfFilter();
        TptSvfFilter filtR = new TptSvfFilter();

        for (int i = 0; i < frames; i++) {
            double t = i / (double) frames;
            double env = Math.sin(Math.PI * t) * Math.pow(t, 0.5);
            double fc = 320.0 * Math.pow(24.0, t); // 320 Hz -> 7680 Hz silky airy riser sweep
            float nL = rng.nextBipolarFloat();
            float nR = rng.nextBipolarFloat();
            pcmL[i] = ParamValidation.sanitizeSample(
                    filtL.processSample(nL, TptSvfFilter.Mode.BPF12, fc, 2.2, sampleRate) * (float) env * 0.44f);
            pcmR[i] = ParamValidation.sanitizeSample(
                    filtR.processSample(nR, TptSvfFilter.Mode.BPF12, fc * 1.04, 2.2, sampleRate) * (float) env * 0.44f);
        }
        SampleData data = SampleData.stereo("vq_aux_sweep_pcm", pcmL, pcmR, sampleRate, 60);
        return InstrumentDef.builder("vq_aux_transition")
                .name("氛围滤波过渡 (Aux Sweep)")
                .samplerPatch(SamplerPatchDef.oneShot(data, AdsrParams.of(10.0f, 2100.0f, 1.0f, 80.0f)))
                .gain(0.58f)
                .voiceMode(VoiceMode.POLY)
                .build();
    }

    private static SampleData renderHatSample(
            String id, int sampleRate, long seed, double decaySec, double totalSec, double hpfHz, double lpfHz) {
        int frames = (int) Math.ceil(sampleRate * totalSec);
        float[] pcm = new float[frames];
        DeterministicRng rng = new DeterministicRng(seed);
        TptSvfFilter hpf = new TptSvfFilter();
        TptSvfFilter lpf = new TptSvfFilter();

        // Classic 6 inharmonic metallic square frequencies
        double[] freqs = {205.3, 304.4, 369.6, 522.7, 540.0, 800.0};
        double[] phases = new double[freqs.length];
        double amp = 1.0;
        double ampCoeff = Math.exp(-5.0 / (sampleRate * decaySec));

        for (int i = 0; i < frames; i++) {
            double metal = 0.0;
            for (int o = 0; o < freqs.length; o++) {
                metal += (phases[o] < 0.5) ? 1.0 : -1.0;
                phases[o] += freqs[o] / sampleRate;
                if (phases[o] >= 1.0) phases[o] -= 1.0;
            }
            metal /= freqs.length;
            float src = (float) (metal * 0.45 + rng.nextBipolarFloat() * 0.55);
            float high = hpf.processSample(src, TptSvfFilter.Mode.HPF12, hpfHz, 0.82, sampleRate);
            float silky = lpf.processSample(high, TptSvfFilter.Mode.LPF12, lpfHz, 0.72, sampleRate);
            pcm[i] = ParamValidation.sanitizeSample(silky * (float) amp * 0.94f);
            amp *= ampCoeff;
        }
        applyMicroFadeOut(pcm, Math.min(64, frames));
        return SampleData.mono(id, pcm, sampleRate, 42);
    }

    private static void applyMicroFadeOut(float[] pcm, int fadeSamples) {
        int start = pcm.length - fadeSamples;
        for (int i = 0; i < fadeSamples; i++) {
            pcm[start + i] *= (float) (fadeSamples - 1 - i) / Math.max(1, fadeSamples);
        }
    }
}
