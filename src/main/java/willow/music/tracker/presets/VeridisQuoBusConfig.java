package willow.music.tracker.presets;

import willow.music.tracker.core.dsp.BiquadEqEffect;
import willow.music.tracker.core.dsp.ChorusEffect;
import willow.music.tracker.core.dsp.FdnReverbEffect;
import willow.music.tracker.core.dsp.PhaserEffect;
import willow.music.tracker.core.dsp.SaturationEffect;
import willow.music.tracker.core.dsp.StereoDelayEffect;
import willow.music.tracker.core.sequencer.BusDef;

import java.util.List;

/**
 * Isolated 5-Bus DSP chain definitions for the Veridis Quo sound-design architecture (v7 — Clean Role Separation).
 *
 * <p>Eliminates the overlapping 350 Hz notch and 175 Hz boost across all 4 melodic buses so every
 * instrument occupies its natural frequency pocket without hollowing 250–500 Hz, and balances the
 * Modulation bus Phaser/Reverb so Breakdown stereo correlation sits right near the reference (~0.73).
 */
public final class VeridisQuoBusConfig {

    public static final String BUS_MELODY = "melody";
    public static final String BUS_HARMONY = "harmony";
    public static final String BUS_BASS = "bass";
    public static final String BUS_MODULATION = "modulation";
    public static final String BUS_RHYTHM = "rhythm";

    private VeridisQuoBusConfig() {
    }

    public static List<BusDef> fiveIsolatedBuses(double bpm) {
        // Foreground Lead: clean HPF only (no 340 Hz notch!), intimate Chorus + Delay + silky Reverb
        BusDef melody = new BusDef(0, BUS_MELODY, 1.0f, List.of(
                () -> BiquadEqEffect.hpf(160.0f),
                () -> BiquadEqEffect.lpf(10500.0f),
                () -> new ChorusEffect(0.24f, 16.5f, 2.2f, 0.25f, 0.25),
                () -> StereoDelayEffect.bpmSynced(bpm, 0.75, 0.5, 0.30f, 6400.0f, 0.20f, true),
                () -> new FdnReverbEffect(2.8f, 0.28f, 0.28f)
        ));

        // Midground Cathedral Pipes: clean natural midrange (no 175 Hz pileup, no 350 Hz hole!)
        BusDef harmony = new BusDef(1, BUS_HARMONY, 1.0f, List.of(
                () -> BiquadEqEffect.hpf(55.0f),
                () -> BiquadEqEffect.lpf(9200.0f),
                () -> new ChorusEffect(0.19f, 20.0f, 2.4f, 0.30f, 0.26),
                () -> new FdnReverbEffect(3.4f, 0.28f, 0.34f)
        ));

        // Solid Analog Bass Anchor: warm saturation + open 1.35 kHz LPF (preserves 250-500 Hz warmth!)
        BusDef bass = new BusDef(2, BUS_BASS, 1.0f, List.of(
                () -> new SaturationEffect(1.28f, 0.24f, true),
                () -> BiquadEqEffect.lpf(1350.0f)
        ));

        // Balanced Modulation Horizon (Juno-60 Arp + Prophet-5 Pad): controlled Phaser (fb=0.40, wet=0.48)
        // preserves center focus (Breakdown L/R corr ~0.73, Side/Mid ~-8 dB) and sub-octave Arp warmth!
        BusDef modulation = new BusDef(3, BUS_MODULATION, 1.0f, List.of(
                () -> BiquadEqEffect.hpf(42.0f),
                () -> BiquadEqEffect.lpf(6800.0f),
                () -> new PhaserEffect(8, 0.16f, 280.0f, 3800.0f, 0.40f, 0.48f, 1.0 / 7.0),
                () -> StereoDelayEffect.bpmSynced(bpm, 0.5, 0.75, 0.30f, 5400.0f, 0.16f, true),
                () -> new FdnReverbEffect(3.1f, 0.32f, 0.24f)
        ));

        // Uncompressed French House Drums with solid 52 Hz sub support & silky 9.2 kHz hat ceiling
        BusDef rhythm = new BusDef(4, BUS_RHYTHM, 1.0f, List.of(
                () -> BiquadEqEffect.peaking(51.5f, 1.20f, 3.1f),
                () -> BiquadEqEffect.lpf(9200.0f)
        ));

        return List.of(melody, harmony, bass, modulation, rhythm);
    }
}
