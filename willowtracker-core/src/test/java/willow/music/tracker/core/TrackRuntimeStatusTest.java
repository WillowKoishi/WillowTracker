package willow.music.tracker.core;

import org.junit.jupiter.api.Test;
import willow.music.tracker.api.EngineConfig;
import willow.music.tracker.core.instrument.*;
import willow.music.tracker.core.sequencer.*;

import static org.junit.jupiter.api.Assertions.*;

class TrackRuntimeStatusTest {
    @Test void reportsActualDispatchedCommandsReleasePauseSeekAndStopWithoutScopes() {
        InstrumentDef inst = InstrumentDef.builder("sine").waveform(Waveform.SINE)
                .ampEnvelope(AdsrParams.of(0, 0, 1, 300)).build();
        Pattern pat = Pattern.builder("p", 1920).addNote(0, 960, 60, .8f).build();
        ModuleData mod = ModuleData.builder("status").bpm(120).ppq(960)
                .addBus(BusDef.of(0, "b")).addInstrument(inst)
                .addTrack(TrackDef.of(0, "t", "b", inst.id(), 8))
                .addPattern(pat).addArrangement(ArrangementEntry.of(0, "p", 0)).lengthTicks(1920).build();
        WillowTrackerPlayer player = new WillowTrackerPlayer(mod, EngineConfig.defaults());
        float[] l = new float[256], r = new float[256];
        player.render(l, r, 0, 256);
        var on = player.trackRuntimeStatus(0);
        assertEquals(TrackRuntimeStatus.NOTE_ON, on.lastCommand());
        assertEquals(60, on.midiNote());
        assertEquals(80, on.velocityPercent());
        assertEquals(1, on.activeVoices());
        assertEquals(0, on.releasingVoices());
        for (int i = 0; i < 94; i++) player.render(l, r, 0, 256);
        var off = player.trackRuntimeStatus(0);
        assertEquals(TrackRuntimeStatus.NOTE_OFF, off.lastCommand());
        assertEquals(1, off.releasingVoices());
        player.pause(); player.render(l, r, 0, 0);
        assertFalse(player.trackRuntimeStatus(0).playing());
        player.seekToTick(480); player.render(l, r, 0, 0);
        assertEquals(TrackRuntimeStatus.NOTE_ON, player.trackRuntimeStatus(0).lastCommand());
        player.stop(); player.render(l, r, 0, 0);
        assertEquals(0, player.trackRuntimeStatus(0).activeVoices());
        assertEquals(TrackRuntimeStatus.NONE, player.trackRuntimeStatus(0).lastCommand());
    }
}
