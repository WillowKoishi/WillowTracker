package willow.music.tracker.core.dsp;

import willow.music.tracker.core.instrument.ParamValidation;

import java.util.Arrays;
import java.util.Locale;
import java.util.Objects;

/**
 * Pure declarative, serializable bus effect descriptor with full parameter range validation.
 *
 * <p>Does NOT instantiate runtime DSP objects; real {@code AudioEffect} instantiation happens in
 * Core's {@code EffectFactory} so Model has zero dependency on runtime DSP implementations.
 */
public final class EffectSpec {

    public enum Kind {
        HPF(1, 1, -1),
        LPF(2, 1, -1),
        PEAK(3, 3, -1),
        CHORUS(4, 5, 3),
        BPM_DELAY(5, 7, 5),
        REVERB(6, 3, 2),
        PHASER(7, 7, 5),
        SATURATION(8, 3, 1),
        BALANCE(9, 1, -1),
        ROOM(10, 7, 2);

        private final int wireId;
        private final int parameters;
        private final int wetParameterIndex;

        Kind(int wireId, int parameters, int wetParameterIndex) {
            this.wireId = wireId;
            this.parameters = parameters;
            this.wetParameterIndex = wetParameterIndex;
        }

        public int wireId() { return wireId; }
        public int parameterCount() { return parameters; }
        public int wetParameterIndex() { return wetParameterIndex; }
        public boolean supportsWetModulation() { return wetParameterIndex >= 0; }

        public static Kind fromWireId(int wireId) {
            for (Kind k : values()) {
                if (k.wireId == wireId) return k;
            }
            throw new IllegalArgumentException("Unknown EffectSpec.Kind wireId: " + wireId);
        }
    }

    private final String id;
    private final Kind kind;
    private final double[] parameters;

    public EffectSpec(Kind kind, double... parameters) {
        this("", kind, parameters);
    }

    public EffectSpec(String id, Kind kind, double... parameters) {
        this.id = id == null ? "" : id.trim();
        this.kind = Objects.requireNonNull(kind, "kind");
        if (parameters == null || parameters.length != kind.parameterCount()) {
            throw new IllegalArgumentException(kind + " requires " + kind.parameterCount() + " parameters");
        }
        this.parameters = parameters.clone();
        validateParameters(kind, this.parameters);
    }

    private static void validateParameters(Kind kind, double[] p) {
        for (double value : p) {
            if (!Double.isFinite(value)) {
                throw new IllegalArgumentException("Non-finite effect parameter");
            }
        }
        switch (kind) {
            case HPF, LPF -> ParamValidation.requireFiniteInRange("freqHz", (float) p[0], 20.0f, 20_000.0f);
            case PEAK -> {
                ParamValidation.requireFiniteInRange("freqHz", (float) p[0], 20.0f, 20_000.0f);
                ParamValidation.requireFiniteInRange("q", (float) p[1], 0.1f, 12.0f);
                ParamValidation.requireFiniteInRange("gainDb", (float) p[2], -24.0f, 24.0f);
            }
            case CHORUS -> {
                float baseDelayMs = ParamValidation.requireFiniteInRange("baseDelayMs", (float) p[1], 2.0f, 50.0f);
                ParamValidation.requireFiniteInRange("rateHz", (float) p[0], 0.05f, 10.0f);
                ParamValidation.requireFiniteInRange("depthMs", (float) p[2], 0.0f, baseDelayMs - 0.5f);
                ParamValidation.requireFiniteInRange("wet", (float) p[3], 0.0f, 1.0f);
                ParamValidation.requireFiniteInRange("stereoPhaseOffset", p[4], 0.0, 0.5);
            }
            case BPM_DELAY -> {
                ParamValidation.requireFiniteInRange("bpm", p[0], 20.0, 400.0);
                ParamValidation.requireFiniteInRange("beatsLeft", p[1], 0.0001, 16.0);
                ParamValidation.requireFiniteInRange("beatsRight", p[2], 0.0001, 16.0);
                ParamValidation.requireFiniteInRange("feedback", (float) p[3], 0.0f, 0.90f);
                ParamValidation.requireFiniteInRange("dampingHz", (float) p[4], 200.0f, 20_000.0f);
                ParamValidation.requireFiniteInRange("wet", (float) p[5], 0.0f, 1.0f);
                if (p[6] != 0.0 && p[6] != 1.0) {
                    throw new IllegalArgumentException("Boolean effect parameter must be 0 or 1");
                }
            }
            case REVERB -> {
                ParamValidation.requireFiniteInRange("decaySeconds", (float) p[0], 0.1f, 10.0f);
                ParamValidation.requireFiniteInRange("damping", (float) p[1], 0.05f, 0.90f);
                ParamValidation.requireFiniteInRange("wet", (float) p[2], 0.0f, 1.0f);
            }
            case PHASER -> {
                if (p[0] != Math.rint(p[0])) {
                    throw new IllegalArgumentException("Phaser stages must be an integer");
                }
                int stages = (int) p[0];
                if (stages != 4 && stages != 6 && stages != 8) {
                    throw new IllegalArgumentException("Phaser stages must be 4, 6, or 8, got: " + stages);
                }
                ParamValidation.requireFiniteInRange("rateHz", (float) p[1], 0.02f, 15.0f);
                float minHz = ParamValidation.requireFiniteInRange("minFreqHz", (float) p[2], 40.0f, 10_000.0f);
                ParamValidation.requireFiniteInRange("maxFreqHz", (float) p[3], minHz + 10.0f, 16_000.0f);
                ParamValidation.requireFiniteInRange("feedback", (float) p[4], -0.85f, 0.85f);
                ParamValidation.requireFiniteInRange("wet", (float) p[5], 0.0f, 1.0f);
                ParamValidation.requireFiniteInRange("stereoPhaseOffset", p[6], 0.0, 0.5);
            }
            case SATURATION -> {
                ParamValidation.requireFiniteInRange("drive", (float) p[0], 1.0f, 10.0f);
                ParamValidation.requireFiniteInRange("wet", (float) p[1], 0.0f, 1.0f);
                if (p[2] != 0.0 && p[2] != 1.0) {
                    throw new IllegalArgumentException("Boolean effect parameter must be 0 or 1");
                }
            }
            case BALANCE -> ParamValidation.requireFiniteInRange("balance", (float) p[0], -0.95f, 0.95f);
            case ROOM -> {
                ParamValidation.requireFiniteInRange("decaySeconds", (float) p[0], 0.1f, 10.0f);
                ParamValidation.requireFiniteInRange("damping", (float) p[1], 0.05f, 0.90f);
                ParamValidation.requireFiniteInRange("wet", (float) p[2], 0.0f, 1.0f);
                ParamValidation.requireFiniteInRange("predelayMs", (float) p[3], 0.0f, 100.0f);
                ParamValidation.requireFiniteInRange("earlyLevel", (float) p[4], 0.0f, 1.0f);
                ParamValidation.requireFiniteInRange("roomSize", (float) p[5], 0.3f, 3.0f);
                ParamValidation.requireFiniteInRange("spread", (float) p[6], 0.0f, 1.0f);
            }
        }
    }

    public String id() { return id; }
    public Kind kind() { return kind; }
    public double parameter(int index) { return parameters[index]; }
    public int parameterCount() { return parameters.length; }
    public double[] parametersCopy() { return parameters.clone(); }

    public EffectSpec withId(String newId) {
        return new EffectSpec(newId, kind, parameters);
    }

    public EffectSpec withParameter(int index, double value) {
        double[] copy = parameters.clone();
        copy[index] = value;
        return new EffectSpec(id, kind, copy);
    }

    public EffectSpec withTempo(double bpm) {
        if (kind != Kind.BPM_DELAY) return this;
        double[] copy = parameters.clone();
        copy[0] = bpm;
        return new EffectSpec(id, kind, copy);
    }

    public static EffectSpec parse(String text) {
        String[] tokens = text.trim().split("\\s+");
        if (tokens.length < 2) {
            throw new IllegalArgumentException("Malformed EffectSpec: " + text);
        }
        String first = tokens[0];
        String id = "";
        int startIdx = 0;
        if (first.startsWith("@") && first.length() > 1) {
            id = first.substring(1);
            startIdx = 1;
        }
        Kind kind = Kind.valueOf(tokens[startIdx].toUpperCase(Locale.ROOT));
        double[] p = new double[tokens.length - startIdx - 1];
        for (int i = 0; i < p.length; i++) {
            p[i] = Double.parseDouble(tokens[startIdx + 1 + i]);
        }
        return new EffectSpec(id, kind, p);
    }

    @Override
    public String toString() {
        StringBuilder out = new StringBuilder();
        if (!id.isEmpty()) {
            out.append('@').append(id).append(' ');
        }
        out.append(kind.name());
        for (double p : parameters) {
            out.append(' ').append(Double.toString(p));
        }
        return out.toString();
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof EffectSpec e
                && id.equals(e.id)
                && kind == e.kind
                && Arrays.equals(parameters, e.parameters);
    }

    @Override
    public int hashCode() {
        int h = Objects.hash(id, kind);
        return 31 * h + Arrays.hashCode(parameters);
    }
}
