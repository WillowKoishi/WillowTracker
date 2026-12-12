package willow.music.tracker.presets;

import willow.music.tracker.codec.TextModuleCodec;
import willow.music.tracker.core.instrument.InstrumentDef;
import willow.music.tracker.core.sequencer.ModuleData;
import willow.music.tracker.core.sequencer.TrackDef;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

/** Editable sound design settings for the Veridis Quo preset. */
public final class VeridisQuoPresets {
    private static final ModuleData BANK = loadBank();

    private VeridisQuoPresets() {
    }

    private static ModuleData loadBank() {
        String override = System.getProperty("willow.presetBank");
        if (override != null && !override.isBlank()) {
            try { return TextModuleCodec.decode(java.nio.file.Files.readString(java.nio.file.Path.of(override))); }
            catch (IOException ex) { throw new UncheckedIOException(ex); }
        }
        try (InputStream input = VeridisQuoPresets.class.getResourceAsStream("veridis_quo.wtk.txt")) {
            if (input == null) {
                throw new IllegalStateException("Missing Veridis Quo preset resource");
            }
            return TextModuleCodec.decode(new String(input.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static InstrumentDef instrument(String id) {
        return BANK.instruments().get(id);
    }

    public static InstrumentDef fmFlute() {
        return instrument("vq_fm_flute");
    }

    public static InstrumentDef fmPipes() {
        return instrument("vq_fm_pipes");
    }

    public static InstrumentDef analogBass() {
        return instrument("vq_analog_bass");
    }

    public static InstrumentDef resonantArp() {
        return instrument("vq_resonant_arp");
    }

    public static InstrumentDef phaserPad() {
        return instrument("vq_phaser_pad");
    }

    public static InstrumentDef closedHat() {
        return instrument("vq_closed_hat");
    }

    public static InstrumentDef openHat() {
        return instrument("vq_open_hat");
    }

    public static TrackDef track(int index) {
        return BANK.tracks().get(index);
    }
    public static java.util.List<willow.music.tracker.core.sequencer.BusDef> busPresets() { return BANK.buses(); }
}
