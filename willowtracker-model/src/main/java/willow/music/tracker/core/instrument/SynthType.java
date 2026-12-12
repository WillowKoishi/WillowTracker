package willow.music.tracker.core.instrument;

/**
 * Synthesis engine type selected by an {@link InstrumentDef}.
 */
public enum SynthType {
    /** Foundation M1 single-oscillator + ADSR voice. */
    BASIC,
    /** 6-Operator DAG Phase Modulation / FM synthesizer (M2). */
    FM,
    /** 3-Oscillator Subtractive synthesizer with per-voice TPT SVF (M3). */
    SUBTRACTIVE,
    /** Memory-resident PCM mono/stereo sampler with Hermite interpolation & loop points (M3). */
    SAMPLER,
    /** Future Composer instrument with wave and pitch scripts. */
    FC14
}
