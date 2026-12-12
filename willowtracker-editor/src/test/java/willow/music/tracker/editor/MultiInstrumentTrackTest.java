package willow.music.tracker.editor;

import org.junit.jupiter.api.Test;
import willow.music.tracker.api.EngineConfig;
import willow.music.tracker.codec.BinaryModuleCodec;
import willow.music.tracker.core.WillowTrackerPlayer;
import willow.music.tracker.core.instrument.*;
import willow.music.tracker.core.sequencer.*;
import static org.junit.jupiter.api.Assertions.*;

class MultiInstrumentTrackTest {
    @Test void noteInstrumentSurvivesCodecEditingAndSeek() throws Exception {
        var one=InstrumentDef.builder("one").waveform(Waveform.SINE).build();
        var two=InstrumentDef.builder("two").waveform(Waveform.SAW).build();
        var pat=Pattern.builder("p",3840)
                .addEvent(new NoteEvent(0,NoteEvent.Type.NOTE_ON,1,60,1f,0,"one"))
                .addEvent(NoteEvent.noteOff(960,1,60))
                .addEvent(new NoteEvent(960,NoteEvent.Type.NOTE_ON,2,64,1f,0,"two"))
                .addEvent(NoteEvent.noteOff(3000,2,64)).build();
        var module=ModuleData.builder("test").ppq(960).bpm(120).lengthTicks(3840)
                .addBus(BusDef.of(0,"main")).addInstrument(one).addInstrument(two)
                .addTrack(TrackDef.of(0,"track","main","one",4)).addPattern(pat)
                .addArrangement(ArrangementEntry.of(0,"p",0)).build();
        var decoded=BinaryModuleCodec.decode(BinaryModuleCodec.encode(module,true));
        assertEquals("two",decoded.patterns().get("p").events().get(2).instrumentId());
        var model=new EditorProjectModel();model.loadModule(decoded);
        var notes=model.extractNotes("p");assertEquals("two",notes.get(1).instrumentId());
        model.updatePatternNotes("p",3840,notes);
        assertEquals("two",model.extractNotes("p").get(1).instrumentId());
        var player=new WillowTrackerPlayer(decoded,EngineConfig.defaults());
        player.seekToTick(1200);float[] l=new float[256],r=new float[256];player.render(l,r,0,256);
        assertTrue(player.getActiveVoiceCount()>0);
    }
}
