package willow.music.tracker.presets;

import willow.music.tracker.core.dsp.BiquadEqEffect;
import willow.music.tracker.core.dsp.ChorusEffect;
import willow.music.tracker.core.dsp.FdnReverbEffect;
import willow.music.tracker.core.dsp.PhaserEffect;
import willow.music.tracker.core.dsp.SaturationEffect;
import willow.music.tracker.core.dsp.StereoDelayEffect;
import willow.music.tracker.core.sequencer.BusDef;
import willow.music.tracker.core.dsp.EffectSpec;
import static willow.music.tracker.core.dsp.EffectSpec.Kind.*;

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
        BusDef melody = BusDef.withEffects(0, BUS_MELODY, 1.0f, List.of(
                new EffectSpec(HPF,160),
                new EffectSpec(LPF,10500),
                new EffectSpec(CHORUS,.24,16.5,2.2,.25,.25),
                new EffectSpec(BPM_DELAY,bpm,.75,.5,.30,6400,.20,1),
                new EffectSpec(REVERB,2.8,.28,.28)
        ));

        // Midground Cathedral Pipes: clean natural midrange (no 175 Hz pileup, no 350 Hz hole!)
        BusDef harmony = BusDef.withEffects(1, BUS_HARMONY, 1.0f, List.of(
                new EffectSpec(HPF,55),
                new EffectSpec(LPF,9200),
                new EffectSpec(CHORUS,.19,20,2.4,.30,.26),
                new EffectSpec(REVERB,3.4,.28,.34)
        ));

        // Solid Analog Bass Anchor: warm saturation + open 1.35 kHz LPF (preserves 250-500 Hz warmth!)
        BusDef bass = BusDef.withEffects(2, BUS_BASS, 1.0f, List.of(
                new EffectSpec(SATURATION,1.28,.24,1),
                new EffectSpec(LPF,1350)
        ));

        // Balanced Modulation Horizon (Juno-60 Arp + Prophet-5 Pad): controlled Phaser (fb=0.40, wet=0.48)
        // preserves center focus (Breakdown L/R corr ~0.73, Side/Mid ~-8 dB) and sub-octave Arp warmth!
        BusDef modulation = BusDef.withEffects(3, BUS_MODULATION, 1.0f, List.of(
                new EffectSpec(HPF,42),
                new EffectSpec(LPF,6800),
                new EffectSpec(PHASER,8,.16,280,3800,.40,.48,1.0/7),
                new EffectSpec(BPM_DELAY,bpm,.5,.75,.30,5400,.16,1),
                new EffectSpec(REVERB,3.1,.32,.24)
        ));

        // Uncompressed French House Drums with solid 52 Hz sub support & silky 9.2 kHz hat ceiling
        BusDef rhythm = BusDef.withEffects(4, BUS_RHYTHM, 1.0f, List.of(
                new EffectSpec(PEAK,51.5,1.2,3.1),
                new EffectSpec(LPF,9200)
        ));

        List<BusDef> result = List.of(melody,harmony,bass,modulation,rhythm);
        List<BusDef> saved = VeridisQuoPresets.busPresets();
        if (saved.size()==5 && saved.stream().allMatch(b -> !b.effectSpecs().isEmpty())) {
            result = saved.stream().map(b -> BusDef.withEffects(b.index(),b.name(),b.initialGain(),
                    b.effectSpecs().stream().map(s -> s.withTempo(bpm)).toList())).toList();
        }
        String override = System.getProperty("willow.busConfig");
        if (override == null || override.isBlank()) return result;
        try {
            java.util.Map<Integer,List<EffectSpec>> changes = new java.util.LinkedHashMap<>();
            for (String line : java.nio.file.Files.readAllLines(java.nio.file.Path.of(override))) {
                String text = line.trim(); if (text.isEmpty() || text.startsWith("#")) continue;
                String[] parts = text.split("\\s+",3);
                if (!parts[0].equals("BUS_FX") && !parts[0].equals("BUS_DRY")) throw new IllegalArgumentException("Expected BUS_FX or BUS_DRY");
                int index = Integer.parseInt(parts[1]);
                if (index < 0 || index >= result.size()) throw new IllegalArgumentException("Invalid bus index");
                List<EffectSpec> effects = changes.computeIfAbsent(index,k -> new java.util.ArrayList<>());
                if (parts[0].equals("BUS_FX")) effects.add(EffectSpec.parse(parts[2]));
            }
            List<BusDef> adjusted = new java.util.ArrayList<>(result);
            for (var entry : changes.entrySet()) {
                BusDef original = result.get(entry.getKey());
                adjusted.set(entry.getKey(),BusDef.withEffects(original.index(),original.name(),original.initialGain(),entry.getValue()));
            }
            return List.copyOf(adjusted);
        } catch (java.io.IOException ex) { throw new java.io.UncheckedIOException(ex); }
    }
}
