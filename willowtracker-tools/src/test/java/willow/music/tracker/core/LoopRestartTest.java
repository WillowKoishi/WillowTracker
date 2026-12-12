package willow.music.tracker.core;

import org.junit.jupiter.api.Test;
import willow.music.tracker.api.EngineConfig;
import willow.music.tracker.codec.BinaryModuleCodec;
import willow.music.tracker.codec.TextModuleCodec;
import willow.music.tracker.core.automation.AutomationCurve;
import willow.music.tracker.core.dsp.EffectSpec;
import willow.music.tracker.core.instrument.AdsrParams;
import willow.music.tracker.core.instrument.InstrumentDef;
import willow.music.tracker.core.sequencer.*;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class LoopRestartTest {
    private static ModuleData song() {
        var tone=InstrumentDef.builder("held").gain(.4f).ampEnvelope(AdsrParams.of(2,10,1,2000)).build();
        return ModuleData.builder("Clean song restart").ppq(960).bpm(120).lengthTicks(1920)
                .addBus(BusDef.withEffects(0,"room",1,List.of(new EffectSpec(EffectSpec.Kind.ROOM,2,.35,.3,18,.6,.85,.9))))
                .addInstrument(tone).addTrack(TrackDef.of(0,"held","room",tone.id(),4))
                // NOTE_OFF falls outside the loop: this previously left the old note and its reverb playing.
                .addPattern(Pattern.builder("overhang",1920).addNote(300,1200,60,.8f).build())
                .addArrangement(ArrangementEntry.of(0,"overhang",0))
                .addAutomation(AutomationCurve.trackGain(0).linear(0,.8f).linear(1920,.6f).build())
                .addAutomation(AutomationCurve.busWidth(0).linear(0,1).linear(960,.65f).build())
                .loop(0,960).resetOnLoop(true).build();
    }

    @Test void heldNotesAndReverbAreSilentAfterWrapEvenWhenNoteOffLiesBeyondLoopEnd() {
        var player=new WillowTrackerPlayer(song(),EngineConfig.defaults());
        int boundary=24_000;
        float[] l=new float[boundary+1024],r=new float[l.length];
        player.render(l,r,0,l.length);
        assertTrue(Math.abs(l[18_000])>1e-5,"The held note must actually play before the wrap");
        assertEquals(0,l[boundary-1],0,"End fade must reach zero");
        for(int i=boundary;i<l.length;i++) {
            assertEquals(0,l[i],0,"Old voice or room tail leaked at frame "+i);
            assertEquals(0,r[i],0,"Old right-channel tail leaked at frame "+i);
        }
        assertEquals(0,player.trackRuntimeStatus(0).activeVoices());
    }

    @Test void wrapOutputIsIndependentOfHostBufferBoundaries() {
        var cfg=EngineConfig.defaults();
        var a=new WillowTrackerPlayer(song(),cfg);var b=new WillowTrackerPlayer(song(),cfg);
        int n=50_000;float[] al=new float[n],ar=new float[n],bl=new float[n],br=new float[n];
        a.render(al,ar,0,n);
        for(int pos=0;pos<n;pos+=137)b.render(bl,br,pos,Math.min(137,n-pos));
        assertArrayEquals(al,bl,1e-6f);assertArrayEquals(ar,br,1e-6f);
    }

    @Test void codecsPreserveLoopPolicyRoomParametersAndTrackGain() throws Exception {
        var source=song();
        var binary=BinaryModuleCodec.encode(source,true);
        assertEquals(BinaryModuleCodec.FORMAT_VERSION,((binary[4]&0xff)<<8)|(binary[5]&0xff));
        for(var copy:List.of(TextModuleCodec.decode(TextModuleCodec.encode(source)),
                BinaryModuleCodec.decode(binary))) {
            assertTrue(copy.resetOnLoop());assertEquals(source.loopEndTick(),copy.loopEndTick());
            assertEquals(source.buses().get(0).effectSpecs(),copy.buses().get(0).effectSpecs());
            assertEquals(AutomationCurve.TargetType.TRACK_GAIN,copy.automations().get(0).targetType());
            assertEquals(source.automations().get(1).targetType(),copy.automations().get(1).targetType());
            assertEquals(source.automations().get(1).targetIndex(),copy.automations().get(1).targetIndex());
            assertEquals(source.automations().get(1).points(),copy.automations().get(1).points());
            var cfg=EngineConfig.defaults();float[] al=new float[25000],ar=new float[25000],bl=new float[25000],br=new float[25000];
            new WillowTrackerPlayer(source,cfg).render(al,ar,0,al.length);
            new WillowTrackerPlayer(copy,cfg).render(bl,br,0,bl.length);
            // Binary note velocity uses 14-bit fixed point; effect parameters themselves remain exact.
            assertArrayEquals(al,bl,1e-4f);assertArrayEquals(ar,br,1e-4f);
        }
    }
}
