package willow.music.tracker.api;

import willow.music.tracker.core.automation.CompiledAutomation;
import willow.music.tracker.core.instrument.InstrumentDef;
import willow.music.tracker.core.params.CompiledParameterBindings;
import willow.music.tracker.core.sequencer.CompiledTimeline;
import willow.music.tracker.core.sequencer.ModuleData;
import willow.music.tracker.model.RenderIntent;

import java.util.Map;
import java.util.Objects;

/**
 * Immutable, read-only compiled musical artifact produced off the audio thread (M2 §4.4).
 *
 * <p>Safe to share concurrently across multiple independent {@link TrackerPlayer} instances:
 * contains ONLY read-only timeline, automation curves, resolved sample assets, and compiled
 * parameter slot tables — NEVER voices, DSP delay lines, RNG state, command queues, or metering buffers.
 */
public final class CompiledModule {

    public static final int ENGINE_ALGORITHM_VERSION = 1;

    private final ModuleData sourceModule;
    private final Map<String, InstrumentDef> resolvedInstruments;
    private final CompiledTimeline timeline;
    private final CompiledAutomation automation;
    private final CompiledParameterBindings parameterBindings;
    private final RenderIntent renderIntent;
    private final int sampleRate;
    private final int algorithmVersion;

    CompiledModule(
            ModuleData sourceModule,
            Map<String, InstrumentDef> resolvedInstruments,
            CompiledTimeline timeline,
            CompiledAutomation automation,
            CompiledParameterBindings parameterBindings,
            int sampleRate) {
        this.sourceModule = Objects.requireNonNull(sourceModule, "sourceModule");
        this.resolvedInstruments = Map.copyOf(Objects.requireNonNull(resolvedInstruments, "resolvedInstruments"));
        this.timeline = Objects.requireNonNull(timeline, "timeline");
        this.automation = Objects.requireNonNull(automation, "automation");
        this.parameterBindings = Objects.requireNonNull(parameterBindings, "parameterBindings");
        this.renderIntent = sourceModule.renderIntent();
        this.sampleRate = sampleRate;
        this.algorithmVersion = ENGINE_ALGORITHM_VERSION;
    }

    public ModuleData sourceModule() { return sourceModule; }
    public Map<String, InstrumentDef> resolvedInstruments() { return resolvedInstruments; }
    public CompiledTimeline timeline() { return timeline; }
    public CompiledAutomation automation() { return automation; }
    public CompiledParameterBindings parameterBindings() { return parameterBindings; }
    public RenderIntent renderIntent() { return renderIntent; }
    public int sampleRate() { return sampleRate; }
    public int algorithmVersion() { return algorithmVersion; }

    /** Cache identity incorporating sample rate and engine algorithm version (M2 §4.4). */
    public String profileKey() {
        return "v" + algorithmVersion + "@sr=" + sampleRate;
    }
}
