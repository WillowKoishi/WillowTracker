package willow.music.tracker.core;

import willow.music.tracker.api.CompiledModule;
import willow.music.tracker.api.EngineConfig;
import willow.music.tracker.api.PlayerDiagnostics;
import willow.music.tracker.api.RuntimeConfig;
import willow.music.tracker.api.TrackerCompiler;
import willow.music.tracker.api.TrackerPlayer;
import willow.music.tracker.core.automation.AutomationCurve;
import willow.music.tracker.core.automation.CompiledAutomation;
import willow.music.tracker.core.diagnostics.TimingStats;
import willow.music.tracker.core.instrument.InstrumentDef;
import willow.music.tracker.core.mixer.BusChannel;
import willow.music.tracker.core.mixer.CommandQueue;
import willow.music.tracker.core.mixer.MasterMixer;
import willow.music.tracker.core.params.CompiledParameterBindings;
import willow.music.tracker.core.sequencer.CompiledTimeline;
import willow.music.tracker.core.sequencer.ModuleData;
import willow.music.tracker.core.sequencer.TrackDef;
import willow.music.tracker.core.voice.Voice;
import willow.music.tracker.core.voice.VoicePool;
import willow.music.tracker.model.ParameterTarget;
import willow.music.tracker.model.RenderIntent;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLongArray;

/**
 * Core WillowTracker real-time / offline player.
 *
 * <p>Performs sample-accurate sub-block event splitting, lock-free SPSC command draining,
 * pre-allocated voice rendering, isolated per-bus mixing, and real-time parameter updates
 * with zero steady-state heap allocation.
 *
 * <p>Multiple {@link WillowTrackerPlayer} instances may share a single immutable {@link CompiledModule}
 * while owning strictly isolated voices, DSP delay lines, RNG state, command queues, and meters.
 */
public final class WillowTrackerPlayer implements TrackerPlayer, PlayerDiagnostics {

    private static final int COMMAND_QUEUE_CAPACITY = 1024;
    private static final long AUTOMATION_GRID_FRAMES = 32L;
    public static final int TRACK_SCOPE_SIZE = 128;

    private final EngineConfig config;
    private final ModuleData module;
    private final Map<String, InstrumentDef> resolvedInstruments;
    private final CompiledTimeline timeline;
    private final CompiledAutomation automation;
    private final CompiledParameterBindings parameterBindings;
    private final VoicePool voicePool;
    private final MasterMixer mixer;
    private final CommandQueue commandQueue;
    private final CommandQueue.Consumer commandDispatcher;

    private final InstrumentDef[] trackInstruments;
    private final int[] trackPolyphonyLimits;
    private final float[] trackCutoffOverrideHz;
    private final float[] trackGainAutomation;
    private final boolean[] trackHasCutoffAutomation;
    private final boolean[] trackLiveCutoffOverrideActive;
    private final float[] trackLiveCutoffTargetHz;
    private final float automationSmoothAlpha;
    private final int[] trackLastCommands;
    private final int[] trackActiveCounts;
    private final int[] trackReleaseCounts;
    private final AtomicLongArray trackStatusWords;
    private final TimingStats blockTimings = new TimingStats();
    private volatile boolean renderTimingsEnabled;
    private int lastInternalFrames;

    // Pre-allocated zero-allocation per-track oscilloscope ring buffers (enabled on demand by GUI)
    private final float[][] trackMonoScratch;
    private final float[][] trackScopeRing;
    private final float[] trackPeakLevels;
    private volatile int trackScopeWritePos;
    private volatile boolean trackScopesEnabled;
    private final float[][] busScopeRing;
    private volatile int busScopeWritePos;
    private volatile boolean busScopesEnabled;

    // Pre-allocated scratch arrays for zero-allocation seek checkpoint replay.
    private final int[] seekActiveTrack;
    private final int[] seekActiveNoteId;
    private final int[] seekActiveMidi;
    private final float[] seekActiveVel;
    private final long[] seekActiveFrame;
    private final int[] seekActiveOrdinal;

    private volatile boolean playing;
    private volatile boolean finished;
    private volatile long currentSampleFrame;
    private volatile long currentMusicalTick;

    private int eventCursor;
    private long eventDispatchOrdinal;
    private long loopIteration;
    private long currentLoopOriginFrame;
    private long nextLoopBoundaryFrame;

    /** Primary M2 constructor sharing a read-only {@link CompiledModule} with isolated per-player runtime state. */
    public WillowTrackerPlayer(CompiledModule compiled, RuntimeConfig runtimeConfig) {
        Objects.requireNonNull(compiled, "compiled");
        Objects.requireNonNull(runtimeConfig, "runtimeConfig");
        if (compiled.sampleRate() != runtimeConfig.sampleRate()) {
            throw new IllegalArgumentException(
                    "CompiledModule sampleRate " + compiled.sampleRate()
                            + " != RuntimeConfig sampleRate " + runtimeConfig.sampleRate());
        }

        this.module = compiled.sourceModule();
        this.resolvedInstruments = compiled.resolvedInstruments();
        this.timeline = compiled.timeline();
        this.automation = compiled.automation();
        this.parameterBindings = compiled.parameterBindings();

        RenderIntent intent = compiled.renderIntent();
        boolean useIntent = runtimeConfig.respectModuleRenderIntent() && !intent.isDefault();
        long effSeed = useIntent ? intent.masterSeed() : runtimeConfig.overrideMasterSeed();
        float effHeadroom = useIntent ? intent.masterHeadroomGain() : runtimeConfig.overrideHeadroomGain();
        float effLimiter = useIntent ? intent.masterLimiterCeiling() : runtimeConfig.overrideLimiterCeiling();

        this.config = runtimeConfig.toEngineConfig(effSeed, effHeadroom, effLimiter);
        this.voicePool = new VoicePool(config.maxVoices(), config.sampleRate(), config.masterSeed());
        this.mixer = new MasterMixer(config, module.buses(), module.tracks(), runtimeConfig.effectRegistry(), intent);
        this.commandQueue = new CommandQueue(COMMAND_QUEUE_CAPACITY);
        this.commandDispatcher = this::applyCommand;

        List<TrackDef> tracks = module.tracks();
        this.trackInstruments = new InstrumentDef[tracks.size()];
        this.trackPolyphonyLimits = new int[tracks.size()];
        this.trackCutoffOverrideHz = new float[tracks.size()];
        this.trackGainAutomation = new float[tracks.size()];
        Arrays.fill(trackGainAutomation, 1.0f);
        this.trackHasCutoffAutomation = new boolean[tracks.size()];
        this.trackLiveCutoffOverrideActive = new boolean[tracks.size()];
        this.trackLiveCutoffTargetHz = new float[tracks.size()];
        this.trackLastCommands = new int[tracks.size()];
        this.trackActiveCounts = new int[tracks.size()];
        this.trackReleaseCounts = new int[tracks.size()];
        this.trackStatusWords = new AtomicLongArray(tracks.size());
        this.trackMonoScratch = new float[tracks.size()][config.internalBlockSize()];
        this.trackScopeRing = new float[tracks.size()][TRACK_SCOPE_SIZE];
        this.trackPeakLevels = new float[tracks.size()];
        this.busScopeRing = new float[module.buses().size()][TRACK_SCOPE_SIZE];
        // ~6 ms smoothing constant evaluated on 32-frame grid for click-free automation transitions
        this.automationSmoothAlpha = 1.0f - (float) Math.exp(-AUTOMATION_GRID_FRAMES / (config.sampleRate() * 0.006));
        for (int i = 0; i < tracks.size(); i++) {
            TrackDef track = tracks.get(i);
            this.trackInstruments[i] = resolvedInstruments.get(track.instrumentId());
            this.trackPolyphonyLimits[i] = Math.min(track.polyphonyLimit(), config.maxVoices());
        }
        for (int lane = 0; lane < automation.laneCount(); lane++) {
            if (automation.targetType(lane) == AutomationCurve.TargetType.TRACK_FILTER_CUTOFF_HZ) {
                int tIdx = automation.targetIndex(lane);
                trackHasCutoffAutomation[tIdx] = true;
                trackCutoffOverrideHz[tIdx] = automation.evaluateAtSongFrame(lane, 0L);
            }
        }

        int cap = config.maxVoices();
        this.seekActiveTrack = new int[cap];
        this.seekActiveNoteId = new int[cap];
        this.seekActiveMidi = new int[cap];
        this.seekActiveVel = new float[cap];
        this.seekActiveFrame = new long[cap];
        this.seekActiveOrdinal = new int[cap];

        this.playing = true;
        this.finished = false;
        resetSequencerPosition(0L);
    }

    public WillowTrackerPlayer(ModuleData module, EngineConfig config) {
        this(TrackerCompiler.compile(Objects.requireNonNull(module, "module"),
                        Objects.requireNonNull(config, "config")),
                RuntimeConfig.fromEngineConfig(config));
    }

    public WillowTrackerPlayer(ModuleData module) {
        this(module, EngineConfig.defaults());
    }

    @Override
    public PlayerDiagnostics diagnostics() {
        return this;
    }

    // ---- Transport & BusControl ----

    @Override
    public void play() {
        commandQueue.offer(CommandQueue.CMD_PLAY, 0, 0L, 0.0f, 0.0f);
    }

    @Override
    public void pause() {
        commandQueue.offer(CommandQueue.CMD_PAUSE, 0, 0L, 0.0f, 0.0f);
    }

    @Override
    public void stop() {
        commandQueue.offer(CommandQueue.CMD_STOP, 0, 0L, 0.0f, 0.0f);
    }

    @Override
    public void seekToTick(long tick) {
        long clamped = Math.max(0L, tick);
        commandQueue.offer(CommandQueue.CMD_SEEK_TICK, 0, clamped, 0.0f, 0.0f);
    }

    @Override
    public void setBusGain(String busName, float targetGain, float rampMs) {
        int busIdx = mixer.busIndexByName(busName);
        if (busIdx < 0) {
            throw new IllegalArgumentException("Unknown bus name: " + busName);
        }
        setBusGain(busIdx, targetGain, rampMs);
    }

    @Override
    public void setBusGain(int busIndex, float targetGain, float rampMs) {
        if (busIndex < 0 || busIndex >= mixer.busCount()) {
            throw new IllegalArgumentException("Invalid busIndex: " + busIndex);
        }
        commandQueue.offer(CommandQueue.CMD_SET_BUS_GAIN, busIndex, 0L, targetGain, rampMs);
    }

    @Override
    public int getBusIndex(String busName) {
        return mixer.busIndexByName(busName);
    }

    @Override
    public float getBusGain(int busIndex) {
        if (busIndex < 0 || busIndex >= mixer.busCount()) {
            throw new IllegalArgumentException("Invalid busIndex: " + busIndex);
        }
        return mixer.busAt(busIndex).currentGain();
    }

    // ---- M3 / M5 Lock-Free Real-Time Parameter Control ----

    @Override
    public int resolveParameterSlot(ParameterTarget target) {
        return parameterBindings.resolveSlot(target);
    }

    @Override
    public boolean setParameter(int slot, float value, float rampMs) {
        if (slot < 0 || slot >= parameterBindings.slotCount()) {
            throw new IllegalArgumentException("Invalid parameter slot: " + slot);
        }
        float validated = parameterBindings.spec(slot).validateFloat(value);
        int primary = parameterBindings.primaryIndex(slot);
        int secondary = parameterBindings.secondaryIndex(slot);
        return switch (parameterBindings.kind(slot)) {
            case CompiledParameterBindings.KIND_TRACK_GAIN -> setTrackGain(primary, validated);
            case CompiledParameterBindings.KIND_TRACK_PAN -> setTrackPan(primary, validated);
            case CompiledParameterBindings.KIND_TRACK_CUTOFF -> setTrackFilterCutoff(primary, validated);
            case CompiledParameterBindings.KIND_BUS_GAIN -> {
                setBusGain(primary, validated, Math.max(0.0f, rampMs));
                yield true;
            }
            case CompiledParameterBindings.KIND_BUS_WIDTH -> setBusWidth(primary, validated, rampMs <= 0.0f);
            case CompiledParameterBindings.KIND_EFFECT_WET -> setEffectWet(primary, secondary, validated);
            default -> false;
        };
    }

    @Override
    public boolean setTrackGain(int trackIndex, float gain) {
        if (trackIndex < 0 || trackIndex >= trackInstruments.length) {
            throw new IllegalArgumentException("Invalid trackIndex: " + trackIndex);
        }
        return commandQueue.offerParameter(CommandQueue.CMD_SET_TRACK_GAIN, trackIndex, 0L, gain, 0.0f);
    }

    @Override
    public boolean setTrackPan(int trackIndex, float pan) {
        if (trackIndex < 0 || trackIndex >= trackInstruments.length) {
            throw new IllegalArgumentException("Invalid trackIndex: " + trackIndex);
        }
        return commandQueue.offerParameter(CommandQueue.CMD_SET_TRACK_PAN, trackIndex, 0L, pan, 0.0f);
    }

    @Override
    public boolean setTrackFilterCutoff(int trackIndex, float cutoffHz) {
        if (trackIndex < 0 || trackIndex >= trackInstruments.length) {
            throw new IllegalArgumentException("Invalid trackIndex: " + trackIndex);
        }
        return commandQueue.offerParameter(CommandQueue.CMD_SET_TRACK_CUTOFF, trackIndex, 0L, cutoffHz, 0.0f);
    }

    @Override
    public boolean clearTrackFilterCutoffOverride(int trackIndex) {
        if (trackIndex < 0 || trackIndex >= trackInstruments.length) {
            throw new IllegalArgumentException("Invalid trackIndex: " + trackIndex);
        }
        return commandQueue.offerParameter(CommandQueue.CMD_CLEAR_TRACK_CUTOFF_OVERRIDE, trackIndex, 0L, 0.0f, 0.0f);
    }

    @Override
    public boolean setBusWidth(int busIndex, float width, boolean immediate) {
        if (busIndex < 0 || busIndex >= mixer.busCount()) {
            throw new IllegalArgumentException("Invalid busIndex: " + busIndex);
        }
        return commandQueue.offerParameter(CommandQueue.CMD_SET_BUS_WIDTH, busIndex, immediate ? 1L : 0L, width, 0.0f);
    }

    @Override
    public boolean setEffectWet(int busIndex, int effectIndex, float wet) {
        if (busIndex < 0 || busIndex >= mixer.busCount()) {
            throw new IllegalArgumentException("Invalid busIndex: " + busIndex);
        }
        if (effectIndex < 0 || effectIndex >= mixer.busAt(busIndex).effectCount()) {
            throw new IllegalArgumentException("Invalid effectIndex: " + effectIndex);
        }
        return commandQueue.offerParameter(CommandQueue.CMD_SET_EFFECT_WET, busIndex, effectIndex, wet, 0.0f);
    }

    // ---- Observability & Diagnostics ----

    @Override public boolean isPlaying() { return playing; }
    @Override public boolean isFinished() { return finished; }
    @Override public long getCurrentSampleFrame() { return currentSampleFrame; }
    @Override public long getCurrentTick() { return currentMusicalTick; }
    @Override public int getActiveVoiceCount() { return voicePool.activeCount(); }
    @Override public int getSampleRate() { return config.sampleRate(); }
    public ModuleData module() { return module; }
    public EngineConfig config() { return config; }

    @Override public long getDroppedCommandCount() { return commandQueue.droppedCount(); }
    @Override public long getCoalescedCommandCount() { return commandQueue.coalescedCount(); }
    @Override public void setTrackScopesEnabled(boolean enabled) { this.trackScopesEnabled = enabled; }
    @Override public void setBusScopesEnabled(boolean enabled) { this.busScopesEnabled = enabled; }
    @Override public void setRenderTimingsEnabled(boolean enabled) { renderTimingsEnabled = enabled; }
    @Override public TimingStats blockTimings() { return blockTimings; }
    @Override public void setStemCaptureEnabled(boolean enabled) { mixer.setStemCapture(enabled); }

    @Override
    public void copyBusWaveform(int busIndex, float[] dst) {
        float[] ring = busScopeRing[busIndex];
        int n = Math.min(dst.length, TRACK_SCOPE_SIZE);
        int start = (busScopeWritePos - n) & (TRACK_SCOPE_SIZE - 1);
        for (int i = 0; i < n; i++) {
            dst[i] = ring[(start + i) & (TRACK_SCOPE_SIZE - 1)];
        }
    }

    @Override
    public TrackRuntimeStatus trackRuntimeStatus(int trackIndex) {
        if (trackIndex < 0 || trackIndex >= trackStatusWords.length()) {
            return TrackRuntimeStatus.decode(0L);
        }
        return TrackRuntimeStatus.decode(trackStatusWords.getAcquire(trackIndex));
    }

    @Override
    public void copyLastBusStem(int bus, float[] left, float[] right, int offset, int frames) {
        if (bus < 0 || bus >= mixer.busCount() || frames < 0 || frames > lastInternalFrames
                || offset < 0 || offset + frames > left.length || offset + frames > right.length) {
            throw new IllegalArgumentException("Invalid stem copy range");
        }
        mixer.copyBusStem(bus, left, right, offset, frames);
    }

    private void publishTrackStatus() {
        Arrays.fill(trackActiveCounts, 0);
        Arrays.fill(trackReleaseCounts, 0);
        for (int i = 0; i < voicePool.capacity(); i++) {
            Voice v = voicePool.voiceAt(i);
            if (v.isActive()) {
                trackActiveCounts[v.trackIndex()]++;
                if (v.isReleasingOrChoking()) trackReleaseCounts[v.trackIndex()]++;
            }
        }
        for (int t = 0; t < trackLastCommands.length; t++) {
            int cutoff = (trackHasCutoffAutomation[t] || trackLiveCutoffOverrideActive[t])
                    ? Math.round(trackCutoffOverrideHz[t]) : 0;
            if (cutoff == 0 && trackInstruments[t].subtractivePatch() != null) {
                cutoff = Math.round(trackInstruments[t].subtractivePatch().filter().cutoffHz());
            }
            long word = (trackLastCommands[t] & 0xffffL)
                    | ((long) trackActiveCounts[t] << 16)
                    | ((long) trackReleaseCounts[t] << 27)
                    | ((long) Math.min(65535, Math.max(0, cutoff)) << 38)
                    | (playing ? 1L << 54 : 0L);
            trackStatusWords.setRelease(t, word);
        }
    }

    @Override
    public float copyTrackWaveform(int trackIndex, float[] dst) {
        if (dst == null || dst.length == 0 || trackIndex < 0 || trackIndex >= trackScopeRing.length) {
            return 0.0f;
        }
        float[] ring = trackScopeRing[trackIndex];
        int n = Math.min(dst.length, TRACK_SCOPE_SIZE);
        int start = (trackScopeWritePos - n) & (TRACK_SCOPE_SIZE - 1);
        for (int i = 0; i < n; i++) {
            dst[i] = ring[(start + i) & (TRACK_SCOPE_SIZE - 1)];
        }
        return trackPeakLevels[trackIndex];
    }

    // ---- Audio Thread Render Path (Strictly Zero-Allocation) ----

    @Override
    public void render(float[] left, float[] right, int offset, int frames) {
        if (left == null || right == null) {
            throw new IllegalArgumentException("Output buffers must not be null");
        }
        if (offset < 0 || frames < 0 || offset + frames > left.length || offset + frames > right.length) {
            throw new IllegalArgumentException(
                    "Invalid output range offset=" + offset + ", frames=" + frames);
        }
        if (frames == 0) {
            commandQueue.drain(commandDispatcher);
            publishTrackStatus();
            return;
        }

        commandQueue.drain(commandDispatcher);

        final int maxBlock = config.internalBlockSize();
        int remaining = frames;
        int outPos = offset;
        while (remaining > 0) {
            if (timeline.loopEnabled() && currentSampleFrame >= nextLoopBoundaryFrame) advanceLoopIteration();
            int chunk = Math.min(remaining, maxBlock);
            if (timeline.loopEnabled()) chunk = (int) Math.min(chunk, nextLoopBoundaryFrame - currentSampleFrame);
            long chunkStart = currentSampleFrame;
            long boundary = nextLoopBoundaryFrame, origin = currentLoopOriginFrame;
            boolean timed = renderTimingsEnabled;
            long startedNs = timed ? System.nanoTime() : 0;
            renderInternalBlock(left, right, outPos, chunk);
            if (module.resetOnLoop() && timeline.loopEnabled()) {
                int fade = Math.max(2, (int) Math.round(config.sampleRate() * .006));
                for (int i = 0; i < chunk; i++) {
                    long frame = chunkStart + i;
                    float gain = 1;
                    if (boundary - frame < fade) gain = Math.max(0, (boundary - frame - 1) / (float) (fade - 1));
                    if (loopIteration > 0 && frame - origin < fade) gain *= Math.max(0, (frame - origin) / (float) (fade - 1));
                    left[outPos + i] *= gain;
                    right[outPos + i] *= gain;
                }
            }
            if (timed) blockTimings.record(System.nanoTime() - startedNs, chunk * 1_000_000_000L / config.sampleRate());
            outPos += chunk;
            remaining -= chunk;
        }
        publishTrackStatus();
    }

    private void renderInternalBlock(float[] outLeft, float[] outRight, int outOffset, int frames) {
        lastInternalFrames = frames;
        if (!playing) {
            Arrays.fill(outLeft, outOffset, outOffset + frames, 0.0f);
            Arrays.fill(outRight, outOffset, outOffset + frames, 0.0f);
            return;
        }

        mixer.clearBusBuffers(frames);
        final boolean captureScopes = this.trackScopesEnabled;
        if (captureScopes) {
            for (int t = 0; t < trackMonoScratch.length; t++) {
                Arrays.fill(trackMonoScratch[t], 0, frames, 0.0f);
            }
        }

        final long blockEndFrame = currentSampleFrame + frames;
        int subOffset = 0;

        while (subOffset < frames) {
            if (timeline.loopEnabled() && currentSampleFrame >= nextLoopBoundaryFrame) {
                advanceLoopIteration();
            }

            dispatchEventsAtCurrentFrame();

            if ((automation.laneCount() > 0 || hasAnyLiveCutoffOverride())
                    && (currentSampleFrame % AUTOMATION_GRID_FRAMES) == 0L) {
                updateAutomationAtCurrentFrame(false);
            }

            long nextSplit = blockEndFrame;
            if (automation.laneCount() > 0 || hasAnyLiveCutoffOverride()) {
                long nextAutoFrame = ((currentSampleFrame / AUTOMATION_GRID_FRAMES) + 1L) * AUTOMATION_GRID_FRAMES;
                if (nextAutoFrame < nextSplit) {
                    nextSplit = nextAutoFrame;
                }
            }
            if (timeline.loopEnabled() && nextLoopBoundaryFrame < nextSplit) {
                nextSplit = nextLoopBoundaryFrame;
            }
            long nextEventFrame = peekNextEventFrame();
            if (nextEventFrame < nextSplit) {
                nextSplit = nextEventFrame;
            }

            int subFrames = (int) (nextSplit - currentSampleFrame);
            if (subFrames <= 0) {
                subFrames = 1;
            }

            renderActiveVoices(subOffset, subFrames);

            currentSampleFrame += subFrames;
            subOffset += subFrames;
        }

        mixer.mixBusesToOutput(outLeft, outRight, outOffset, frames);

        if (busScopesEnabled) {
            int wp = busScopeWritePos;
            int steps = (frames + 3) >> 2;
            for (int b = 0; b < busScopeRing.length; b++) {
                BusChannel bus = mixer.busAt(b);
                float[] left = bus.leftBuffer();
                float[] right = bus.rightBuffer();
                float gain = bus.currentGain();
                float[] ring = busScopeRing[b];
                int localWp = wp;
                for (int i = 0; i < frames; i += 4) {
                    ring[localWp] = (left[i] + right[i]) * 0.5f * gain;
                    localWp = (localWp + 1) & (TRACK_SCOPE_SIZE - 1);
                }
            }
            busScopeWritePos = (wp + steps) & (TRACK_SCOPE_SIZE - 1);
        }

        if (captureScopes) {
            int wp = trackScopeWritePos;
            int steps = (frames + 3) >> 2;
            for (int t = 0; t < trackMonoScratch.length; t++) {
                float busGain = mixer.busAt(mixer.trackBusIndex(t)).currentGain();
                float[] src = trackMonoScratch[t];
                float[] ring = trackScopeRing[t];
                float maxAbs = 0.0f;
                int localWp = wp;
                for (int i = 0; i < frames; i += 4) {
                    float v = (busGain == 0.0f) ? 0.0f : (src[i] * busGain);
                    float av = Math.abs(v);
                    if (av > maxAbs) maxAbs = av;
                    ring[localWp] = v;
                    localWp = (localWp + 1) & (TRACK_SCOPE_SIZE - 1);
                }
                trackPeakLevels[t] = Math.max(maxAbs, trackPeakLevels[t] * 0.82f);
            }
            trackScopeWritePos = (wp + steps) & (TRACK_SCOPE_SIZE - 1);
        }

        long songFrameForTick = computeSongFrameForTick(currentSampleFrame);
        currentMusicalTick = timeline.tempoMap().frameToTick(songFrameForTick);

        if (!timeline.loopEnabled()
                && currentSampleFrame >= timeline.songEndFrame()
                && eventCursor >= timeline.eventCount()
                && voicePool.activeCount() == 0) {
            finished = true;
        }
    }

    private boolean hasAnyLiveCutoffOverride() {
        for (boolean active : trackLiveCutoffOverrideActive) {
            if (active) return true;
        }
        return false;
    }

    private void renderActiveVoices(int subOffset, int subFrames) {
        for (int bus = 0; bus < mixer.busCount(); bus++) mixer.busAt(bus).advanceWidth(subOffset, subFrames);
        final int cap = voicePool.capacity();
        final int sr = config.sampleRate();
        final boolean captureScopes = this.trackScopesEnabled;
        for (int i = 0; i < cap; i++) {
            Voice v = voicePool.voiceAt(i);
            if (v.isActive()) {
                int trackIdx = v.trackIndex();
                BusChannel bus = mixer.busAt(v.busIndex());
                boolean useCutoff = trackHasCutoffAutomation[trackIdx] || trackLiveCutoffOverrideActive[trackIdx];
                v.renderAdd(
                        bus.leftBuffer(),
                        bus.rightBuffer(),
                        captureScopes ? trackMonoScratch[trackIdx] : null,
                        subOffset,
                        subFrames,
                        mixer.trackLeftGain(trackIdx) * trackGainAutomation[trackIdx],
                        mixer.trackRightGain(trackIdx) * trackGainAutomation[trackIdx],
                        useCutoff ? trackCutoffOverrideHz[trackIdx] : 0.0f,
                        sr);
            }
        }
    }

    private long peekNextEventFrame() {
        int limit = timeline.loopEnabled() ? timeline.loopEndEventIndex() : timeline.eventCount();
        if (eventCursor >= limit) {
            return Long.MAX_VALUE;
        }
        return mapEventFrame(eventCursor);
    }

    private void dispatchEventsAtCurrentFrame() {
        int limit = timeline.loopEnabled() ? timeline.loopEndEventIndex() : timeline.eventCount();
        while (eventCursor < limit) {
            long evFrame = mapEventFrame(eventCursor);
            if (evFrame > currentSampleFrame) {
                break;
            }
            dispatchSingleEvent(eventCursor, eventDispatchOrdinal++);
            eventCursor++;
        }
    }

    private long mapEventFrame(int index) {
        long baseEventFrame = timeline.eventFrame(index);
        if (loopIteration == 0L) {
            return baseEventFrame;
        }
        return currentLoopOriginFrame + (baseEventFrame - timeline.loopStartFrame());
    }

    private void advanceLoopIteration() {
        loopIteration++;
        currentLoopOriginFrame = nextLoopBoundaryFrame;
        nextLoopBoundaryFrame = Math.round(
                timeline.exactLoopEndFrame() + loopIteration * timeline.exactLoopLengthFrames());
        eventCursor = timeline.loopStartEventIndex();
        if (module.resetOnLoop()) {
            voicePool.reset();
            mixer.resetEffects();
            Arrays.fill(trackLastCommands, 0);
            eventDispatchOrdinal = eventCursor;
            updateAutomationAtCurrentFrame(true);
        }
    }

    private long computeSongFrameForTick(long absoluteFrame) {
        if (!timeline.loopEnabled() || loopIteration == 0L) {
            return absoluteFrame;
        }
        return timeline.loopStartFrame() + (absoluteFrame - currentLoopOriginFrame);
    }

    private void dispatchSingleEvent(int index, long ordinal) {
        int trackIdx = timeline.trackIndex(index);
        byte type = timeline.eventType(index);
        int noteId = timeline.noteId(index);
        int midiNote = timeline.midiNote(index);
        if (type == CompiledTimeline.TYPE_NOTE_ON) {
            float vel = timeline.velocity(index);
            trackLastCommands[trackIdx] = TrackRuntimeStatus.NOTE_ON | (midiNote << 2)
                    | (Math.round(vel * 100.0f) << 9);
            int busIdx = mixer.trackBusIndex(trackIdx);
            InstrumentDef inst = timeline.instrumentId(index) == null
                    ? trackInstruments[trackIdx]
                    : resolvedInstruments.get(timeline.instrumentId(index));
            Voice voice = voicePool.noteOn(
                    trackIdx,
                    busIdx,
                    inst,
                    trackPolyphonyLimits[trackIdx],
                    noteId,
                    midiNote,
                    vel,
                    ordinal);
            voice.setFc14PitchChanges(timeline.pitchChanges(index));
        } else {
            trackLastCommands[trackIdx] = TrackRuntimeStatus.NOTE_OFF | (midiNote << 2);
            voicePool.noteOff(trackIdx, noteId, midiNote);
        }
    }

    private void applyCommand(byte type, int intArg, long longArg, float floatArg1, float floatArg2) {
        switch (type) {
            case CommandQueue.CMD_SET_BUS_GAIN -> {
                if (intArg >= 0 && intArg < mixer.busCount()) {
                    mixer.busAt(intArg).setTargetGain(floatArg1, floatArg2);
                }
            }
            case CommandQueue.CMD_SET_TRACK_GAIN -> mixer.setTrackGain(intArg, floatArg1);
            case CommandQueue.CMD_SET_TRACK_PAN -> mixer.setTrackPan(intArg, floatArg1);
            case CommandQueue.CMD_SET_TRACK_CUTOFF -> {
                if (intArg >= 0 && intArg < trackLiveCutoffOverrideActive.length && Float.isFinite(floatArg1)) {
                    float clamped = Math.max(20.0f, Math.min(20_000.0f, floatArg1));
                    trackLiveCutoffOverrideActive[intArg] = true;
                    trackLiveCutoffTargetHz[intArg] = clamped;
                    if (trackCutoffOverrideHz[intArg] <= 0.0f) {
                        trackCutoffOverrideHz[intArg] = clamped;
                    }
                }
            }
            case CommandQueue.CMD_CLEAR_TRACK_CUTOFF_OVERRIDE -> {
                if (intArg >= 0 && intArg < trackLiveCutoffOverrideActive.length) {
                    trackLiveCutoffOverrideActive[intArg] = false;
                }
            }
            case CommandQueue.CMD_SET_BUS_WIDTH -> {
                if (intArg >= 0 && intArg < mixer.busCount()) {
                    mixer.busAt(intArg).setStereoWidth(floatArg1, longArg != 0L);
                }
            }
            case CommandQueue.CMD_SET_EFFECT_WET -> {
                if (intArg >= 0 && intArg < mixer.busCount()) {
                    mixer.busAt(intArg).setEffectWet((int) longArg, floatArg1);
                }
            }
            case CommandQueue.CMD_PLAY -> {
                playing = true;
                finished = false;
            }
            case CommandQueue.CMD_PAUSE -> playing = false;
            case CommandQueue.CMD_STOP -> {
                playing = false;
                finished = false;
                voicePool.reset();
                Arrays.fill(trackLastCommands, 0);
                mixer.resetEffects();
                resetSequencerPosition(0L);
            }
            case CommandQueue.CMD_SEEK_TICK -> performSeekToTick(longArg);
            default -> {
                // Ignore unknown command codes safely.
            }
        }
    }

    private void resetSequencerPosition(long targetFrame) {
        this.currentSampleFrame = targetFrame;
        this.currentMusicalTick = timeline.tempoMap().frameToTick(targetFrame);
        this.eventCursor = timeline.lowerBoundByFrame(targetFrame);
        this.eventDispatchOrdinal = this.eventCursor;
        this.loopIteration = 0L;
        this.currentLoopOriginFrame = 0L;
        this.nextLoopBoundaryFrame = timeline.loopEnabled() ? timeline.loopEndFrame() : Long.MAX_VALUE;
        if (automation.laneCount() > 0) {
            updateAutomationAtCurrentFrame(true);
        }
    }

    private void updateAutomationAtCurrentFrame(boolean snapImmediate) {
        long songFrame = computeSongFrameForTick(currentSampleFrame);
        for (int lane = 0; lane < automation.laneCount(); lane++) {
            float target = automation.evaluateAtSongFrame(lane, songFrame);
            int idx = automation.targetIndex(lane);
            AutomationCurve.TargetType tt = automation.targetType(lane);
            if (tt == AutomationCurve.TargetType.TRACK_FILTER_CUTOFF_HZ) {
                // Interactive preview override takes explicit priority until cleared (M3 §5.3)
                if (!trackLiveCutoffOverrideActive[idx]) {
                    if (snapImmediate || trackCutoffOverrideHz[idx] <= 0.0f) {
                        trackCutoffOverrideHz[idx] = target;
                    } else {
                        trackCutoffOverrideHz[idx] += automationSmoothAlpha * (target - trackCutoffOverrideHz[idx]);
                    }
                }
            } else if (tt == AutomationCurve.TargetType.TRACK_GAIN) {
                trackGainAutomation[idx] = snapImmediate ? target
                        : trackGainAutomation[idx] + automationSmoothAlpha * (target - trackGainAutomation[idx]);
            } else if (tt == AutomationCurve.TargetType.TRACK_PAN) {
                mixer.setTrackPan(idx, target);
            } else if (tt == AutomationCurve.TargetType.BUS_GAIN) {
                mixer.busAt(idx).setAutomationGain(target, snapImmediate ? 0.0f : 6.0f);
            } else if (tt == AutomationCurve.TargetType.BUS_WIDTH) {
                mixer.busAt(idx).setStereoWidth(target, snapImmediate);
            } else if (tt == AutomationCurve.TargetType.EFFECT_WET) {
                int fxIdx = automation.secondaryIndex(lane);
                mixer.busAt(idx).setEffectWet(fxIdx, target);
            }
        }
        // Smooth active interactive track cutoff previews on the same 32-sample grid
        for (int t = 0; t < trackLiveCutoffOverrideActive.length; t++) {
            if (trackLiveCutoffOverrideActive[t]) {
                float target = trackLiveCutoffTargetHz[t];
                if (snapImmediate || trackCutoffOverrideHz[t] <= 0.0f) {
                    trackCutoffOverrideHz[t] = target;
                } else {
                    trackCutoffOverrideHz[t] += automationSmoothAlpha * (target - trackCutoffOverrideHz[t]);
                }
            }
        }
    }

    private void performSeekToTick(long targetTick) {
        voicePool.reset();
        Arrays.fill(trackLastCommands, 0);
        mixer.resetEffects();
        long targetFrame = timeline.tempoMap().tickToFrame(targetTick);
        resetSequencerPosition(targetFrame);
        this.finished = false;

        int cpIdx = timeline.checkpointIndexForEventCursor(eventCursor);
        int cpEventStart = timeline.checkpointEventIndex(cpIdx);
        int activeCount = 0;
        final int maxScratch = seekActiveTrack.length;
        int snapStart = timeline.checkpointNoteStart(cpIdx);
        int snapEnd = timeline.checkpointNoteEnd(cpIdx);
        for (int s = snapStart; s < snapEnd && activeCount < maxScratch; s++) {
            seekActiveTrack[activeCount] = timeline.cpTrack(s);
            seekActiveNoteId[activeCount] = timeline.cpNoteId(s);
            seekActiveMidi[activeCount] = timeline.cpMidi(s);
            seekActiveVel[activeCount] = timeline.cpVel(s);
            seekActiveFrame[activeCount] = timeline.cpStartFrame(s);
            seekActiveOrdinal[activeCount] = timeline.cpOrdinal(s);
            activeCount++;
        }

        for (int i = cpEventStart; i < eventCursor; i++) {
            byte type = timeline.eventType(i);
            int track = timeline.trackIndex(i);
            int noteId = timeline.noteId(i);
            int midi = timeline.midiNote(i);

            if (type == CompiledTimeline.TYPE_NOTE_ON) {
                if (activeCount < maxScratch) {
                    seekActiveTrack[activeCount] = track;
                    seekActiveNoteId[activeCount] = noteId;
                    seekActiveMidi[activeCount] = midi;
                    seekActiveVel[activeCount] = timeline.velocity(i);
                    seekActiveFrame[activeCount] = timeline.eventFrame(i);
                    seekActiveOrdinal[activeCount] = i;
                    activeCount++;
                }
            } else {
                for (int j = 0; j < activeCount; j++) {
                    boolean matches = (noteId > 0)
                            ? (seekActiveTrack[j] == track && seekActiveNoteId[j] == noteId)
                            : (seekActiveTrack[j] == track && seekActiveMidi[j] == midi);
                    if (matches) {
                        int last = activeCount - 1;
                        seekActiveTrack[j] = seekActiveTrack[last];
                        seekActiveNoteId[j] = seekActiveNoteId[last];
                        seekActiveMidi[j] = seekActiveMidi[last];
                        seekActiveVel[j] = seekActiveVel[last];
                        seekActiveFrame[j] = seekActiveFrame[last];
                        seekActiveOrdinal[j] = seekActiveOrdinal[last];
                        activeCount--;
                        break;
                    }
                }
            }
        }

        for (int j = 0; j < activeCount; j++) {
            int trackIdx = seekActiveTrack[j];
            int busIdx = mixer.trackBusIndex(trackIdx);
            InstrumentDef inst = timeline.instrumentId(seekActiveOrdinal[j]) == null
                    ? trackInstruments[trackIdx]
                    : resolvedInstruments.get(timeline.instrumentId(seekActiveOrdinal[j]));
            Voice v = voicePool.noteOn(
                    trackIdx,
                    busIdx,
                    inst,
                    trackPolyphonyLimits[trackIdx],
                    seekActiveNoteId[j],
                    seekActiveMidi[j],
                    seekActiveVel[j],
                    seekActiveOrdinal[j]);
            v.setFc14PitchChanges(timeline.pitchChanges(seekActiveOrdinal[j]));
            trackLastCommands[trackIdx] = TrackRuntimeStatus.NOTE_ON | (seekActiveMidi[j] << 2)
                    | (Math.round(seekActiveVel[j] * 100.0f) << 9);
            long elapsed = targetFrame - seekActiveFrame[j];
            if (elapsed > 0L) {
                v.advanceSilent(elapsed, config.sampleRate());
            }
        }
    }
}
