package willow.music.tracker.editor;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import willow.music.tracker.core.automation.AutomationCurve;
import willow.music.tracker.core.sequencer.ModuleData;
import willow.music.tracker.core.sequencer.TempoMap;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EditorModelTest {

    @Test
    void supportsPatternEditingArrangementAutomationAndWtkWavRoundTrip(@TempDir Path tempDir) throws Exception {
        EditorProjectModel model = new EditorProjectModel();
        assertTrue(model.tracks().size() >= 10);
        assertEquals(5, model.buses().size());

        // 1. Create a new pattern and add notes
        String patId = model.createNewPattern(model.ppq() * 4L);
        model.updatePatternNotes(patId, model.ppq() * 4L, List.of(
                new EditorProjectModel.EditableNote(0, 480, 62, 0.85f),
                new EditorProjectModel.EditableNote(960, 480, 69, 0.80f)
        ));
        List<EditorProjectModel.EditableNote> extracted = model.extractNotes(patId);
        assertEquals(2, extracted.size());
        assertEquals(62, extracted.get(0).midiNote());
        assertEquals(69, extracted.get(1).midiNote());

        // 2. Place onto arrangement & edit BPM and automation
        int beforeArrg = model.arrangement().size();
        model.addArrangementEntry(0, patId, 0L, 2);
        assertEquals(beforeArrg + 1, model.arrangement().size());

        model.setBpm(116.0);
        assertEquals(116.0, model.bpm(), 1e-6);

        model.setAutomation(0, AutomationCurve.trackFilterCutoff(3).log(0L, 350.0f).log(3840L, 3500.0f).build());

        // 3. Save & reload .wtk binary project
        Path wtk = tempDir.resolve("editor_test.wtk");
        model.saveWtk(wtk);
        assertTrue(Files.size(wtk) > 64);

        EditorProjectModel reloaded = new EditorProjectModel();
        reloaded.openWtk(wtk);
        assertEquals(116.0, reloaded.bpm(), 1e-6);
        assertTrue(reloaded.patterns().containsKey(patId));

        // 4. Export offline 48 kHz Stereo WAV cleanly
        Path wav = tempDir.resolve("editor_bounce.wav");
        reloaded.exportWav(wav);
        assertTrue(Files.size(wav) > 44_100, "Exported WAV should contain rendered PCM audio");

        // 5. Verify bus mute/restore state tracking
        reloaded.setAllBusesMuted(true, 500.0f);
        for (int i = 0; i < reloaded.buses().size(); i++) {
            assertTrue(reloaded.isBusMuted(i));
        }
        ModuleData snap = reloaded.toModuleData();
        assertEquals(5, snap.buses().size());
    }

    @Test
    void f8StopResetsTickToZeroImmediatelyAndRealtimeUses32msBuffer() {
        EditorProjectModel model = new EditorProjectModel();
        model.loadVeridisQuoFullArrangement();

        assertEquals(32.0, model.realtimeTargetBufferMs(), 1e-6);
        assertEquals(512, model.realtimeWriteFrames());
        assertEquals(16, model.realtimeSettings().ringCapacityBlocks());
        assertEquals(12, model.realtimeSettings().targetFillBlocks());
        assertEquals(.75, model.realtimeSettings().prefillRatio(), 1e-6);
        EditorProjectModel.PerfSnapshot pf = model.perfSnapshot();
        assertEquals(32.0f, pf.bufferCapacityMs(), 0.5f);
        assertEquals(0L, pf.hardwareUnderrunCount());
        assertEquals(0L, pf.renderDeadlineMissCount());

        // Seek deep into the song, then stop (F8) -> tick MUST immediately reset to 0!
        model.seekToTick(3840L * 48);
        assertTrue(model.currentTick() > 3840L * 40, "Expected seek to advance tick, got " + model.currentTick());
        model.stopPlayback();
        assertEquals(0L, model.currentTick(), "F8 stop must immediately drain CMD_STOP and reset tick to 0");
    }

    @Test
    void preservesMultiTempoMapAcrossLoadEditAndWtkRoundTrip(@TempDir Path tempDir) throws Exception {
        EditorProjectModel model = new EditorProjectModel();
        ModuleData base = model.toModuleData();
        TempoMap multi = TempoMap.of(List.of(
                new TempoMap.TempoChange(0L, 100.0),
                new TempoMap.TempoChange(3840L, 125.0),
                new TempoMap.TempoChange(7680L, 90.0)
        ));
        ModuleData.Builder mb = ModuleData.builder("MultiTempo")
                .ppq(base.ppq()).tempoMap(multi).lengthTicks(base.lengthTicks());
        base.buses().forEach(mb::addBus);
        base.instruments().values().forEach(mb::addInstrument);
        base.tracks().forEach(mb::addTrack);
        base.patterns().values().forEach(mb::addPattern);
        base.arrangement().forEach(mb::addArrangement);
        base.automations().forEach(mb::addAutomation);

        model.loadModule(mb.build());
        assertEquals(3, model.tempoMap().changes().size());
        assertEquals(125.0, model.toModuleData().tempoMap().getBpmAtTick(3840L), 1e-6);
        assertEquals(90.0, model.toModuleData().tempoMap().getBpmAtTick(7680L), 1e-6);

        // Save & reload .wtk preserves all 3 tempo changes
        Path wtk = tempDir.resolve("multi_tempo.wtk");
        model.saveWtk(wtk);
        EditorProjectModel reloaded = new EditorProjectModel();
        reloaded.openWtk(wtk);
        assertEquals(3, reloaded.tempoMap().changes().size());
        assertEquals(125.0, reloaded.tempoMap().getBpmAtTick(3840L), 1e-6);
        assertEquals(90.0, reloaded.tempoMap().getBpmAtTick(7680L), 1e-6);
    }

    @Test
    void preservesLoopResetPolicyWhenLoadedAndSaved(@TempDir Path tempDir) throws Exception {
        EditorProjectModel model = new EditorProjectModel();
        ModuleData base = model.toModuleData();
        for (boolean resetOnLoop : new boolean[]{false, true}) {
            ModuleData.Builder builder = ModuleData.builder("Loop policy")
                    .ppq(base.ppq())
                    .tempoMap(base.tempoMap())
                    .lengthTicks(base.lengthTicks())
                    .loop(0, base.lengthTicks())
                    .resetOnLoop(resetOnLoop);
            base.buses().forEach(builder::addBus);
            base.instruments().values().forEach(builder::addInstrument);
            base.tracks().forEach(builder::addTrack);
            base.patterns().values().forEach(builder::addPattern);
            base.arrangement().forEach(builder::addArrangement);
            base.automations().forEach(builder::addAutomation);

            model.loadModule(builder.build());
            assertEquals(resetOnLoop, model.toModuleData().resetOnLoop());
            Path file = tempDir.resolve("loop-" + resetOnLoop + ".wtk");
            model.saveWtk(file);
            EditorProjectModel loaded = new EditorProjectModel();
            loaded.openWtk(file);
            assertEquals(resetOnLoop, loaded.toModuleData().resetOnLoop());
        }
    }

    @Test
    void undoAndRedoRestorePatternBpmAndArrangementMutations() {
        EditorProjectModel model = new EditorProjectModel();
        assertFalse(model.canUndo());
        assertFalse(model.canRedo());

        double origBpm = model.bpm();
        String patId = model.createNewPattern(model.ppq() * 4L);
        model.updatePatternNotes(patId, model.ppq() * 4L, List.of(
                new EditorProjectModel.EditableNote(0, 480, 65, 0.9f)
        ));
        model.setBpm(132.0);
        assertTrue(model.canUndo());
        assertEquals(132.0, model.bpm(), 1e-6);

        // Undo BPM change
        assertTrue(model.undo());
        assertEquals(origBpm, model.bpm(), 1e-6);
        assertTrue(model.canRedo());

        // Undo note addition
        assertTrue(model.undo());
        assertTrue(model.extractNotes(patId).isEmpty());

        // Redo note addition & BPM change
        assertTrue(model.redo());
        assertEquals(1, model.extractNotes(patId).size());
        assertEquals(65, model.extractNotes(patId).get(0).midiNote());
        assertTrue(model.redo());
        assertEquals(132.0, model.bpm(), 1e-6);
        assertFalse(model.canRedo());
    }
}
