package willow.music.tracker.tools;

import willow.music.tracker.codec.WtkCodec;
import willow.music.tracker.core.automation.AutomationCurve;
import willow.music.tracker.core.sequencer.BusDef;
import willow.music.tracker.core.sequencer.ModuleData;
import willow.music.tracker.core.sequencer.TempoMap;
import willow.music.tracker.model.ParameterRegistry;
import willow.music.tracker.model.ParameterTarget;

import java.io.BufferedReader;
import java.io.IOException;
import java.util.List;
import java.util.Objects;

/**
 * Explicit migration utilities for converting legacy TSV sweep curves and BFX1-less historical WTK files
 * into self-contained declarative modules (Taskbook §1.1 & §3.2).
 */
public final class LegacyMigrationTool {

    private LegacyMigrationTool() {
    }

    public record SweepAutomationPair(AutomationCurve cutoffCurve, AutomationCurve gainCurve) {
    }

    /**
     * Converts second-based sweep TSV rows into TempoMap-accurate {@link AutomationCurve}s bound by stable track ID.
     * Supports arbitrary variable {@link TempoMap}s by mapping wall-clock seconds through a compiled TempoMap.
     */
    public static SweepAutomationPair importSweepTsvToAutomation(
            BufferedReader reader,
            TempoMap tempoMap,
            int ppq,
            String trackId,
            int channel) throws IOException {
        Objects.requireNonNull(reader, "reader");
        Objects.requireNonNull(tempoMap, "tempoMap");
        TempoMap.Compiled compiledTempo = tempoMap.compile(48_000, ppq);

        AutomationCurve.Builder cutoff = AutomationCurve.forTarget(
                ParameterTarget.track(trackId, ParameterRegistry.TRACK_FILTER_CUTOFF));
        AutomationCurve.Builder gain = AutomationCurve.forTarget(
                ParameterTarget.track(trackId, ParameterRegistry.TRACK_GAIN));

        String line;
        while ((line = reader.readLine()) != null) {
            String text = line.trim();
            if (text.isEmpty() || text.startsWith("#")) continue;
            String[] values = text.split("\\s+");
            if (values.length != 3 && values.length != 7) {
                throw new IllegalArgumentException("Malformed sweep TSV row: " + text);
            }
            double seconds = Double.parseDouble(values[0]);
            long frame = Math.max(0L, Math.round(seconds * 48_000.0));
            long tick = compiledTempo.frameToTick(frame);
            int col = values.length == 7 ? 1 + channel * 2 : 1;
            cutoff.log(tick, Float.parseFloat(values[col]));
            gain.linear(tick, Float.parseFloat(values[col + 1]));
        }
        return new SweepAutomationPair(cutoff.build(), gain.build());
    }

    /**
     * Explicitly migrates a historical BFX1-less WTK file by applying {@code legacyTemplate} and
     * re-encoding it as a self-contained WTK container. Leaves files that already carry {@code BFX1} unchanged.
     */
    public static byte[] migrateLegacyWtkToSelfContained(byte[] legacyWtkBytes, List<BusDef> legacyTemplate) throws IOException {
        if (WtkCodec.hasBusEffectsChunk(legacyWtkBytes)) {
            return legacyWtkBytes;
        }
        ModuleData migrated = WtkCodec.decodeWithLegacyBusTemplate(legacyWtkBytes, legacyTemplate);
        return WtkCodec.encode(migrated, true);
    }
}
