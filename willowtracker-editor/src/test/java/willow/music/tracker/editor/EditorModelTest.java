package willow.music.tracker.editor;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import willow.music.tracker.core.automation.AutomationCurve;
import willow.music.tracker.core.instrument.AdsrParams;
import willow.music.tracker.core.instrument.InstrumentDef;
import willow.music.tracker.core.instrument.Waveform;
import willow.music.tracker.core.sequencer.ArrangementEntry;
import willow.music.tracker.core.sequencer.BusDef;
import willow.music.tracker.core.sequencer.ModuleData;
import willow.music.tracker.core.sequencer.Pattern;
import willow.music.tracker.core.sequencer.TempoMap;
import willow.music.tracker.core.sequencer.TrackDef;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EditorModelTest {

    @Test
    void outputVolumeControlsScaleChannelsAndExport(@TempDir Path tempDir) throws Exception {
        InstrumentDef tone = InstrumentDef.builder("tone")
                .waveform(Waveform.SINE)
                .gain(0.4f)
                .ampEnvelope(AdsrParams.of(0, 5, 1, 10))
                .build();
        ModuleData shortSong = ModuleData.builder("Volume test")
                .ppq(960).bpm(120).lengthTicks(3840)
                .addBus(BusDef.of(0, "main"))
                .addInstrument(tone)
                .addTrack(TrackDef.of(0, "tone", "main", "tone", 1))
                .addPattern(Pattern.builder("note", 3840).addNote(0, 960, 69, 0.8f).build())
                .addArrangement(ArrangementEntry.of(0, "note", 0))
                .build();
        EditorProjectModel model = new EditorProjectModel();
        model.loadModule(shortSong);

        Path unity = tempDir.resolve("unity.wav");
        model.exportWav(unity);
        model.setMasterVolume(0.5f);
        model.setLeftVolume(0.5f);
        model.setRightVolume(0.0f);
        Path attenuated = tempDir.resolve("attenuated.wav");
        model.exportWav(attenuated);

        byte[] before = Files.readAllBytes(unity);
        byte[] after = Files.readAllBytes(attenuated);
        double beforeLeft = channelRms(before, 0);
        assertTrue(beforeLeft > 0.001);
        assertEquals(0.25, channelRms(after, 0) / beforeLeft, 0.01);
        assertEquals(0.0, channelRms(after, 1), 0.0);
    }

    private static double channelRms(byte[] wav, int channel) {
        double sum = 0.0;
        int frames = Math.min(16_000, (wav.length - 44) / 4);
        for (int i = 0; i < frames; i++) {
            int p = 44 + 4 * i + 2 * channel;
            short value = (short) ((wav[p] & 0xFF) | (wav[p + 1] << 8));
            sum += (double) value * value;
        }
        return Math.sqrt(sum / frames) / 32768.0;
    }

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
        model.loadOriginalShowcase();

        assertEquals(32.0, model.realtimeTargetBufferMs(), 1e-6);
        assertEquals(512, model.realtimeWriteFrames());
        assertEquals(16, model.realtimeSettings().ringCapacityBlocks());
        assertEquals(12, model.realtimeSettings().targetFillBlocks());
        assertEquals(.75, model.realtimeSettings().prefillRatio(), 1e-6);
        EditorProjectModel.PerfSnapshot pf = model.perfSnapshot();
        assertEquals(32.0f, pf.bufferCapacityMs(), 0.5f);
        assertEquals(0L, pf.hardwareUnderrunCount());
        assertEquals(0L, pf.renderDeadlineMissCount());

        // Seek into the song, then stop (F8) -> tick MUST immediately reset to 0!
        model.seekToTick(3840L * 4);
        assertTrue(model.currentTick() >= 3840L * 3, "Expected seek to advance tick, got " + model.currentTick());
        model.stopPlayback();
        assertEquals(0L, model.currentTick(), "F8 stop must immediately drain CMD_STOP and reset tick to 0");
    }

    @Test
    void emptyProjectAndLiveParameterEditingPersistWithoutDeviceRestart(@TempDir Path tempDir) throws Exception {
        EditorProjectModel model = new EditorProjectModel();
        model.newEmptyProject();
        assertEquals("Untitled Project", model.title());
        assertEquals(1, model.buses().size());
        assertEquals(1, model.tracks().size());

        model.loadOriginalShowcase();
        long rebuildsBefore = model.intentionalRebuildCount();
        model.setTrackGainLive(0, 0.55f, true);
        model.setTrackPanLive(0, -0.35f, true);
        model.setTrackCutoffPreview(3, 1850.0f);
        model.clearTrackCutoffPreview(3);
        model.setBusWidthLive(0, 1.35f);
        model.setEffectWetLive(0, 1, 0.42f, true);
        assertEquals(rebuildsBefore, model.intentionalRebuildCount(),
                "Live parameter edits must NOT trigger audio device rebuilds");

        assertEquals(0.55f, model.tracks().get(0).gain(), 1e-6f);
        assertEquals(-0.35f, model.tracks().get(0).pan(), 1e-6f);
        assertEquals(0.42, model.buses().get(0).effectSpecs().get(1).parameter(3), 1e-6);

        // Save, reopen via single-pass generic decode, and verify persistence
        Path wtk = tempDir.resolve("live_params.wtk");
        model.saveWtk(wtk);
        EditorProjectModel reopened = new EditorProjectModel();
        reopened.openWtk(wtk);
        assertEquals(0.55f, reopened.tracks().get(0).gain(), 1e-6f);
        assertEquals(-0.35f, reopened.tracks().get(0).pan(), 1e-6f);
        assertEquals(0.42, reopened.buses().get(0).effectSpecs().get(1).parameter(3), 1e-6);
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
        base.proceduralAssets().values().forEach(mb::addProceduralAsset);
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
            base.proceduralAssets().values().forEach(builder::addProceduralAsset);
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
