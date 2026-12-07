package willow.music.tracker.editor;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import willow.music.tracker.core.automation.AutomationCurve;
import willow.music.tracker.core.sequencer.ModuleData;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
}
