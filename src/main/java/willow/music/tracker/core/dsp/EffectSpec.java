package willow.music.tracker.core.dsp;

import java.util.Arrays;
import java.util.Locale;
import java.util.Objects;

/** Editable, serializable load-time description; every bus creates its own DSP instances. */
public final class EffectSpec {
    public enum Kind {
        HPF(1), LPF(1), PEAK(3), CHORUS(5), BPM_DELAY(7), REVERB(3), PHASER(7), SATURATION(3), BALANCE(1), ROOM(7);
        private final int parameters;
        Kind(int parameters) { this.parameters = parameters; }
        public int parameterCount() { return parameters; }
    }
    private final Kind kind;
    private final double[] parameters;
    public EffectSpec(Kind kind, double... parameters) {
        this.kind = Objects.requireNonNull(kind);
        if (parameters.length != kind.parameterCount()) throw new IllegalArgumentException(kind + " requires " + kind.parameterCount() + " parameters");
        this.parameters = parameters.clone();
        if (kind == Kind.PHASER && parameters[0] != Math.rint(parameters[0])) throw new IllegalArgumentException("Phaser stages must be an integer");
        for (double value : parameters) if (!Double.isFinite(value)) throw new IllegalArgumentException("Non-finite effect parameter");
        if ((kind == Kind.BPM_DELAY && parameters[6] != 0 && parameters[6] != 1)
                || (kind == Kind.SATURATION && parameters[2] != 0 && parameters[2] != 1)) throw new IllegalArgumentException("Boolean effect parameter must be 0 or 1");
        create(); // Existing DSP constructors validate all ranges at load/edit time.
    }
    public Kind kind() { return kind; }
    public double parameter(int index) { return parameters[index]; }
    public int parameterCount() { return parameters.length; }
    private float f(int index) { return (float) parameters[index]; }
    public AudioEffect create() {
        return switch (kind) {
            case HPF -> BiquadEqEffect.hpf(f(0));
            case LPF -> BiquadEqEffect.lpf(f(0));
            case PEAK -> BiquadEqEffect.peaking(f(0),f(1),f(2));
            case CHORUS -> new ChorusEffect(f(0),f(1),f(2),f(3),parameters[4]);
            case BPM_DELAY -> StereoDelayEffect.bpmSynced(parameters[0],parameters[1],parameters[2],f(3),f(4),f(5),parameters[6] != 0);
            case REVERB -> new FdnReverbEffect(f(0),f(1),f(2));
            case PHASER -> new PhaserEffect((int) parameters[0],f(1),f(2),f(3),f(4),f(5),parameters[6]);
            case SATURATION -> new SaturationEffect(f(0),f(1),parameters[2] != 0);
            case BALANCE -> new StereoBalanceEffect(f(0));
            case ROOM -> new RoomReverbEffect(f(0),f(1),f(2),f(3),f(4),f(5),f(6));
        };
    }
    public EffectSpec withTempo(double bpm) {
        if (kind != Kind.BPM_DELAY) return this;
        double[] copy = parameters.clone(); copy[0] = bpm; return new EffectSpec(kind,copy);
    }
    public static EffectSpec parse(String text) {
        String[] tokens = text.trim().split("\\s+");
        Kind kind = Kind.valueOf(tokens[0].toUpperCase(Locale.ROOT));
        double[] p = new double[tokens.length - 1];
        for (int i=0;i<p.length;i++) p[i] = Double.parseDouble(tokens[i+1]);
        return new EffectSpec(kind,p);
    }
    @Override public String toString() {
        StringBuilder out = new StringBuilder(kind.name());
        for (double p : parameters) out.append(' ').append(Double.toString(p));
        return out.toString();
    }
    @Override public boolean equals(Object other) { return other instanceof EffectSpec e && kind == e.kind && Arrays.equals(parameters,e.parameters); }
    @Override public int hashCode() { return 31 * kind.hashCode() + Arrays.hashCode(parameters); }
}
