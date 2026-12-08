package willow.music.tracker.examples;

import willow.music.tracker.api.EngineConfig;
import willow.music.tracker.codec.*;
import willow.music.tracker.core.instrument.*;
import willow.music.tracker.core.sequencer.*;
import willow.music.tracker.io.OfflineRenderer;
import willow.music.tracker.presets.*;
import java.nio.file.*;
import java.util.*;

/** Reproducible one-pass V6 export. Reference recordings are never used by this renderer. */
public final class V6AudioExportMain {
    private V6AudioExportMain() { }
    public static void main(String[] args) throws Exception {
        Path out = Path.of(args[0]);
        double seconds = args.length > 1 ? Double.parseDouble(args[1]) : 345.1866666667;
        boolean dry = args.length > 2 && Boolean.parseBoolean(args[2]);
        boolean probes = args.length > 3 && Boolean.parseBoolean(args[3]);
        EngineConfig config = EngineConfig.defaults();
        ModuleData module = VeridisQuoArrangementBuilder.buildFullArrangement(config.sampleRate(),config.masterSeed(),false);
        Files.createDirectories(out);
        // The editable project restarts the whole song cleanly; the finite WAV render below never loops.
        ModuleData playbackProject=VeridisQuoArrangementBuilder.buildFullArrangement(config.sampleRate(),config.masterSeed(),true);
        Files.write(out.resolve("project.wtk"),BinaryModuleCodec.encode(playbackProject,true));
        var bank = ModuleData.builder("V6 Presets and Bus FX").ppq(module.ppq()).tempoMap(module.tempoMap()).lengthTicks(3840);
        module.buses().forEach(bank::addBus);
        module.instruments().values().stream().filter(i -> i.synthType() != SynthType.SAMPLER).forEach(bank::addInstrument);
        module.tracks().subList(0,5).forEach(bank::addTrack);
        Files.writeString(out.resolve("presets.wtk.txt"),TextModuleCodec.encode(bank.build()));
        writeEvents(module,config,out.resolve("events.csv"));
        long t = System.nanoTime();
        OfflineRenderer.render(module,config,out,seconds,true);
        System.out.printf(Locale.ROOT,"V6 wet export: %.2f s -> %s%n",(System.nanoTime()-t)/1e9,out);
        if (dry) {
            OfflineRenderer.render(dryModule(module),config,out.resolve("dry"),seconds,true);
            System.out.println("Dry export completed");
        }
        if (probes) probes(module,config,out.resolve("demos"));
    }
    private static ModuleData dryModule(ModuleData source) {
        var out = ModuleData.builder(source.title()+" dry").ppq(source.ppq()).tempoMap(source.tempoMap()).lengthTicks(source.lengthTicks());
        for (BusDef bus : source.buses()) out.addBus(BusDef.of(bus.index(),bus.name(),bus.initialGain()));
        source.instruments().values().forEach(out::addInstrument); source.tracks().forEach(out::addTrack);
        source.patterns().values().forEach(out::addPattern); source.arrangement().forEach(out::addArrangement); source.automations().forEach(out::addAutomation);
        return out.build();
    }
    private static void writeEvents(ModuleData module, EngineConfig config, Path path) throws Exception {
        var timeline = CompiledTimeline.compile(module,config.sampleRate());
        try (var out = Files.newBufferedWriter(path)) {
            out.write("seconds,track,type,midi,velocity\n");
            for (int i=0;i<timeline.eventCount();i++) out.write(String.format(Locale.ROOT,"%.9f,%d,%d,%d,%.6f%n",
                    timeline.eventFrame(i)/(double)config.sampleRate(),timeline.trackIndex(i),timeline.eventType(i),timeline.midiNote(i),timeline.velocity(i)));
        }
    }
    private static void probes(ModuleData full, EngineConfig cfg, Path output) throws Exception {
        String[] ids={"vq_fm_flute","vq_fm_pipes","vq_analog_bass","vq_resonant_arp","vq_phaser_pad","vq_kick","vq_snare","vq_closed_hat","vq_open_hat"};
        for (int i=0;i<ids.length;i++) {
            InstrumentDef inst=full.instruments().get(ids[i]);
            BusDef bus=full.buses().get(i==0?0:i==1?1:i==2?2:i<5?3:4);
            Pattern.Builder pattern=Pattern.builder("probe",15360);
            int[] notes=i==0?new int[]{77,76,74,72}:i==2?new int[]{38,45,41,43}:i==3?new int[]{48,60,72,84}:new int[]{60,65,67,72};
            if (i==1 || i==4) {
                for (int n : new int[]{50,57,62,65}) pattern.addNote(0,11520,n,.8f);
            } else if (i>=5) {
                for (int n=0;n<16;n++) pattern.addNote(n*480L,180,i==5?36:i==6?38:42,.8f);
            } else for (int n=0;n<notes.length;n++) pattern.addNote(n*3840L,2880,notes[n],.8f);
            Pattern built=pattern.build();
            probe(inst,BusDef.of(0,bus.name()),built,cfg,output.resolve(ids[i]+"_dry"));
            probe(inst,bus.withIndexAndGain(0,1),built,cfg,output.resolve(ids[i]+"_wet"));
        }
        InstrumentDef original=VeridisQuoPresets.fmPipes();
        for (boolean fm : new boolean[]{false,true}) {
            var source=original.fmPatch(); var patch=FmPatchDef.builder().vibrato(source.vibrato()).breathNoiseGain(source.breathNoiseGain());
            for (int i=0;i<6;i++) patch.operator(i,source.operator(i)).carrier(i,fm?(i==0||i==2||i==4?1:0):source.carrierGain(i));
            if (fm) patch.connect(1,0,.26f).connect(3,2,.16f).connect(5,4,.12f);
            InstrumentDef inst=InstrumentDef.builder("pipes_"+(fm?"B_fm":"A_additive")).name(fm?"Pipes B three-pair PM":"Pipes A additive")
                    .fmPatch(patch.build()).gain(original.gain()).detuneCents(original.detuneCents()).voiceMode(VoiceMode.POLY).build();
            var pattern=Pattern.builder("probe",19200);
            int[][] chords={{55,62,65},{55,62,65,69},{55,62,65,69,70,74}};
            for (int i=0;i<chords.length;i++) for (int note : chords[i]) pattern.addNote(i*5760L,3840,note,.8f);
            probe(inst,BusDef.of(0,"harmony"),pattern.build(),cfg,output.resolve(inst.id()));
        }
    }
    private static void probe(InstrumentDef inst, BusDef bus, Pattern pattern, EngineConfig cfg, Path directory) throws Exception {
        ModuleData module=ModuleData.builder(inst.name()).bpm(120).ppq(960).lengthTicks(pattern.lengthTicks())
                .addBus(bus).addInstrument(inst).addTrack(TrackDef.of(0,"probe",bus.name(),inst.id(),8))
                .addPattern(pattern).addArrangement(ArrangementEntry.of(0,"probe",0)).build();
        Files.createDirectories(directory);
        if (inst.synthType() != SynthType.SAMPLER) Files.writeString(directory.resolve("preset.wtk.txt"),TextModuleCodec.encode(module));
        Files.write(directory.resolve("preset.wtk"),BinaryModuleCodec.encode(module,true));
        OfflineRenderer.render(module,cfg,directory,pattern.lengthTicks()/1920.0+3.8,false);
    }
}
