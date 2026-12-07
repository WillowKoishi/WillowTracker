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
 * Isolated 5-Bus DSP chain definitions for the Veridis Quo sound-design architecture (v6 — Round-3 Clean Spatial Staging).
 *
 * <p>Removes crude high-shelf EQ makeup and heavy rhythm compression so each synthesizer's natively
 * generated harmonics and drum/bass transients shine cleanly with clear front-to-back spatial depth:
 * <ul>
 *   <li>Melody (Foreground): intimate Chorus + crisp BPM Delay + tight silky Reverb</li>
 *   <li>Harmony (Midground): warmer cathedral Chorus + deeper Reverb</li>
 *   <li>Bass (Center Anchor): warm asymmetric analog saturation + clean LPF</li>
 *   <li>Modulation (Wide Horizon): sweeping 8-stage Phaser (260–5400 Hz) + bright Delay + airy Reverb</li>
 *   <li>Rhythm (Uncompressed Transients): pure transient punch without bus squashing</li>
 * </ul>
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
        // Foreground Lead: no artificial high-shelf EQ; open ceiling lets native DX7 upper partials sing
        BusDef melody = new BusDef(0, BUS_MELODY, 1.0f, List.of(
                () -> BiquadEqEffect.hpf(160.0f),
                () -> BiquadEqEffect.peaking(340.0f, 0.90f, -1.5f),
                () -> BiquadEqEffect.lpf(10500.0f),
                () -> new ChorusEffect(0.24f, 16.5f, 2.2f, 0.26f, 0.25),
                () -> StereoDelayEffect.bpmSynced(bpm, 0.75, 0.5, 0.32f, 6400.0f, 0.20f, true),
                () -> new FdnReverbEffect(2.8f, 0.28f, 0.27f)
        ));

        // Midground Cathedral Pipes: subtle low-mid clarity + deeper lush space behind the lead
        BusDef harmony = new BusDef(1, BUS_HARMONY, 1.0f, List.of(
                () -> BiquadEqEffect.hpf(55.0f),
                () -> BiquadEqEffect.peaking(175.0f, 0.85f, 2.2f),
                () -> BiquadEqEffect.peaking(350.0f, 0.90f, -1.8f),
                () -> BiquadEqEffect.lpf(9400.0f),
                () -> new ChorusEffect(0.19f, 20.5f, 2.5f, 0.32f, 0.27),
                () -> new FdnReverbEffect(3.5f, 0.27f, 0.35f)
        ));

        // Solid Analog Bass Anchor
        BusDef bass = new BusDef(2, BUS_BASS, 1.0f, List.of(
                () -> new SaturationEffect(1.36f, 0.26f, true),
                () -> BiquadEqEffect.peaking(165.0f, 0.85f, 1.8f),
                () -> BiquadEqEffect.peaking(360.0f, 1.0f, -1.5f),
                () -> BiquadEqEffect.lpf(1100.0f)
        ));

        // Wide Airy Modulation Horizon (Juno-60 Arp + Prophet-5 Phaser Pad)
        BusDef modulation = new BusDef(3, BUS_MODULATION, 1.0f, List.of(
                () -> BiquadEqEffect.peaking(175.0f, 0.85f, 1.8f),
                () -> BiquadEqEffect.peaking(340.0f, 0.90f, -1.4f),
                () -> BiquadEqEffect.lpf(7200.0f),
                () -> new PhaserEffect(8, 0.16f, 260.0f, 4400.0f, 0.63f, 0.68f, 1.0 / 7.0),
                () -> StereoDelayEffect.bpmSynced(bpm, 0.5, 0.75, 0.36f, 6000.0f, 0.25f, true),
                () -> new FdnReverbEffect(3.7f, 0.26f, 0.35f)
        ));

        // Uncompressed French House Drums — preserves full natural kick/snare/hat transient elasticity!
        BusDef rhythm = new BusDef(4, BUS_RHYTHM, 1.0f, List.of(
                () -> BiquadEqEffect.peaking(51.5f, 1.20f, 3.3f),
                () -> BiquadEqEffect.peaking(180.0f, 0.95f, 1.6f)
        ));

        return List.of(melody, harmony, bass, modulation, rhythm);
    }
}
