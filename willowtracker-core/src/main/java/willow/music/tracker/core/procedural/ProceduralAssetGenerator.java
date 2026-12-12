package willow.music.tracker.core.procedural;

import willow.music.tracker.core.dsp.TptSvfFilter;
import willow.music.tracker.core.instrument.FilterMode;
import willow.music.tracker.core.instrument.ParamValidation;
import willow.music.tracker.core.instrument.SampleData;
import willow.music.tracker.core.synth.DeterministicRng;
import willow.music.tracker.core.synth.Oscillators;
import willow.music.tracker.model.ProceduralAssetSpec;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Deterministic load/compile-time procedural PCM generator with resource budgets and bounded caching (M4 §6.2).
 *
 * <p>Generates PCM buffers once during compilation/loading; never runs inside the real-time Note On loop.
 */
public final class ProceduralAssetGenerator {

    public static final int MAX_ASSETS_PER_MODULE = 128;
    public static final long MAX_SINGLE_ASSET_FRAMES = 48_000L * 10;
    public static final long MAX_TOTAL_FRAMES_PER_MODULE = 48_000L * 120;
    private static final int MAX_CACHE_ENTRIES = 128;

    private static final Map<String, SampleData> CACHE = new LinkedHashMap<>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, SampleData> eldest) {
            return size() > MAX_CACHE_ENTRIES;
        }
    };

    private ProceduralAssetGenerator() {
    }

    public static void clearCache() {
        synchronized (CACHE) {
            CACHE.clear();
        }
    }

    /**
     * Generates or returns a cached deterministic {@link SampleData} for {@code spec} at {@code sampleRate}.
     */
    public static SampleData generate(ProceduralAssetSpec spec, int sampleRate) {
        Objects.requireNonNull(spec, "spec");
        ParamValidation.requireRange("sampleRate", sampleRate, 8_000, 192_000);
        long framesLong = (long) Math.ceil(sampleRate * (spec.durationMs() * 0.001));
        if (framesLong <= 0 || framesLong > MAX_SINGLE_ASSET_FRAMES) {
            throw new IllegalArgumentException(
                    "Procedural asset '" + spec.id() + "' exceeds frame budget: " + framesLong + " > " + MAX_SINGLE_ASSET_FRAMES);
        }
        int frames = (int) framesLong;

        String cacheKey = spec.cacheKey(sampleRate) + "|id=" + spec.id();
        synchronized (CACHE) {
            SampleData cached = CACHE.get(cacheKey);
            if (cached != null) {
                return cached;
            }
        }

        SampleData generated = switch (spec.generator()) {
            case ProceduralAssetSpec.GEN_PITCH_SWEPT_KICK -> generateKick(spec, sampleRate, frames);
            case ProceduralAssetSpec.GEN_VINTAGE_SNARE -> generateSnare(spec, sampleRate, frames);
            case ProceduralAssetSpec.GEN_METALLIC_HAT -> generateMetallicHat(spec, sampleRate, frames);
            case ProceduralAssetSpec.GEN_NOISE_SWEEP -> generateNoiseSweep(spec, sampleRate, frames);
            default -> throw new IllegalArgumentException("Unsupported procedural generator: " + spec.generator());
        };

        synchronized (CACHE) {
            CACHE.put(cacheKey, generated);
        }
        return generated;
    }

    /**
     * Validates module-level procedural resource budgets before generating all specs.
     */
    public static Map<String, SampleData> generateAll(Map<String, ProceduralAssetSpec> specs, int sampleRate) {
        if (specs == null || specs.isEmpty()) {
            return Map.of();
        }
        if (specs.size() > MAX_ASSETS_PER_MODULE) {
            throw new IllegalArgumentException(
                    "Module exceeds max procedural assets: " + specs.size() + " > " + MAX_ASSETS_PER_MODULE);
        }
        long totalFrames = 0L;
        for (ProceduralAssetSpec spec : specs.values()) {
            long f = (long) Math.ceil(sampleRate * (spec.durationMs() * 0.001));
            if (f <= 0 || f > MAX_SINGLE_ASSET_FRAMES) {
                throw new IllegalArgumentException("Procedural asset '" + spec.id() + "' exceeds single-asset budget");
            }
            totalFrames += f;
            if (totalFrames > MAX_TOTAL_FRAMES_PER_MODULE) {
                throw new IllegalArgumentException("Module exceeds total procedural PCM frame budget: " + totalFrames);
            }
        }
        Map<String, SampleData> resolved = new LinkedHashMap<>(specs.size() * 2);
        for (Map.Entry<String, ProceduralAssetSpec> entry : specs.entrySet()) {
            resolved.put(entry.getKey(), generate(entry.getValue(), sampleRate));
        }
        return Map.copyOf(resolved);
    }

    private static SampleData generateKick(ProceduralAssetSpec spec, int sampleRate, int frames) {
        double startHz = spec.param("startHz", 142.0);
        double endHz = spec.param("endHz", 51.0);
        double glideMs = spec.param("glideMs", 20.0);
        double decayMs = spec.param("decayMs", 215.0);
        double clickGain = spec.param("clickGain", 0.24);
        double punchHz = spec.param("punchHz", 86.0);
        double punchGain = spec.param("punchGain", 0.22);
        double drive = spec.param("drive", 1.28);

        float[] pcm = new float[frames];
        double freq = startHz;
        double pitchCoeff = Math.exp(-5.0 / (sampleRate * (glideMs * 0.001)));
        double ampCoeff = Math.exp(-5.0 / (sampleRate * (decayMs * 0.001)));
        double punchCoeff = Math.exp(-5.0 / (sampleRate * 0.044));
        double clickCoeff = Math.exp(-5.0 / (sampleRate * 0.0045));
        double phase = 0.0;
        double punchPhase = 0.0;
        double amp = 1.0;
        double punchAmp = 1.0;
        double clickEnv = 1.0;
        DeterministicRng rng = new DeterministicRng(spec.seed() ^ 0x4B49434BL);
        TptSvfFilter beaterBpf = new TptSvfFilter();

        for (int i = 0; i < frames; i++) {
            double body = Math.sin(phase * Oscillators.TWO_PI) * amp;
            double chestPunch = Math.sin(punchPhase * Oscillators.TWO_PI) * punchAmp * punchGain;
            float beater = beaterBpf.processSample(
                    rng.nextBipolarFloat(), FilterMode.BPF12, 1600.0, 0.9, sampleRate);
            double transientClick = beater * clickGain * clickEnv;
            double s = Math.tanh((body + chestPunch + transientClick) * drive) * 0.96;
            pcm[i] = ParamValidation.sanitizeSample((float) s);

            phase += freq / sampleRate;
            if (phase >= 1.0) phase -= Math.floor(phase);
            punchPhase += punchHz / sampleRate;
            if (punchPhase >= 1.0) punchPhase -= 1.0;
            freq = endHz + (freq - endHz) * pitchCoeff;
            amp *= ampCoeff;
            punchAmp *= punchCoeff;
            clickEnv *= clickCoeff;
        }
        applyMicroFadeOut(pcm, Math.min(64, frames));
        return SampleData.mono(spec.id(), pcm, sampleRate, spec.rootMidiNote());
    }

    private static SampleData generateSnare(ProceduralAssetSpec spec, int sampleRate, int frames) {
        double toneHz = spec.param("toneHz", 205.0);
        double bodyHz = spec.param("bodyHz", 1800.0);
        double wireLowHz = spec.param("wireLowHz", 3400.0);
        double wireHighHz = spec.param("wireHighHz", 7200.0);
        double decayMs = spec.param("decayMs", 135.0);
        double toneDecayMs = spec.param("toneDecayMs", 62.0);

        float[] pcm = new float[frames];
        DeterministicRng rng = new DeterministicRng(spec.seed() ^ 0x534E4152L);
        TptSvfFilter bodyBpf = new TptSvfFilter();
        TptSvfFilter wireHpf = new TptSvfFilter();
        TptSvfFilter wireLpf = new TptSvfFilter();

        double noiseAmp = 1.0;
        double noiseCoeff = Math.exp(-5.0 / (sampleRate * (decayMs * 0.001)));
        double wireAmp = 1.0;
        double wireCoeff = Math.exp(-5.0 / (sampleRate * (decayMs * 0.00085185)));
        double toneAmp = 1.0;
        double toneCoeff = Math.exp(-5.0 / (sampleRate * (toneDecayMs * 0.001)));

        double ph1 = 0.0;
        double ph2 = 0.0;
        int flam1 = (int) (sampleRate * 0.007);
        int flam2 = (int) (sampleRate * 0.015);

        for (int i = 0; i < frames; i++) {
            float rawNoise = rng.nextBipolarFloat();
            float snareBody = bodyBpf.processSample(rawNoise, FilterMode.BPF12, bodyHz, 0.92, sampleRate);
            float wireHi = wireHpf.processSample(rawNoise, FilterMode.HPF12, wireLowHz, 0.85, sampleRate);
            float snareWire = wireLpf.processSample(wireHi, FilterMode.LPF12, wireHighHz, 0.80, sampleRate);

            if (i == flam1 || i == flam2) {
                noiseAmp = Math.min(1.0, noiseAmp + 0.20);
                wireAmp = Math.min(1.0, wireAmp + 0.14);
            }

            double tone = (0.72 * Math.sin(ph1 * Oscillators.TWO_PI) + 0.28 * Math.sin(ph2 * Oscillators.TWO_PI)) * toneAmp;
            double s = snareBody * 1.24 * noiseAmp + snareWire * 0.34 * wireAmp + tone * 0.58;
            pcm[i] = ParamValidation.sanitizeSample((float) Math.tanh(s * 1.18) * 0.88f);

            ph1 += toneHz / sampleRate;
            ph2 += (toneHz * 1.6585) / sampleRate;
            if (ph1 >= 1.0) ph1 -= 1.0;
            if (ph2 >= 1.0) ph2 -= 1.0;
            noiseAmp *= noiseCoeff;
            wireAmp *= wireCoeff;
            toneAmp *= toneCoeff;
        }
        applyMicroFadeOut(pcm, Math.min(64, frames));
        return SampleData.mono(spec.id(), pcm, sampleRate, spec.rootMidiNote());
    }

    private static SampleData generateMetallicHat(ProceduralAssetSpec spec, int sampleRate, int frames) {
        double decaySec = spec.param("decayMs", 44.0) * 0.001;
        double hpfHz = spec.param("hpfHz", 4400.0);
        double lpfHz = spec.param("lpfHz", 10200.0);
        double metalMix = spec.param("metalMix", 0.45);
        double noiseMix = 1.0 - metalMix;

        float[] pcm = new float[frames];
        DeterministicRng rng = new DeterministicRng(spec.seed() ^ 0x43484154L);
        TptSvfFilter hpf = new TptSvfFilter();
        TptSvfFilter lpf = new TptSvfFilter();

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
            float src = (float) (metal * metalMix + rng.nextBipolarFloat() * noiseMix);
            float high = hpf.processSample(src, FilterMode.HPF12, hpfHz, 0.82, sampleRate);
            float silky = lpf.processSample(high, FilterMode.LPF12, lpfHz, 0.72, sampleRate);
            pcm[i] = ParamValidation.sanitizeSample(silky * (float) amp * 0.94f);
            amp *= ampCoeff;
        }
        applyMicroFadeOut(pcm, Math.min(64, frames));
        return SampleData.mono(spec.id(), pcm, sampleRate, spec.rootMidiNote());
    }

    private static SampleData generateNoiseSweep(ProceduralAssetSpec spec, int sampleRate, int frames) {
        double startHz = spec.param("startHz", 320.0);
        double endHz = spec.param("endHz", 7680.0);
        double resonanceQ = spec.param("resonanceQ", 2.2);
        double gain = spec.param("gain", 0.44);

        float[] pcmL = new float[frames];
        float[] pcmR = new float[frames];
        DeterministicRng rng = new DeterministicRng(spec.seed() ^ 0x41555854L);
        TptSvfFilter filtL = new TptSvfFilter();
        TptSvfFilter filtR = new TptSvfFilter();
        double ratio = endHz / Math.max(20.0, startHz);

        for (int i = 0; i < frames; i++) {
            double t = i / (double) frames;
            double env = Math.sin(Math.PI * t) * Math.pow(t, 0.5);
            double fc = startHz * Math.pow(ratio, t);
            float nL = rng.nextBipolarFloat();
            float nR = rng.nextBipolarFloat();
            pcmL[i] = ParamValidation.sanitizeSample(
                    filtL.processSample(nL, FilterMode.BPF12, fc, resonanceQ, sampleRate) * (float) (env * gain));
            pcmR[i] = ParamValidation.sanitizeSample(
                    filtR.processSample(nR, FilterMode.BPF12, fc * 1.04, resonanceQ, sampleRate) * (float) (env * gain));
        }
        return SampleData.stereo(spec.id(), pcmL, pcmR, sampleRate, spec.rootMidiNote());
    }

    private static void applyMicroFadeOut(float[] pcm, int fadeSamples) {
        int start = pcm.length - fadeSamples;
        for (int i = 0; i < fadeSamples; i++) {
            pcm[start + i] *= (float) (fadeSamples - 1 - i) / Math.max(1, fadeSamples);
        }
    }
}
