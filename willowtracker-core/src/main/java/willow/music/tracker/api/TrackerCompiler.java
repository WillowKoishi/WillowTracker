package willow.music.tracker.api;

import willow.music.tracker.core.automation.CompiledAutomation;
import willow.music.tracker.core.instrument.InstrumentDef;
import willow.music.tracker.core.instrument.ParamValidation;
import willow.music.tracker.core.instrument.SampleData;
import willow.music.tracker.core.instrument.SamplerPatchDef;
import willow.music.tracker.core.instrument.SynthType;
import willow.music.tracker.core.params.CompiledParameterBindings;
import willow.music.tracker.core.procedural.ProceduralAssetGenerator;
import willow.music.tracker.core.sequencer.CompiledTimeline;
import willow.music.tracker.core.sequencer.ModuleData;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Off-audio-thread compiler converting declarative {@link ModuleData} into a shareable,
 * read-only {@link CompiledModule} (M2 §4.4, M4 §6.2).
 */
public final class TrackerCompiler {

    private TrackerCompiler() {
    }

    public static CompiledModule compile(ModuleData module, int sampleRate) {
        Objects.requireNonNull(module, "module");
        ParamValidation.requireRange("sampleRate", sampleRate, 8_000, 192_000);

        Map<String, SampleData> proceduralSamples =
                ProceduralAssetGenerator.generateAll(module.proceduralAssets(), sampleRate);

        Map<String, InstrumentDef> resolvedInstruments = new LinkedHashMap<>(module.instruments().size() * 2);
        for (Map.Entry<String, InstrumentDef> e : module.instruments().entrySet()) {
            InstrumentDef inst = e.getValue();
            if (inst.synthType() == SynthType.SAMPLER && inst.samplerPatch().isProcedural()) {
                SamplerPatchDef patch = inst.samplerPatch();
                SampleData generated = proceduralSamples.get(patch.proceduralAssetId());
                if (generated == null) {
                    throw new IllegalArgumentException("Missing procedural asset: " + patch.proceduralAssetId());
                }
                if (patch.sample() != null) {
                    // Verify cached PCM matches recipe if both present, or rebuild deterministically at target sampleRate
                    if (patch.sample().sampleRate() != sampleRate) {
                        inst = rebuildInstrumentWithSample(inst, patch.withResolvedSample(generated));
                    }
                } else {
                    inst = rebuildInstrumentWithSample(inst, patch.withResolvedSample(generated));
                }
            }
            resolvedInstruments.put(e.getKey(), inst);
        }

        CompiledTimeline timeline = CompiledTimeline.compile(module, sampleRate);
        CompiledAutomation automation = CompiledAutomation.compile(module, timeline.tempoMap());
        CompiledParameterBindings bindings = CompiledParameterBindings.compile(module);
        return new CompiledModule(module, resolvedInstruments, timeline, automation, bindings, sampleRate);
    }

    public static CompiledModule compile(ModuleData module, RuntimeConfig runtimeConfig) {
        Objects.requireNonNull(runtimeConfig, "runtimeConfig");
        if (runtimeConfig.strictVoiceBudget() && module.renderIntent().requiredVoices() > runtimeConfig.maxVoices()) {
            throw new IllegalArgumentException(
                    "Module requires " + module.renderIntent().requiredVoices()
                            + " voices, exceeding RuntimeConfig.maxVoices=" + runtimeConfig.maxVoices());
        }
        return compile(module, runtimeConfig.sampleRate());
    }

    public static CompiledModule compile(ModuleData module, EngineConfig config) {
        Objects.requireNonNull(config, "config");
        return compile(module, config.sampleRate());
    }

    private static InstrumentDef rebuildInstrumentWithSample(InstrumentDef orig, SamplerPatchDef resolvedPatch) {
        InstrumentDef.Builder b = InstrumentDef.builder(orig.id())
                .name(orig.name())
                .samplerPatch(resolvedPatch)
                .gain(orig.gain())
                .detuneCents(orig.detuneCents())
                .octaveShift(orig.octaveShift())
                .voiceMode(orig.voiceMode())
                .portamentoMs(orig.portamentoMs())
                .chokeGroup(orig.chokeGroup());
        return b.build();
    }
}
