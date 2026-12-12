package willow.music.tracker.model;

import willow.music.tracker.core.instrument.ParamValidation;

import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Pure declarative recipe for load/compile-time deterministic procedural PCM generation (M4 §6.2).
 *
 * <p>No executable code or class names are allowed; only controlled generator IDs implemented in Core.
 */
public final class ProceduralAssetSpec {

    public static final String GEN_PITCH_SWEPT_KICK = "pitch-swept-kick";
    public static final String GEN_VINTAGE_SNARE = "vintage-snare";
    public static final String GEN_METALLIC_HAT = "metallic-hat";
    public static final String GEN_NOISE_SWEEP = "noise-sweep";

    public static final double MAX_DURATION_MS = 10_000.0;
    public static final int MAX_PARAMETERS = 32;

    private final String id;
    private final String generator;
    private final int generatorVersion;
    private final long seed;
    private final double durationMs;
    private final int rootMidiNote;
    private final Map<String, Double> parameters;

    public ProceduralAssetSpec(
            String id,
            String generator,
            int generatorVersion,
            long seed,
            double durationMs,
            int rootMidiNote,
            Map<String, Double> parameters) {
        this.id = ParamValidation.requireNonBlank("id", id);
        this.generator = ParamValidation.requireNonBlank("generator", generator);
        this.generatorVersion = ParamValidation.requireRange("generatorVersion", generatorVersion, 1, 100);
        this.seed = seed;
        this.durationMs = ParamValidation.requireFiniteInRange("durationMs", durationMs, 5.0, MAX_DURATION_MS);
        this.rootMidiNote = ParamValidation.requireRange("rootMidiNote", rootMidiNote, 0, 127);

        TreeMap<String, Double> sorted = new TreeMap<>();
        if (parameters != null) {
            if (parameters.size() > MAX_PARAMETERS) {
                throw new IllegalArgumentException("Too many procedural asset parameters: " + parameters.size());
            }
            for (Map.Entry<String, Double> entry : parameters.entrySet()) {
                String k = ParamValidation.requireNonBlank("parameterKey", entry.getKey());
                Double v = Objects.requireNonNull(entry.getValue(), "parameterValue:" + k);
                if (!Double.isFinite(v)) {
                    throw new IllegalArgumentException("Non-finite procedural parameter " + k + "=" + v);
                }
                sorted.put(k, v);
            }
        }
        this.parameters = Collections.unmodifiableMap(sorted);
        validateKnownGenerator(this.generator, this.generatorVersion, this.parameters);
    }

    private static void validateKnownGenerator(String gen, int version, Map<String, Double> p) {
        switch (gen) {
            case GEN_PITCH_SWEPT_KICK -> {
                if (version != 1) throw new IllegalArgumentException("Unsupported kick generator version: " + version);
                checkOptional(p, "startHz", 30.0, 2000.0);
                checkOptional(p, "endHz", 20.0, 400.0);
                checkOptional(p, "glideMs", 1.0, 500.0);
                checkOptional(p, "decayMs", 10.0, 3000.0);
                checkOptional(p, "clickGain", 0.0, 1.0);
                checkOptional(p, "punchHz", 30.0, 300.0);
                checkOptional(p, "punchGain", 0.0, 1.0);
                checkOptional(p, "drive", 0.5, 4.0);
            }
            case GEN_VINTAGE_SNARE -> {
                if (version != 1) throw new IllegalArgumentException("Unsupported snare generator version: " + version);
                checkOptional(p, "toneHz", 80.0, 600.0);
                checkOptional(p, "bodyHz", 400.0, 6000.0);
                checkOptional(p, "wireLowHz", 1000.0, 8000.0);
                checkOptional(p, "wireHighHz", 2000.0, 16000.0);
                checkOptional(p, "decayMs", 20.0, 1500.0);
                checkOptional(p, "toneDecayMs", 10.0, 500.0);
            }
            case GEN_METALLIC_HAT -> {
                if (version != 1) throw new IllegalArgumentException("Unsupported hat generator version: " + version);
                checkOptional(p, "decayMs", 10.0, 2000.0);
                checkOptional(p, "hpfHz", 1000.0, 12000.0);
                checkOptional(p, "lpfHz", 3000.0, 18000.0);
                checkOptional(p, "metalMix", 0.0, 1.0);
            }
            case GEN_NOISE_SWEEP -> {
                if (version != 1) throw new IllegalArgumentException("Unsupported noise-sweep generator version: " + version);
                checkOptional(p, "startHz", 40.0, 10000.0);
                checkOptional(p, "endHz", 40.0, 16000.0);
                checkOptional(p, "resonanceQ", 0.5, 10.0);
                checkOptional(p, "gain", 0.0, 2.0);
            }
            default -> throw new IllegalArgumentException("Unknown procedural generator: " + gen);
        }
    }

    private static void checkOptional(Map<String, Double> p, String key, double min, double max) {
        Double v = p.get(key);
        if (v != null) {
            ParamValidation.requireFiniteInRange(key, v, min, max);
        }
    }

    public String id() { return id; }
    public String generator() { return generator; }
    public int generatorVersion() { return generatorVersion; }
    public long seed() { return seed; }
    public double durationMs() { return durationMs; }
    public int rootMidiNote() { return rootMidiNote; }
    public Map<String, Double> parameters() { return parameters; }

    public double param(String key, double defaultValue) {
        return parameters.getOrDefault(key, defaultValue);
    }

    /**
     * Canonical cache key covering generator ID, version, normalized parameters, seed, and sample rate.
     */
    public String cacheKey(int sampleRate) {
        StringBuilder sb = new StringBuilder(128);
        sb.append(generator).append("@v").append(generatorVersion)
                .append("|sr=").append(sampleRate)
                .append("|seed=").append(seed)
                .append("|dur=").append(Double.doubleToLongBits(durationMs))
                .append("|root=").append(rootMidiNote);
        for (Map.Entry<String, Double> e : parameters.entrySet()) {
            sb.append('|').append(e.getKey()).append('=').append(Double.doubleToLongBits(e.getValue()));
        }
        return sb.toString();
    }

    public static ProceduralAssetSpec kick(String id, long seed, double startHz, double endHz, double glideMs, double decayMs) {
        return new ProceduralAssetSpec(
                id, GEN_PITCH_SWEPT_KICK, 1, seed, 460.0, 36,
                Map.of("startHz", startHz, "endHz", endHz, "glideMs", glideMs, "decayMs", decayMs));
    }

    public static ProceduralAssetSpec snare(String id, long seed) {
        return new ProceduralAssetSpec(
                id, GEN_VINTAGE_SNARE, 1, seed, 320.0, 38,
                Map.of("toneHz", 205.0, "bodyHz", 1800.0, "wireLowHz", 3400.0, "wireHighHz", 7200.0, "decayMs", 135.0));
    }

    public static ProceduralAssetSpec closedHat(String id, long seed) {
        return new ProceduralAssetSpec(
                id, GEN_METALLIC_HAT, 1, seed, 130.0, 42,
                Map.of("decayMs", 44.0, "hpfHz", 4400.0, "lpfHz", 10200.0, "metalMix", 0.45));
    }

    public static ProceduralAssetSpec openHat(String id, long seed) {
        return new ProceduralAssetSpec(
                id, GEN_METALLIC_HAT, 1, seed, 500.0, 46,
                Map.of("decayMs", 245.0, "hpfHz", 4500.0, "lpfHz", 11000.0, "metalMix", 0.45));
    }

    public static ProceduralAssetSpec noiseSweep(String id, long seed, double durationMs, double startHz, double endHz) {
        return new ProceduralAssetSpec(
                id, GEN_NOISE_SWEEP, 1, seed, durationMs, 60,
                Map.of("startHz", startHz, "endHz", endHz, "resonanceQ", 2.2, "gain", 0.44));
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof ProceduralAssetSpec that
                && generatorVersion == that.generatorVersion
                && seed == that.seed
                && Double.compare(durationMs, that.durationMs) == 0
                && rootMidiNote == that.rootMidiNote
                && id.equals(that.id)
                && generator.equals(that.generator)
                && parameters.equals(that.parameters);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, generator, generatorVersion, seed, durationMs, rootMidiNote, parameters);
    }
}
