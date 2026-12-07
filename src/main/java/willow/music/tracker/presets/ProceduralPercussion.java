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
 * Pure procedural percussion & auxiliary transition synthesizer.
 *
 * <p>Generates deterministic PCM buffers at load time using seeded noise, pitch-swept sine oscillators,
 * metallic inharmonic pulse banks, and TPT SVF filters — tuned for warm, pillowy French House drums
 * (deep round vintage kick, muted warm snare/clap, silky 909-style closed/open hi-hats with Choke Group 1).
 */
public final class ProceduralPercussion {

    public static final int HAT_CHOKE_GROUP = 1;

    private ProceduralPercussion() {
    }

    /**
     * 4.1 Kick (v4) — Deep, pillowy French House analog kick matched to reference 53 Hz peak:
     * fast smooth pitch drop 124 -> 51.5 Hz (24 ms) so the long 275 ms sub tail owns 20-60 Hz (~35%),
     * paired with a warm 84 Hz chest body transient for crisp 60-120 Hz punch.
     */
    public static InstrumentDef kick(int sampleRate, long seed) {
        int frames = (int) Math.ceil(sampleRate * 0.50);
        float[] pcm = new float[frames];
        double freq = 124.0;
        double targetFreq = 51.5;
        double pitchCoeff = Math.exp(-5.0 / (sampleRate * 0.024));
        double ampCoeff = Math.exp(-5.0 / (sampleRate * 0.275));
        double punchCoeff = Math.exp(-5.0 / (sampleRate * 0.055));
        double clickCoeff = Math.exp(-5.0 / (sampleRate * 0.005));
        double phase = 0.0;
        double punchPhase = 0.0;
        double amp = 1.0;
        double punchAmp = 1.0;
        double clickEnv = 1.0;
        DeterministicRng rng = new DeterministicRng(seed ^ 0x4B49434BL);
        TptSvfFilter beaterLpf = new TptSvfFilter();

        for (int i = 0; i < frames; i++) {
            double body = Math.sin(phase * Oscillators.TWO_PI) * amp;
            double chestPunch = Math.sin(punchPhase * Oscillators.TWO_PI) * punchAmp * 0.20;
            float softThump = beaterLpf.processSample(
                    rng.nextBipolarFloat(), TptSvfFilter.Mode.LPF12, 760.0, 0.707, sampleRate);
            double transientClick = softThump * 0.11 * clickEnv;
            double s = Math.tanh((body + chestPunch + transientClick) * 1.24) * 0.96;
            pcm[i] = ParamValidation.sanitizeSample((float) s);

            phase += freq / sampleRate;
            if (phase >= 1.0) phase -= Math.floor(phase);
            punchPhase += 84.0 / sampleRate;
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
                .samplerPatch(SamplerPatchDef.oneShot(data, AdsrParams.of(0.0f, 470.0f, 1.0f, 20.0f)))
                .gain(1.16f)
                .voiceMode(VoiceMode.MONO)
                .build();
    }

    /**
     * 4.2 Snare / Clap (v2) — Warm, muted vintage 707/909-style snare & subtle clap:
     * 1.3 kHz band-passed snare wire + 195 Hz shell tone, gently low-passed at 3.8 kHz
     * so it blends warmly without harsh sizzle.
     */
    public static InstrumentDef snare(int sampleRate, long seed) {
        int frames = (int) Math.ceil(sampleRate * 0.30);
        float[] pcm = new float[frames];
        DeterministicRng rng = new DeterministicRng(seed ^ 0x534E4152L);
        TptSvfFilter bpf = new TptSvfFilter();
        TptSvfFilter warmthLpf = new TptSvfFilter();

        double noiseAmp = 1.0;
        double noiseCoeff = Math.exp(-5.0 / (sampleRate * 0.115));
        double toneAmp = 1.0;
        double toneCoeff = Math.exp(-5.0 / (sampleRate * 0.072));

        double ph1 = 0.0;
        double ph2 = 0.0;
        int flam1 = (int) (sampleRate * 0.008);
        int flam2 = (int) (sampleRate * 0.017);

        for (int i = 0; i < frames; i++) {
            float rawNoise = rng.nextBipolarFloat();
            float bpNoise = bpf.processSample(rawNoise, TptSvfFilter.Mode.BPF12, 1650.0, 1.05, sampleRate);
            float warmSnare = warmthLpf.processSample(bpNoise, TptSvfFilter.Mode.LPF12, 5400.0, 0.707, sampleRate);

            if (i == flam1 || i == flam2) {
                noiseAmp = Math.min(1.0, noiseAmp + 0.24);
            }

            double tone = (0.70 * Math.sin(ph1 * Oscillators.TWO_PI) + 0.30 * Math.sin(ph2 * Oscillators.TWO_PI)) * toneAmp;
            double s = warmSnare * 1.15 * noiseAmp + tone * 0.50;
            pcm[i] = ParamValidation.sanitizeSample((float) Math.tanh(s * 1.15) * 0.84f);

            ph1 += 195.0 / sampleRate;
            ph2 += 320.0 / sampleRate;
            if (ph1 >= 1.0) ph1 -= 1.0;
            if (ph2 >= 1.0) ph2 -= 1.0;
            noiseAmp *= noiseCoeff;
            toneAmp *= toneCoeff;
        }
        applyMicroFadeOut(pcm, Math.min(64, frames));
        SampleData data = SampleData.mono("vq_snare_pcm", pcm, sampleRate, 38);
        return InstrumentDef.builder("vq_snare")
                .name("温暖军鼓/拍手 (Vintage Snare)")
                .samplerPatch(SamplerPatchDef.oneShot(data, AdsrParams.of(0.0f, 280.0f, 1.0f, 20.0f)))
                .gain(0.76f)
                .voiceMode(VoiceMode.POLY)
                .build();
    }

    /**
     * 4.3 Closed Hat (v2) — Silky vintage 909-style closed hat (HPF 5.8 kHz + LPF 11.2 kHz),
     * 42 ms decay, shares {@link #HAT_CHOKE_GROUP} with Open Hat.
     */
    public static InstrumentDef closedHat(int sampleRate, long seed) {
        SampleData data = renderHatSample("vq_ch_pcm", sampleRate, seed ^ 0x43484154L, 0.042, 0.12, 5800.0, 11200.0);
        return InstrumentDef.builder("vq_closed_hat")
                .name("闭合踩镲 (Closed Hat)")
                .samplerPatch(SamplerPatchDef.oneShot(data, AdsrParams.of(0.0f, 110.0f, 1.0f, 10.0f)))
                .gain(0.42f)
                .chokeGroup(HAT_CHOKE_GROUP)
                .voiceMode(VoiceMode.POLY)
                .build();
    }

    /**
     * 4.4 Open Hat (v2) — Airy off-beat French House open hi-hat (HPF 6.2 kHz + LPF 12.2 kHz),
     * 240 ms decay, shares {@link #HAT_CHOKE_GROUP} with Closed Hat.
     */
    public static InstrumentDef openHat(int sampleRate, long seed) {
        SampleData data = renderHatSample("vq_oh_pcm", sampleRate, seed ^ 0x4F484154L, 0.240, 0.50, 6200.0, 12200.0);
        return InstrumentDef.builder("vq_open_hat")
                .name("开放踩镲 (Open Hat)")
                .samplerPatch(SamplerPatchDef.oneShot(data, AdsrParams.of(0.0f, 480.0f, 1.0f, 20.0f)))
                .gain(0.64f)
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
            double fc = 260.0 * Math.pow(20.0, t); // 260 Hz -> 5200 Hz warm riser sweep
            float nL = rng.nextBipolarFloat();
            float nR = rng.nextBipolarFloat();
            pcmL[i] = ParamValidation.sanitizeSample(
                    filtL.processSample(nL, TptSvfFilter.Mode.BPF12, fc, 2.4, sampleRate) * (float) env * 0.42f);
            pcmR[i] = ParamValidation.sanitizeSample(
                    filtR.processSample(nR, TptSvfFilter.Mode.BPF12, fc * 1.04, 2.4, sampleRate) * (float) env * 0.42f);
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
            float src = (float) (metal * 0.50 + rng.nextBipolarFloat() * 0.50);
            float high = hpf.processSample(src, TptSvfFilter.Mode.HPF12, hpfHz, 0.85, sampleRate);
            float silky = lpf.processSample(high, TptSvfFilter.Mode.LPF12, lpfHz, 0.75, sampleRate);
            pcm[i] = ParamValidation.sanitizeSample(silky * (float) amp * 0.92f);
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
