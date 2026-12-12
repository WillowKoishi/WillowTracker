package willow.music.tracker.benchmarks;

import willow.music.tracker.api.EngineConfig;
import willow.music.tracker.codec.TextModuleCodec;
import willow.music.tracker.core.dsp.EffectSpec;
import willow.music.tracker.core.instrument.*;
import willow.music.tracker.core.sequencer.*;
import willow.music.tracker.examples.VeridisQuoArrangementBuilder;
import willow.music.tracker.io.OfflineRenderer;
import java.nio.file.*;
import java.io.*;
import java.util.*;

/** Offline parameter-search worker. Input is numeric patch data, never reference audio samples. */
public final class IntroCalibrationMain {
    private IntroCalibrationMain() { }
    public static void main(String[] args) throws Exception {
        Path directory=Path.of(args[0]); Files.createDirectories(directory);
        EngineConfig config=EngineConfig.defaults();
        ModuleData base=VeridisQuoArrangementBuilder.buildFullArrangement(config.sampleRate(),config.masterSeed(),false);
        System.out.println("READY"); System.out.flush();
        try (BufferedReader in=new BufferedReader(new InputStreamReader(System.in))) {
            String line;
            while ((line=in.readLine()) != null && !line.equals("STOP")) {
                String[] values=line.split(",");
                if (values.length != 20 && values.length != 23) throw new IllegalArgumentException("Expected 20 or 23 calibration parameters");
                double[] p=new double[23];p[22]=1; for (int i=0;i<values.length;i++) p[i]=Double.parseDouble(values[i]);
                ModuleData module=adjust(base,p);
                OfflineRenderer.render(module,config,directory,20,false);
                var bank=ModuleData.builder("V6 Intro Calibration").ppq(module.ppq()).tempoMap(module.tempoMap()).lengthTicks(3840);
                module.buses().forEach(bank::addBus);
                module.instruments().values().stream().filter(i -> i.synthType()!=SynthType.SAMPLER).forEach(bank::addInstrument);
                module.tracks().subList(0,5).forEach(bank::addTrack);
                Files.writeString(directory.resolve("presets.wtk.txt"),TextModuleCodec.encode(bank.build()));
                StringBuilder fx=new StringBuilder();
                for (BusDef bus : module.buses()) for (EffectSpec spec : bus.effectSpecs()) fx.append("BUS_FX ").append(bus.index()).append(' ').append(spec).append('\n');
                Files.writeString(directory.resolve("buses.txt"),fx);
                System.out.println("DONE"); System.out.flush();
            }
        }
    }
    private static ModuleData adjust(ModuleData base,double[] p) {
        var out=ModuleData.builder(base.title()).ppq(base.ppq()).tempoMap(base.tempoMap()).lengthTicks(base.lengthTicks());
        for (BusDef bus : base.buses()) {
            List<EffectSpec> specs=new ArrayList<>();
            for (EffectSpec spec : bus.effectSpecs()) {
                if (bus.index()==0 && spec.kind()==EffectSpec.Kind.CHORUS) spec=new EffectSpec(spec.kind(),spec.parameter(0),spec.parameter(1),spec.parameter(2),p[13],spec.parameter(4));
                if (bus.index()==0 && spec.kind()==EffectSpec.Kind.REVERB) spec=new EffectSpec(spec.kind(),p[14],spec.parameter(1),p[15]);
                if (bus.index()==1 && spec.kind()==EffectSpec.Kind.CHORUS) spec=new EffectSpec(spec.kind(),spec.parameter(0),spec.parameter(1),spec.parameter(2),p[16],spec.parameter(4));
                if (bus.index()==1 && spec.kind()==EffectSpec.Kind.REVERB) spec=new EffectSpec(spec.kind(),p[17],spec.parameter(1),p[18]);
                specs.add(spec);
            }
            out.addBus(BusDef.withEffects(bus.index(),bus.name(),bus.initialGain(),specs));
        }
        for (InstrumentDef inst : base.instruments().values()) {
            if (inst.id().equals("vq_fm_flute")) inst=fm(inst,p,true);
            else if (inst.id().equals("vq_fm_pipes")) inst=fm(inst,p,false);
            out.addInstrument(inst);
        }
        base.tracks().forEach(out::addTrack);base.patterns().values().forEach(out::addPattern);
        base.arrangement().forEach(out::addArrangement);base.automations().forEach(out::addAutomation);
        return out.build();
    }
    private static InstrumentDef fm(InstrumentDef inst,double[] p,boolean flute) {
        var source=inst.fmPatch();
        var patch=FmPatchDef.builder().algorithmHint(source.algorithmHint()).vibrato(source.vibrato())
                .breathNoiseGain(flute?(float)p[4]:source.breathNoiseGain());
        for (int i=0;i<6;i++) {
            var op=source.operator(i);var env=op.envelope();
            float level=op.outputLevel();
            if (flute && i==2) level=(float)p[1];
            if (!flute && i==2) level=(float)p[7];
            if (!flute && i==4) level=(float)p[8];
            if (!flute && i==5) level=(float)p[9];
            float[] times=env.timesMsCopy();
            if (!flute) times[0]*=(float)p[22];
            times[3]*=(float)(flute?p[5]:p[12]);
            if (flute && (i==1||i==3)) times[1]*=(float)p[19];
            var envelope=new MultiStageEnvelopeParams(env.initialLevel(),times,env.levelsCopy(),new boolean[]{env.isExponential(0),env.isExponential(1),env.isExponential(2),env.isExponential(3)});
            var builder=FmOperatorDef.builder().enabled(op.enabled() && !(flute&&i>=4)).detuneCents(op.detuneCents())
                    .outputLevel(level).velocitySensitivity(op.velocitySensitivity()).keyRateScaling(op.keyRateScaling())
                    .keyLevelScaling(op.keyLevelBreakMidi(),op.keyLevelLeftDbPerOct()+(flute?0:(float)p[20]),op.keyLevelRightDbPerOct()+(flute?0:(float)p[21]))
                    .feedbackIndexRad(op.feedbackIndexRad()).envelope(envelope);
            if (op.fixedFrequency()) builder.fixedHz(op.fixedFrequencyHz()); else builder.ratio(op.frequencyRatio());
            patch.operator(i,builder.build()).carrier(i,flute&&i>=4?0:source.carrierGain(i));
        }
        patch.connect(1,0,(float)(flute?p[2]:p[10])).connect(3,2,(float)(flute?p[3]:p[11]));
        return InstrumentDef.builder(inst.id()).name(inst.name()).fmPatch(patch.build()).gain((float)(flute?p[0]:p[6]))
                .detuneCents(inst.detuneCents()).octaveShift(inst.octaveShift()).voiceMode(inst.voiceMode())
                .portamentoMs(inst.portamentoMs()).chokeGroup(inst.chokeGroup()).build();
    }
}
