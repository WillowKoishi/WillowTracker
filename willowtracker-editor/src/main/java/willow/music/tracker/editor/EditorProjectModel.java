package willow.music.tracker.editor;

import willow.music.tracker.adapter.JavaSoundRealtimeAdapter;
import willow.music.tracker.api.CompiledModule;
import willow.music.tracker.api.EngineConfig;
import willow.music.tracker.api.PlayerDiagnostics;
import willow.music.tracker.api.TrackerCompiler;
import willow.music.tracker.api.TrackerEngine;
import willow.music.tracker.api.TrackerPlayer;
import willow.music.tracker.codec.BinaryModuleCodec;
import willow.music.tracker.codec.Dx7SysexImporter;
import willow.music.tracker.codec.Fc14Importer;
import willow.music.tracker.codec.SmfMidiImporter;
import willow.music.tracker.codec.WtkCodec;
import willow.music.tracker.core.TrackRuntimeStatus;
import willow.music.tracker.core.automation.AutomationCurve;
import willow.music.tracker.core.dsp.EffectSpec;
import willow.music.tracker.core.instrument.InstrumentDef;
import willow.music.tracker.core.sequencer.ArrangementEntry;
import willow.music.tracker.core.sequencer.BusDef;
import willow.music.tracker.core.sequencer.ModuleData;
import willow.music.tracker.core.sequencer.NoteEvent;
import willow.music.tracker.core.sequencer.Pattern;
import willow.music.tracker.core.sequencer.TempoMap;
import willow.music.tracker.core.sequencer.TrackDef;
import willow.music.tracker.io.WavWriter;
import willow.music.tracker.model.ModuleMetadata;
import willow.music.tracker.model.ProceduralAssetSpec;
import willow.music.tracker.model.RenderIntent;

import javax.sound.sampled.LineUnavailableException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

/**
 * Headless, testable project model & live playback coordinator for the WillowTracker Editor GUI.
 *
 * <p>Holds mutable project structures, compiles immutable {@link ModuleData} / {@link CompiledModule}
 * snapshots on demand, drives live playback exclusively through the public {@link TrackerEngine} /
 * {@link TrackerPlayer} API + {@link JavaSoundRealtimeAdapter}, and supports lock-free real-time
 * parameter editing without reopening the audio device (M5 §7.1).
 */
public final class EditorProjectModel {

    public record EditableNote(long startTick, long durationTicks, int midiNote, float velocity, String instrumentId,
                               List<NoteEvent.PitchChange> pitchChanges) {
        public EditableNote {
            pitchChanges = List.copyOf(pitchChanges);
        }
        public EditableNote(long startTick, long durationTicks, int midiNote, float velocity, String instrumentId) {
            this(startTick, durationTicks, midiNote, velocity, instrumentId, List.of());
        }
        public EditableNote(long startTick, long durationTicks, int midiNote, float velocity) {
            this(startTick, durationTicks, midiNote, velocity, null);
        }
    }

    public interface Listener {
        void onProjectChanged();
    }

    /**
     * Immutable snapshot of real-time engine & JVM performance telemetry for UI display.
     * Separates single-block render deadline misses from real JavaSound LineListener hardware underruns.
     */
    public record PerfSnapshot(
            boolean running,
            float dspCpuPct,
            float dspCpuPeakPct,
            float renderMs,
            float budgetMs,
            int activeVoices,
            int maxVoices,
            long renderDeadlineMissCount,
            long hardwareUnderrunCount,
            long lastAudioAllocBytes,
            float bufferFillPct,
            float minBufferFillPct,
            float bufferCapacityMs,
            long heapUsedMb,
            long heapMaxMb,
            int sampleRate) {
    }

    /**
     * Immutable edit history snapshot for instant Undo / Redo across all editor mutations.
     */
    private record ProjectSnapshot(
            double bpm,
            TempoMap tempoMap,
            long lengthTicks,
            long loopEndTick,
            boolean resetOnLoop,
            List<BusDef> buses,
            List<TrackDef> tracks,
            Map<String, InstrumentDef> instruments,
            Map<String, Pattern> patterns,
            List<ArrangementEntry> arrangement,
            List<AutomationCurve> automations) {
    }

    private static final class OutputLevels {
        volatile float master = 1.0f;
        volatile float left = 1.0f;
        volatile float right = 1.0f;

        static float checked(float value) {
            if (!Float.isFinite(value) || value < 0.0f || value > 1.0f) {
                throw new IllegalArgumentException("Output volume must be between 0 and 1");
            }
            return value;
        }
    }

    /**
     * Lightweight peak-metering, DSP performance telemetry & lock-free oscilloscope proxy
     * wrapping a {@link TrackerPlayer}. All audio-thread updates are strictly zero-allocation.
     */
    private static final class MeteredPlayerProxy implements TrackerPlayer {
        private static final int SCOPE_SIZE = 256;
        private static final int CPU_HIST_SIZE = 64;
        private static final com.sun.management.ThreadMXBean THREAD_ALLOC_BEAN = resolveAllocBean();

        private final PlayerDiagnostics diag;
        private final TrackerPlayer delegate;
        private final BooleanSupplier prefillCheck;
        private final OutputLevels outputLevels;
        private final float volumeSmoothing;
        private float appliedLeft;
        private float appliedRight;
        private final float[] scopeL = new float[SCOPE_SIZE];
        private final float[] scopeR = new float[SCOPE_SIZE];
        private final float[] cpuHist = new float[CPU_HIST_SIZE];
        private volatile int scopeWritePos;
        private volatile int cpuHistWritePos;
        volatile float peakL;
        volatile float peakR;
        volatile float dspCpuPct;
        volatile float dspCpuPeakPct;
        volatile float lastRenderMs;
        volatile float lastBudgetMs;
        volatile long renderDeadlineMissCount;
        volatile long lastAudioAllocBytes;
        private int blockCounter;
        volatile ScopeMode scopeMode = ScopeMode.TRACKS;
        volatile boolean performanceEnabled = true;

        private static com.sun.management.ThreadMXBean resolveAllocBean() {
            try {
                java.lang.management.ThreadMXBean bean = java.lang.management.ManagementFactory.getThreadMXBean();
                if (bean instanceof com.sun.management.ThreadMXBean sun && sun.isThreadAllocatedMemorySupported()) {
                    return sun;
                }
            } catch (Throwable ignored) {
            }
            return null;
        }

        MeteredPlayerProxy(TrackerPlayer delegate, BooleanSupplier prefillCheck, OutputLevels outputLevels) {
            this.diag = delegate.diagnostics();
            this.delegate = delegate;
            this.prefillCheck = prefillCheck;
            this.outputLevels = outputLevels;
            this.volumeSmoothing = 1.0f - (float) Math.exp(-1.0 / (0.010 * delegate.getSampleRate()));
            this.appliedLeft = outputLevels.master * outputLevels.left;
            this.appliedRight = outputLevels.master * outputLevels.right;
        }

        float copyTrackWaveform(int trackIndex, float[] dst) {
            return diag != null ? diag.copyTrackWaveform(trackIndex, dst) : 0.0f;
        }

        void copyBusWaveform(int busIndex, float[] dst) {
            if (diag != null) diag.copyBusWaveform(busIndex, dst);
        }

        @Override
        public void render(float[] left, float[] right, int offset, int frames) {
            if (frames == 0) {
                delegate.render(left, right, offset, 0);
                return;
            }
            boolean inPrefill = prefillCheck != null && prefillCheck.getAsBoolean();
            long allocBefore = (performanceEnabled && THREAD_ALLOC_BEAN != null && (blockCounter & 7) == 0)
                    ? THREAD_ALLOC_BEAN.getCurrentThreadAllocatedBytes() : -1L;
            long t0 = System.nanoTime();
            delegate.render(left, right, offset, frames);
            float targetLeft = outputLevels.master * outputLevels.left;
            float targetRight = outputLevels.master * outputLevels.right;
            if (targetLeft != 1.0f || targetRight != 1.0f
                    || appliedLeft != 1.0f || appliedRight != 1.0f) {
                for (int i = 0; i < frames; i++) {
                    appliedLeft += (targetLeft - appliedLeft) * volumeSmoothing;
                    appliedRight += (targetRight - appliedRight) * volumeSmoothing;
                    left[offset + i] *= appliedLeft;
                    right[offset + i] *= appliedRight;
                }
                if (Math.abs(appliedLeft - targetLeft) < 0.00001f) appliedLeft = targetLeft;
                if (Math.abs(appliedRight - targetRight) < 0.00001f) appliedRight = targetRight;
            }
            long elapsedNs = System.nanoTime() - t0;
            if (allocBefore >= 0L) {
                long delta = THREAD_ALLOC_BEAN.getCurrentThreadAllocatedBytes() - allocBefore;
                lastAudioAllocBytes = Math.max(0L, delta);
            }
            blockCounter++;

            double budgetNs = (frames * 1_000_000_000.0) / Math.max(1, delegate.getSampleRate());
            if (!inPrefill && performanceEnabled) {
                float instCpu = (budgetNs > 0.0) ? (float) Math.min(999.0, (elapsedNs * 100.0) / budgetNs) : 0.0f;
                dspCpuPct = (dspCpuPct == 0.0f) ? instCpu : (dspCpuPct * 0.82f + instCpu * 0.18f);
                dspCpuPeakPct = Math.max(instCpu, dspCpuPeakPct * 0.988f);
                lastRenderMs = (float) (elapsedNs / 1_000_000.0);
                lastBudgetMs = (float) (budgetNs / 1_000_000.0);
                if (elapsedNs > budgetNs) {
                    renderDeadlineMissCount++;
                }
                int hp = cpuHistWritePos;
                cpuHist[hp] = dspCpuPct;
                cpuHistWritePos = (hp + 1) & (CPU_HIST_SIZE - 1);
            }

            float maxL = 0.0f;
            float maxR = 0.0f;
            int wp = scopeWritePos;
            // Downsample by 2 for wide readable retro oscilloscope window
            for (int i = 0; i < frames && (scopeMode != ScopeMode.OFF || performanceEnabled); i++) {
                float sl = left[offset + i];
                float sr = right[offset + i];
                float al = Math.abs(sl);
                float ar = Math.abs(sr);
                if (al > maxL) maxL = al;
                if (ar > maxR) maxR = ar;
                if (scopeMode != ScopeMode.OFF && (i & 1) == 0) {
                    scopeL[wp] = sl;
                    scopeR[wp] = sr;
                    wp = (wp + 1) & (SCOPE_SIZE - 1);
                }
            }
            scopeWritePos = wp;
            peakL = Math.max(maxL, peakL * 0.80f);
            peakR = Math.max(maxR, peakR * 0.80f);
        }

        void copyScope(float[] dstL, float[] dstR) {
            if (scopeMode == ScopeMode.OFF) {
                java.util.Arrays.fill(dstL, 0); java.util.Arrays.fill(dstR, 0); return;
            }
            int n = Math.min(dstL.length, SCOPE_SIZE);
            int start = (scopeWritePos - n) & (SCOPE_SIZE - 1);
            for (int i = 0; i < n; i++) {
                int idx = (start + i) & (SCOPE_SIZE - 1);
                dstL[i] = scopeL[idx];
                dstR[i] = scopeR[idx];
            }
        }

        void copyCpuHistory(float[] dst) {
            int n = Math.min(dst.length, CPU_HIST_SIZE);
            int start = (cpuHistWritePos - n) & (CPU_HIST_SIZE - 1);
            for (int i = 0; i < n; i++) {
                dst[i] = cpuHist[(start + i) & (CPU_HIST_SIZE - 1)];
            }
        }

        @Override public void play() { delegate.play(); }
        @Override public void pause() { delegate.pause(); }
        @Override public void stop() { delegate.stop(); }
        @Override public void seekToTick(long tick) { delegate.seekToTick(tick); }
        @Override public boolean isPlaying() { return delegate.isPlaying(); }
        @Override public boolean isFinished() { return delegate.isFinished(); }
        @Override public long getCurrentSampleFrame() { return delegate.getCurrentSampleFrame(); }
        @Override public long getCurrentTick() { return delegate.getCurrentTick(); }
        @Override public int getActiveVoiceCount() { return delegate.getActiveVoiceCount(); }
        @Override public int getSampleRate() { return delegate.getSampleRate(); }
        @Override public void setBusGain(String busName, float targetGain, float rampMs) { delegate.setBusGain(busName, targetGain, rampMs); }
        @Override public void setBusGain(int busIndex, float targetGain, float rampMs) { delegate.setBusGain(busIndex, targetGain, rampMs); }
        @Override public int getBusIndex(String busName) { return delegate.getBusIndex(busName); }
        @Override public float getBusGain(int busIndex) { return delegate.getBusGain(busIndex); }
        @Override public boolean setTrackGain(int trackIndex, float gain) { return delegate.setTrackGain(trackIndex, gain); }
        @Override public boolean setTrackPan(int trackIndex, float pan) { return delegate.setTrackPan(trackIndex, pan); }
        @Override public boolean setTrackFilterCutoff(int trackIndex, float cutoffHz) { return delegate.setTrackFilterCutoff(trackIndex, cutoffHz); }
        @Override public boolean clearTrackFilterCutoffOverride(int trackIndex) { return delegate.clearTrackFilterCutoffOverride(trackIndex); }
        @Override public boolean setBusWidth(int busIndex, float width, boolean immediate) { return delegate.setBusWidth(busIndex, width, immediate); }
        @Override public boolean setEffectWet(int busIndex, int effectIndex, float wet) { return delegate.setEffectWet(busIndex, effectIndex, wet); }
        @Override public PlayerDiagnostics diagnostics() { return diag; }
    }

    private static final int MAX_UNDO_DEPTH = 64;
    private static final float[] EMPTY_DRAIN = new float[0];

    private final EngineConfig config;
    private final OutputLevels outputLevels = new OutputLevels();
    private final List<Listener> listeners = new ArrayList<>();
    private final Deque<ProjectSnapshot> undoStack = new ArrayDeque<>();
    private final Deque<ProjectSnapshot> redoStack = new ArrayDeque<>();

    private String title;
    private ModuleMetadata metadata = ModuleMetadata.EMPTY;
    private RenderIntent renderIntent = RenderIntent.DEFAULT;
    private int ppq;
    private double bpm;
    private TempoMap tempoMap = TempoMap.constant(120.0);
    private boolean loopEnabled;
    private long loopStartTick;
    private long loopEndTick;
    private boolean resetOnLoop;
    private long lengthTicks;
    private int realtimeWriteFrames = JavaSoundRealtimeAdapter.DEFAULT_WRITE_FRAMES;
    private double realtimeTargetBufferMs = JavaSoundRealtimeAdapter.DEFAULT_TARGET_BUFFER_MS;
    public enum ScopeMode { OFF, MASTER, TRACKS }
    private ScopeMode scopeMode = ScopeMode.TRACKS;
    private boolean trackScopeViewVisible = true;
    private boolean busScopeViewVisible = true;
    private boolean performanceEnabled = true;
    private JavaSoundRealtimeAdapter.Settings realtimeSettings = JavaSoundRealtimeAdapter.Settings.defaults(
            JavaSoundRealtimeAdapter.DEFAULT_WRITE_FRAMES, JavaSoundRealtimeAdapter.DEFAULT_TARGET_BUFFER_MS);
    private JavaSoundRealtimeAdapter lastAudioAdapter;
    private long intentionalRebuildCount;
    private long projectRevision;
    private String playbackError;

    private final List<BusDef> buses = new ArrayList<>();
    private final List<TrackDef> tracks = new ArrayList<>();
    private final Map<String, InstrumentDef> instruments = new LinkedHashMap<>();
    private final Map<String, ProceduralAssetSpec> proceduralAssets = new LinkedHashMap<>();
    private final Map<String, Pattern> patterns = new LinkedHashMap<>();
    private final List<ArrangementEntry> arrangement = new ArrayList<>();
    private final List<AutomationCurve> automations = new ArrayList<>();

    // Interactive bus mixer state (persists across live reloads)
    private float[] busFaderGains = new float[0];
    private boolean[] busMuted = new boolean[0];
    private boolean[] busSoloed = new boolean[0];

    private volatile MeteredPlayerProxy livePlayer;
    private volatile JavaSoundRealtimeAdapter audioAdapter;
    private volatile boolean playbackRunning;
    private final Object auditionLock = new Object();
    private volatile JavaSoundRealtimeAdapter activeAuditionAdapter;

    public EditorProjectModel() {
        this(EngineConfig.defaults());
    }

    public EditorProjectModel(EngineConfig config) {
        this.config = config;
        loadModule(OriginalEditorExamples.originalFiveBusShowcase(
                config.sampleRate(), config.masterSeed(), true));
    }

    public void addListener(Listener l) {
        listeners.add(l);
    }

    private void notifyChanged() {
        for (Listener l : listeners) {
            l.onProjectChanged();
        }
    }

    /** Creates a clean empty starter project with zero song-specific presets (M1 §3.2). */
    public synchronized void newEmptyProject() {
        loadModule(OriginalEditorExamples.emptyProject());
    }

    public synchronized void loadOriginalShowcase() {
        loadModule(OriginalEditorExamples.originalFiveBusShowcase(
                config.sampleRate(), config.masterSeed(), true));
    }

    public synchronized byte[] exportWtkBytes() throws IOException {
        return WtkCodec.encode(toModuleData(), true);
    }

    /** Single-pass generic WTK decode with zero implicit song templates (M1 §1.1). */
    public synchronized void openWtkBytes(byte[] bytes) throws IOException {
        loadModule(WtkCodec.decode(bytes));
    }

    /** Explicit opt-in migration helper for historical BFX1-less WTK files. */
    public synchronized void openWtkWithLegacyBusTemplate(byte[] bytes, List<BusDef> legacyTemplate) throws IOException {
        loadModule(WtkCodec.decodeWithLegacyBusTemplate(bytes, legacyTemplate));
    }

    public synchronized void importMidiBytes(byte[] bytes, String fileName) throws IOException {
        Path tmp = Files.createTempFile("wtk_imp_", ".mid");
        try {
            Files.write(tmp, bytes);
            importMidiFile(tmp);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    public synchronized int importDx7SysexBytes(byte[] bytes) {
        List<InstrumentDef> imported = Dx7SysexImporter.importSysex(bytes, "dx7_imp");
        for (InstrumentDef inst : imported) {
            instruments.put(inst.id(), inst);
        }
        notifyChanged();
        return imported.size();
    }

    public byte[] exportWavBytes() throws IOException {
        Path tmp = Files.createTempFile("wtk_exp_", ".wav");
        try {
            exportWav(tmp);
            return Files.readAllBytes(tmp);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    public synchronized void loadModule(ModuleData m) {
        stopPlayback();
        undoStack.clear();
        redoStack.clear();
        this.title = m.title();
        this.metadata = m.metadata();
        this.renderIntent = m.renderIntent();
        this.ppq = m.ppq();
        this.tempoMap = m.tempoMap();
        this.bpm = m.tempoMap().getBpmAtTick(0L);
        this.lengthTicks = m.lengthTicks();
        this.loopEnabled = m.loopEnabled();
        this.loopStartTick = m.loopStartTick();
        this.resetOnLoop = m.resetOnLoop();
        this.loopEndTick = m.loopEndTick() > 0 ? m.loopEndTick() : m.lengthTicks();

        this.buses.clear();
        this.buses.addAll(m.buses());
        this.tracks.clear();
        this.tracks.addAll(m.tracks());
        this.instruments.clear();
        this.instruments.putAll(m.instruments());
        this.proceduralAssets.clear();
        this.proceduralAssets.putAll(m.proceduralAssets());
        this.patterns.clear();
        this.patterns.putAll(m.patterns());
        this.arrangement.clear();
        this.arrangement.addAll(m.arrangement());
        this.automations.clear();
        this.automations.addAll(m.automations());
        this.projectRevision++;

        this.busFaderGains = new float[buses.size()];
        this.busMuted = new boolean[buses.size()];
        this.busSoloed = new boolean[buses.size()];
        for (int i = 0; i < buses.size(); i++) {
            this.busFaderGains[i] = buses.get(i).initialGain();
        }

        rebuildPlayerAtTick(0L, false);
        notifyChanged();
    }

    public synchronized ModuleData toModuleData() {
        ModuleData.Builder mb = ModuleData.builder(title)
                .metadata(metadata)
                .renderIntent(renderIntent)
                .ppq(ppq)
                .tempoMap(tempoMap != null ? tempoMap : TempoMap.constant(bpm))
                .lengthTicks(Math.max(ppq * 4L, lengthTicks));
        if (loopEnabled && loopEndTick > loopStartTick) {
            mb.loop(loopStartTick, loopEndTick).resetOnLoop(resetOnLoop);
        }
        for (ProceduralAssetSpec asset : proceduralAssets.values()) mb.addProceduralAsset(asset);
        for (int i = 0; i < buses.size(); i++) {
            BusDef b = buses.get(i);
            mb.addBus(b.withIndexAndGain(i, busFaderGains[i]));
        }
        for (InstrumentDef inst : instruments.values()) mb.addInstrument(inst);
        for (TrackDef t : tracks) mb.addTrack(t);
        for (Pattern p : patterns.values()) mb.addPattern(p);
        for (ArrangementEntry e : arrangement) mb.addArrangement(e);
        for (AutomationCurve c : automations) mb.addAutomation(c);
        return mb.build();
    }

    // ---- Transport & Live Playback ----

    public synchronized void startPlayback() throws LineUnavailableException {
        if (isPlaybackRunning()) {
            return;
        }
        if (audioAdapter != null) audioAdapter.close();
        playbackError = null;
        long resumeTick = (livePlayer != null && !livePlayer.isFinished()) ? livePlayer.getCurrentTick() : 0L;
        rebuildPlayerAtTick(resumeTick, true);
        audioAdapter = new JavaSoundRealtimeAdapter(livePlayer, realtimeSettings);
        lastAudioAdapter = audioAdapter;
        audioAdapter.start();
        playbackRunning = true;
    }

    public synchronized void pausePlayback() {
        if (audioAdapter != null) {
            audioAdapter.close();
            audioAdapter = null;
        }
        if (livePlayer != null) {
            livePlayer.pause();
            livePlayer.render(EMPTY_DRAIN, EMPTY_DRAIN, 0, 0);
        }
        playbackRunning = false;
    }

    public synchronized void stopPlayback() {
        if (audioAdapter != null) {
            audioAdapter.close();
            audioAdapter = null;
        }
        playbackRunning = false;
        if (livePlayer != null) {
            livePlayer.stop();
            // Drain CMD_STOP immediately so currentMusicalTick & voices reset to 0L synchronously (fixes F8 resume bug!)
            livePlayer.render(EMPTY_DRAIN, EMPTY_DRAIN, 0, 0);
        }
    }

    public synchronized void seekToTick(long tick) {
        if (livePlayer != null) {
            // Terminate both owners before draining the seek on the host. Old queued PCM is discarded.
            boolean resume = isPlaybackRunning();
            if (audioAdapter != null) { audioAdapter.close(); audioAdapter = null; }
            livePlayer.seekToTick(Math.max(0L, tick));
            livePlayer.render(EMPTY_DRAIN, EMPTY_DRAIN, 0, 0);
            if (resume) {
                intentionalRebuildCount++;
                try {
                    audioAdapter = new JavaSoundRealtimeAdapter(livePlayer, realtimeSettings);
                    lastAudioAdapter = audioAdapter;
                    audioAdapter.start();
                } catch (LineUnavailableException ex) { playbackRunning = false; playbackError = ex.getMessage(); }
            }
        }
    }

    private void rebuildPlayerAtTick(long tick, boolean playing) {
        ModuleData snap = toModuleData();
        CompiledModule compiled = TrackerCompiler.compile(snap, config);
        TrackerPlayer raw = TrackerEngine.create(compiled, config);
        PlayerDiagnostics diag = raw.diagnostics();
        if (diag != null) {
            diag.setTrackScopesEnabled(scopeMode == ScopeMode.TRACKS && trackScopeViewVisible);
            diag.setBusScopesEnabled(scopeMode != ScopeMode.OFF && busScopeViewVisible);
            diag.setRenderTimingsEnabled(performanceEnabled);
        }
        if (!playing) {
            raw.pause();
        }
        if (tick > 0L) {
            raw.seekToTick(tick);
        }
        this.livePlayer = new MeteredPlayerProxy(raw, () -> {
            JavaSoundRealtimeAdapter ad = this.audioAdapter;
            return ad != null && ad.isInPrefill();
        }, outputLevels);
        this.livePlayer.scopeMode = scopeMode;
        this.livePlayer.performanceEnabled = performanceEnabled;
        applyAllBusGainsToLivePlayer(0.0f);
        if (!playing) {
            this.livePlayer.render(EMPTY_DRAIN, EMPTY_DRAIN, 0, 0);
        }
    }

    private void hotReloadIfPlaying() {
        boolean wasPlaying = playbackRunning;
        long curTick = livePlayer != null ? livePlayer.getCurrentTick() : 0L;
        if (wasPlaying) {
            intentionalRebuildCount++;
            pausePlayback();
            try {
                rebuildPlayerAtTick(curTick, true);
                audioAdapter = new JavaSoundRealtimeAdapter(livePlayer, realtimeSettings);
                lastAudioAdapter = audioAdapter;
                audioAdapter.start();
                playbackRunning = true;
            } catch (LineUnavailableException ex) {
                playbackRunning = false;
                playbackError = ex.getMessage();
            }
        } else {
            rebuildPlayerAtTick(curTick, false);
        }
    }

    /**
     * Auditions a single note or chord cleanly (closing any previous audition first so CoreAudio never crackles).
     */
    public void auditionNotes(InstrumentDef inst, int[] midiNotes, double durationSec) {
        if (inst == null || midiNotes == null || midiNotes.length == 0) return;
        Thread t = new Thread(() -> {
            synchronized (auditionLock) {
                if (activeAuditionAdapter != null) {
                    activeAuditionAdapter.close();
                    activeAuditionAdapter = null;
                }
            }
            long durTicks = Math.max(120L, Math.round(durationSec * (bpm / 60.0) * ppq));
            Pattern.Builder pb = Pattern.builder("aud", durTicks + ppq);
            for (int n : midiNotes) {
                pb.addNote(0L, durTicks, Math.max(0, Math.min(127, n)), 0.82f);
            }
            ModuleData.Builder modB = ModuleData.builder("Audition")
                    .ppq(ppq).bpm(bpm)
                    .addBus(BusDef.of(0, "aud"))
                    .addInstrument(inst)
                    .addTrack(TrackDef.of(0, "aud", "aud", inst.id(), Math.max(4, midiNotes.length)))
                    .addPattern(pb.build())
                    .addArrangement(ArrangementEntry.of(0, "aud", 0L))
                    .lengthTicks(durTicks + ppq);
            if (inst.samplerPatch() != null && inst.samplerPatch().isProcedural()) {
                ProceduralAssetSpec spec = proceduralAssets.get(inst.samplerPatch().proceduralAssetId());
                if (spec != null) modB.addProceduralAsset(spec);
            }
            ModuleData mod = modB.build();
            TrackerPlayer p = TrackerEngine.create(mod, config);
            JavaSoundRealtimeAdapter out = new JavaSoundRealtimeAdapter(p, realtimeWriteFrames, realtimeTargetBufferMs);
            synchronized (auditionLock) {
                activeAuditionAdapter = out;
            }
            try {
                out.start();
                Thread.sleep((long) ((durationSec + 0.35) * 1000));
            } catch (Exception ignored) {
            } finally {
                out.close();
                synchronized (auditionLock) {
                    if (activeAuditionAdapter == out) {
                        activeAuditionAdapter = null;
                    }
                }
            }
        }, "WillowTracker-Audition");
        t.setDaemon(true);
        t.start();
    }

    public void copyOscilloscopeSnapshot(float[] outL, float[] outR) {
        MeteredPlayerProxy lp = this.livePlayer;
        if (lp != null && playbackRunning) {
            lp.copyScope(outL, outR);
        } else {
            java.util.Arrays.fill(outL, 0.0f);
            java.util.Arrays.fill(outR, 0.0f);
        }
    }

    public float copyTrackWaveformSnapshot(int trackIndex, float[] out) {
        MeteredPlayerProxy lp = this.livePlayer;
        if (lp != null && playbackRunning && scopeMode == ScopeMode.TRACKS && trackScopeViewVisible) {
            return lp.copyTrackWaveform(trackIndex, out);
        }
        java.util.Arrays.fill(out, 0.0f);
        return 0.0f;
    }

    public void copyBusWaveformSnapshot(int busIndex, float[] out) {
        MeteredPlayerProxy lp = this.livePlayer;
        if (lp != null && playbackRunning && scopeMode != ScopeMode.OFF && busScopeViewVisible) {
            lp.copyBusWaveform(busIndex, out);
        } else {
            java.util.Arrays.fill(out, 0.0f);
        }
    }

    public TrackRuntimeStatus trackRuntimeStatus(int trackIndex) {
        MeteredPlayerProxy lp = livePlayer;
        return (lp != null && lp.diag != null) ? lp.diag.trackRuntimeStatus(trackIndex) : TrackRuntimeStatus.decode(0L);
    }

    public ScopeMode scopeMode() { return scopeMode; }
    public boolean performanceEnabled() { return performanceEnabled; }
    public JavaSoundRealtimeAdapter.Settings realtimeSettings() { return realtimeSettings; }
    public void setScopeViewVisible(boolean visible) {
        trackScopeViewVisible = visible;
        if (livePlayer != null && livePlayer.diag != null) livePlayer.diag.setTrackScopesEnabled(visible && scopeMode == ScopeMode.TRACKS);
    }
    public void setBusScopeViewVisible(boolean visible) {
        busScopeViewVisible = visible;
        if (livePlayer != null && livePlayer.diag != null) livePlayer.diag.setBusScopesEnabled(visible && scopeMode != ScopeMode.OFF);
    }
    public void setMonitoring(ScopeMode mode, boolean performance) {
        scopeMode = java.util.Objects.requireNonNull(mode);
        performanceEnabled = performance;
        if (livePlayer != null) {
            livePlayer.scopeMode = mode;
            livePlayer.performanceEnabled = performance;
            if (livePlayer.diag != null) {
                livePlayer.diag.setTrackScopesEnabled(mode == ScopeMode.TRACKS && trackScopeViewVisible);
                livePlayer.diag.setBusScopesEnabled(mode != ScopeMode.OFF && busScopeViewVisible);
                livePlayer.diag.setRenderTimingsEnabled(performance);
            }
        }
    }
    public synchronized void setRealtimeSettings(JavaSoundRealtimeAdapter.Settings settings) {
        if (realtimeSettings.equals(settings)) return;
        realtimeSettings = settings;
        realtimeWriteFrames = settings.writeFrames(); realtimeTargetBufferMs = settings.hardwareBufferMs();
        hotReloadIfPlaying();
    }
    public long ringUnderflows() { return lastAudioAdapter != null ? lastAudioAdapter.getRingUnderflowCount() : 0; }
    public String playbackError() {
        JavaSoundRealtimeAdapter ad = audioAdapter;
        return ad != null && ad.failure() != null ? ad.failure().toString() : playbackError;
    }
    public String performanceReport() {
        StringBuilder out = new StringBuilder("单位 ms；分位数取最近最多 8192 次，Max 是本次运行最大值。\n");
        JavaSoundRealtimeAdapter ad = lastAudioAdapter;
        if (ad == null) return out.append("尚未启动音频输出。\n").toString();
        out.append("设置 ").append(ad.settings()).append('\n');
        out.append("阶段                  P50       P95       P99       Max       超期\n");
        if (livePlayer != null && livePlayer.diag != null) appendTiming(out, "Core 内部块", livePlayer.diag.blockTimings());
        appendTiming(out, "DSP/监控调用", ad.renderStats());
        appendTiming(out, "启动 DSP", ad.startupRenderStats());
        appendTiming(out, "PCM 编码", ad.encodeStats());
        appendTiming(out, "设备写入(含正常阻塞)", ad.writeStats());
        appendTiming(out, "输出周期", ad.cycleStats());
        appendTiming(out, "生产者等待", ad.producerWaitStats());
        appendTiming(out, "消费者等待", ad.consumerWaitStats());
        out.append("\nPCM Ring Underflow: ").append(ad.getRingUnderflowCount())
                .append("   Unexpected STOP: ").append(ad.getUnexpectedStopCount())
                .append("\nSTART / STOP: ").append(ad.getStartEventCount()).append(" / ").append(ad.getStopEventCount())
                .append("   低水位告警: ").append(ad.getLowWaterAlertCount())
                .append("\n设备缓冲容量: ").append(ad.getBufferCapacityMs()).append(" ms；最低水位: ").append(ad.getMinBufferFillPercent()).append('%')
                .append("\nRing 占用/容量/目标: ").append(ad.getRingFillBlocks()).append('/').append(ad.settings().ringCapacityBlocks()).append('/').append(ad.settings().targetFillBlocks())
                .append("；Ring 最低占用: ").append(ad.getMinRingFillBlocks())
                .append("\nRing 延迟: ").append(ad.getRingLatencyMs()).append(" ms；软件+JavaSound 排队: ").append(ad.getQueuedLatencyMs()).append(" ms")
                .append("\n设备实际预填充: ").append(ad.getPrefillFrames()).append(" frames / ").append(ad.getPrefillFrames()*1000.0/config.sampleRate()).append(" ms")
                .append("\n编辑/跳转主动重启: ").append(intentionalRebuildCount)
                .append("\n分配值为每八次渲染抽样；0B 不能代替独立零分配测试。")
                .append("\n排队延迟不含操作系统混音及 DAC；端到端延迟需要回环测量。");
        if (playbackError() != null) out.append("\n输出异常: ").append(playbackError());
        return out.toString();
    }
    private static void appendTiming(StringBuilder out, String name, willow.music.tracker.core.diagnostics.TimingStats stats) {
        var s = stats.snapshot();
        out.append(String.format(java.util.Locale.ROOT, "%-19s %8.3f %8.3f %8.3f %8.3f %8d%n", name,
                s.p50Ns()/1e6, s.p95Ns()/1e6, s.p99Ns()/1e6, s.maxNs()/1e6, s.deadlineMisses()));
    }

    public void copyCpuHistorySnapshot(float[] outHist) {
        MeteredPlayerProxy lp = this.livePlayer;
        if (lp != null && playbackRunning) {
            lp.copyCpuHistory(outHist);
        } else {
            java.util.Arrays.fill(outHist, 0.0f);
        }
    }

    public PerfSnapshot perfSnapshot() {
        Runtime rt = Runtime.getRuntime();
        long usedMb = Math.max(1L, (rt.totalMemory() - rt.freeMemory()) / (1024L * 1024L));
        long maxMb = Math.max(usedMb, rt.maxMemory() / (1024L * 1024L));
        MeteredPlayerProxy lp = this.livePlayer;
        JavaSoundRealtimeAdapter ad = this.audioAdapter;
        boolean run = this.playbackRunning && lp != null;
        float bufCap = ad != null ? ad.getBufferCapacityMs() : (float) realtimeTargetBufferMs;
        float bufFill = (run && ad != null) ? ad.getBufferFillPercent() : 0.0f;
        float minFill = (run && ad != null) ? ad.getMinBufferFillPercent() : 0.0f;
        long hwUnderruns = (run && ad != null) ? ad.getHardwareUnderrunCount() : 0L;
        float defaultBudgetMs = (realtimeWriteFrames * 1000.0f) / config.sampleRate();
        if (!run) {
            return new PerfSnapshot(
                    false, 0.0f, 0.0f, 0.0f, defaultBudgetMs,
                    0, config.maxVoices(), 0L, 0L, 0L, 0.0f, 0.0f, bufCap, usedMb, maxMb, config.sampleRate());
        }
        return new PerfSnapshot(
                true,
                lp.dspCpuPct,
                lp.dspCpuPeakPct,
                lp.lastRenderMs,
                lp.lastBudgetMs > 0.0f ? lp.lastBudgetMs : defaultBudgetMs,
                lp.getActiveVoiceCount(),
                config.maxVoices(),
                lp.renderDeadlineMissCount,
                hwUnderruns,
                lp.lastAudioAllocBytes,
                bufFill,
                minFill,
                bufCap,
                usedMb,
                maxMb,
                lp.getSampleRate());
    }

    // ---- Interactive 5-Bus Mixing Controls (Book of Truth 500ms Smooth Fades) ----

    public synchronized void setBusFaderGain(int busIdx, float gain, float rampMs) {
        if (busIdx < 0 || busIdx >= busFaderGains.length) return;
        busFaderGains[busIdx] = Math.max(0.0f, Math.min(1.5f, gain));
        applyAllBusGainsToLivePlayer(rampMs);
    }

    public synchronized void setBusMuted(int busIdx, boolean muted, float rampMs) {
        if (busIdx < 0 || busIdx >= busMuted.length) return;
        busMuted[busIdx] = muted;
        applyAllBusGainsToLivePlayer(rampMs);
    }

    public synchronized void setBusSoloed(int busIdx, boolean soloed, float rampMs) {
        if (busIdx < 0 || busIdx >= busSoloed.length) return;
        busSoloed[busIdx] = soloed;
        applyAllBusGainsToLivePlayer(rampMs);
    }

    public synchronized void setAllBusesMuted(boolean muted, float rampMs) {
        for (int i = 0; i < busMuted.length; i++) {
            busMuted[i] = muted;
            busSoloed[i] = false;
        }
        applyAllBusGainsToLivePlayer(rampMs);
    }

    private void applyAllBusGainsToLivePlayer(float rampMs) {
        if (livePlayer == null) return;
        boolean anySolo = false;
        for (boolean s : busSoloed) {
            if (s) { anySolo = true; break; }
        }
        for (int i = 0; i < buses.size(); i++) {
            boolean effectiveMute = busMuted[i] || (anySolo && !busSoloed[i]);
            float target = effectiveMute ? 0.0f : busFaderGains[i];
            livePlayer.setBusGain(i, target, rampMs);
        }
    }

    // ---- M5 Lock-Free Real-Time Parameter Editing (Zero Audio Device Restart) ----

    /** Updates track gain live via SPSC without restarting JavaSound; commits to model & undo history on release. */
    public synchronized void setTrackGainLive(int trackIndex, float gain, boolean commitToModel) {
        if (trackIndex < 0 || trackIndex >= tracks.size()) return;
        float clamped = Math.max(0.0f, Math.min(2.0f, Float.isFinite(gain) ? gain : 1.0f));
        if (livePlayer != null) {
            livePlayer.setTrackGain(trackIndex, clamped);
        }
        if (commitToModel) {
            pushUndoState();
            tracks.set(trackIndex, tracks.get(trackIndex).withGain(clamped));
            projectRevision++;
            notifyChanged();
        }
    }

    /** Updates track stereo pan live via SPSC without restarting JavaSound; commits to model & undo history on release. */
    public synchronized void setTrackPanLive(int trackIndex, float pan, boolean commitToModel) {
        if (trackIndex < 0 || trackIndex >= tracks.size()) return;
        float clamped = Math.max(-1.0f, Math.min(1.0f, Float.isFinite(pan) ? pan : 0.0f));
        if (livePlayer != null) {
            livePlayer.setTrackPan(trackIndex, clamped);
        }
        if (commitToModel) {
            pushUndoState();
            tracks.set(trackIndex, tracks.get(trackIndex).withPan(clamped));
            projectRevision++;
            notifyChanged();
        }
    }

    /** Live interactive track filter cutoff preview (non-destructive, cancelable via {@link #clearTrackCutoffPreview}). */
    public synchronized void setTrackCutoffPreview(int trackIndex, float cutoffHz) {
        if (trackIndex < 0 || trackIndex >= tracks.size()) return;
        if (livePlayer != null) {
            livePlayer.setTrackFilterCutoff(trackIndex, Math.max(20.0f, Math.min(20_000.0f, cutoffHz)));
        }
    }

    public synchronized void clearTrackCutoffPreview(int trackIndex) {
        if (trackIndex < 0 || trackIndex >= tracks.size()) return;
        if (livePlayer != null) {
            livePlayer.clearTrackFilterCutoffOverride(trackIndex);
        }
    }

    /** Live bus stereo width modulation via SPSC without restarting JavaSound. */
    public synchronized void setBusWidthLive(int busIndex, float width) {
        if (busIndex < 0 || busIndex >= buses.size()) return;
        if (livePlayer != null) {
            livePlayer.setBusWidth(busIndex, Math.max(0.0f, Math.min(2.0f, width)), false);
        }
    }

    /** Live bus effect wet modulation via SPSC without restarting JavaSound; commits to persisted EffectSpec on release. */
    public synchronized void setEffectWetLive(int busIndex, int effectIndex, float wet, boolean commitToModel) {
        if (busIndex < 0 || busIndex >= buses.size()) return;
        BusDef bus = buses.get(busIndex);
        if (effectIndex < 0 || effectIndex >= bus.effectSpecs().size()) return;
        EffectSpec fx = bus.effectSpecs().get(effectIndex);
        if (!fx.kind().supportsWetModulation()) return;
        float clamped = Math.max(0.0f, Math.min(1.0f, Float.isFinite(wet) ? wet : 0.0f));
        if (livePlayer != null) {
            livePlayer.setEffectWet(busIndex, effectIndex, clamped);
        }
        if (commitToModel) {
            pushUndoState();
            List<EffectSpec> updated = new ArrayList<>(bus.effectSpecs());
            updated.set(effectIndex, fx.withParameter(fx.kind().wetParameterIndex(), clamped));
            buses.set(busIndex, bus.withEffects(updated));
            projectRevision++;
            notifyChanged();
        }
    }

    public long intentionalRebuildCount() { return intentionalRebuildCount; }
    public long projectRevision() { return projectRevision; }

    // ---- Undo / Redo Snapshot History ----

    private ProjectSnapshot captureSnapshot() {
        return new ProjectSnapshot(
                bpm, tempoMap, lengthTicks, loopEndTick,resetOnLoop,
                List.copyOf(buses),
                List.copyOf(tracks),
                new LinkedHashMap<>(instruments),
                new LinkedHashMap<>(patterns),
                List.copyOf(arrangement),
                List.copyOf(automations));
    }

    private void pushUndoState() {
        if (undoStack.size() >= MAX_UNDO_DEPTH) {
            undoStack.removeLast();
        }
        undoStack.push(captureSnapshot());
        redoStack.clear();
    }

    private void restoreSnapshot(ProjectSnapshot snap) {
        this.bpm = snap.bpm();
        this.tempoMap = snap.tempoMap();
        this.lengthTicks = snap.lengthTicks();
        this.loopEndTick = snap.loopEndTick();
        this.resetOnLoop=snap.resetOnLoop();
        this.buses.clear(); this.buses.addAll(snap.buses());
        this.tracks.clear();
        this.tracks.addAll(snap.tracks());
        this.instruments.clear();
        this.instruments.putAll(snap.instruments());
        this.patterns.clear();
        this.patterns.putAll(snap.patterns());
        this.arrangement.clear();
        this.arrangement.addAll(snap.arrangement());
        this.automations.clear();
        this.automations.addAll(snap.automations());
        hotReloadIfPlaying();
        notifyChanged();
    }

    public synchronized boolean canUndo() { return !undoStack.isEmpty(); }
    public synchronized boolean canRedo() { return !redoStack.isEmpty(); }

    public synchronized boolean undo() {
        if (undoStack.isEmpty()) return false;
        redoStack.push(captureSnapshot());
        restoreSnapshot(undoStack.pop());
        return true;
    }

    public synchronized boolean redo() {
        if (redoStack.isEmpty()) return false;
        undoStack.push(captureSnapshot());
        restoreSnapshot(redoStack.pop());
        return true;
    }

    // ---- Editing Operations (Pattern, Arrangement, Instrument, Automation, File I/O) ----

    public synchronized void setBpm(double newBpm) {
        double clamped = Math.max(TempoMap.MIN_BPM, Math.min(TempoMap.MAX_BPM, newBpm));
        if (Math.abs(clamped - this.bpm) < 1e-6) return;
        pushUndoState();
        double ratio = clamped / Math.max(1.0, this.bpm);
        this.bpm = clamped;
        for (int i=0;i<buses.size();i++) {
            BusDef bus = buses.get(i);
            if (!bus.effectSpecs().isEmpty()) buses.set(i,BusDef.withEffects(i,bus.name(),bus.initialGain(),
                    bus.effectSpecs().stream().map(s -> s.withTempo(clamped)).toList()));
        }
        if (this.tempoMap == null || this.tempoMap.changes().size() <= 1) {
            this.tempoMap = TempoMap.constant(clamped);
        } else {
            List<TempoMap.TempoChange> scaled = new ArrayList<>();
            for (TempoMap.TempoChange tc : this.tempoMap.changes()) {
                double sb = Math.max(TempoMap.MIN_BPM, Math.min(TempoMap.MAX_BPM, tc.bpm() * ratio));
                scaled.add(new TempoMap.TempoChange(tc.tick(), sb));
            }
            this.tempoMap = TempoMap.of(scaled);
        }
        hotReloadIfPlaying();
        notifyChanged();
    }

    public synchronized void setLoopEnabled(boolean enabled) {
        this.loopEnabled = enabled;
        hotReloadIfPlaying();
        notifyChanged();
    }

    public synchronized List<EditableNote> extractNotes(String patternId) {
        Pattern pat = patterns.get(patternId);
        if (pat == null) return List.of();
        List<EditableNote> notes = new ArrayList<>();
        Map<Integer, List<NoteEvent>> pending = new LinkedHashMap<>();
        for (NoteEvent ev : pat.events()) {
            if (ev.type() == NoteEvent.Type.NOTE_ON) {
                pending.computeIfAbsent(ev.midiNote(), k -> new ArrayList<>()).add(ev);
            } else {
                List<NoteEvent> list = pending.get(ev.midiNote());
                if (list != null && !list.isEmpty()) {
                    NoteEvent on = list.remove(0);
                    long dur = Math.max(30L, ev.tickOffset() - on.tickOffset());
                    notes.add(new EditableNote(on.tickOffset(), dur, on.midiNote(), on.velocity(), on.instrumentId(), on.pitchChanges()));
                }
            }
        }
        // Close any trailing notes at pattern end
        for (List<NoteEvent> list : pending.values()) {
            for (NoteEvent on : list) {
                long dur = Math.max(30L, pat.lengthTicks() - on.tickOffset());
                notes.add(new EditableNote(on.tickOffset(), dur, on.midiNote(), on.velocity(), on.instrumentId(), on.pitchChanges()));
            }
        }
        notes.sort(Comparator.comparingLong(EditableNote::startTick).thenComparingInt(EditableNote::midiNote));
        return notes;
    }

    public synchronized void updatePatternNotes(String patternId, long lengthTicks, List<EditableNote> notes) {
        pushUndoState();
        Pattern.Builder pb = Pattern.builder(patternId, Math.max(ppq, lengthTicks));
        for (EditableNote n : notes) {
            if (n.startTick() >= 0 && n.startTick() < lengthTicks) {
                long end = n.startTick() + Math.max(30L, Math.min(n.durationTicks(), lengthTicks - n.startTick()));
                List<NoteEvent.PitchChange> changes = n.pitchChanges().stream()
                        .filter(change -> change.tickOffset() < Math.min(lengthTicks, end) - n.startTick()).toList();
                pb.addEvent(new NoteEvent(n.startTick(), NoteEvent.Type.NOTE_ON, 0, n.midiNote(), n.velocity(), 0,
                        n.instrumentId(), changes));
                pb.addEvent(NoteEvent.noteOff(Math.min(lengthTicks, end), n.midiNote()));
            }
        }
        patterns.put(patternId, pb.build());
        hotReloadIfPlaying();
        notifyChanged();
    }

    public synchronized String createNewPattern(long lengthTicks) {
        pushUndoState();
        int idx = patterns.size();
        String id = "pat_" + idx;
        while (patterns.containsKey(id)) {
            id = "pat_" + (++idx);
        }
        patterns.put(id, Pattern.builder(id, Math.max(ppq * 4L, lengthTicks)).build());
        notifyChanged();
        return id;
    }

    public synchronized void addArrangementEntry(int trackIndex, String patternId, long startTick, int repeatCount) {
        pushUndoState();
        arrangement.add(new ArrangementEntry(trackIndex, patternId, startTick, repeatCount));
        Pattern p = patterns.get(patternId);
        if (p != null) {
            long end = startTick + p.lengthTicks() * repeatCount;
            if (end > lengthTicks) {
                lengthTicks = end;
                loopEndTick = end;
            }
        }
        hotReloadIfPlaying();
        notifyChanged();
    }

    public synchronized void removeArrangementEntry(int index) {
        if (index >= 0 && index < arrangement.size()) {
            pushUndoState();
            arrangement.remove(index);
            hotReloadIfPlaying();
            notifyChanged();
        }
    }

    public synchronized void putInstrument(InstrumentDef updated) {
        pushUndoState();
        instruments.put(updated.id(), updated);
        hotReloadIfPlaying();
        notifyChanged();
    }

    public synchronized void setBusEffects(int busIndex, List<willow.music.tracker.core.dsp.EffectSpec> effects) {
        if (busIndex < 0 || busIndex >= buses.size()) throw new IllegalArgumentException("Invalid bus index");
        if (effects.size() > 32) throw new IllegalArgumentException("At most 32 effects per bus");
        pushUndoState();
        BusDef bus = buses.get(busIndex);
        buses.set(busIndex,BusDef.withEffects(busIndex,bus.name(),bus.initialGain(),effects));
        hotReloadIfPlaying(); notifyChanged();
    }

    public synchronized void assignTrackInstrument(int trackIndex, String instrumentId) {
        if (trackIndex < 0 || trackIndex >= tracks.size() || !instruments.containsKey(instrumentId)) return;
        pushUndoState();
        TrackDef old = tracks.get(trackIndex);
        tracks.set(trackIndex, new TrackDef(
                old.index(), old.name(), old.busName(), instrumentId,
                old.gain(), old.pan(), old.polyphonyLimit()));
        hotReloadIfPlaying();
        notifyChanged();
    }

    public synchronized void setAutomation(int index, AutomationCurve curve) {
        pushUndoState();
        if (index >= 0 && index < automations.size()) {
            automations.set(index, curve);
        } else {
            automations.add(curve);
        }
        hotReloadIfPlaying();
        notifyChanged();
    }

    public synchronized void importMidiFile(Path midiPath) throws IOException {
        SmfMidiImporter.ImportResult res = SmfMidiImporter.importFile(midiPath, config.sampleRate(), config.masterSeed());
        loadModule(res.module());
    }

    public synchronized int importDx7Sysex(Path syxPath) throws IOException {
        byte[] bytes = Files.readAllBytes(syxPath);
        List<InstrumentDef> imported = Dx7SysexImporter.importSysex(bytes, "dx7_imp");
        for (InstrumentDef inst : imported) {
            instruments.put(inst.id(), inst);
        }
        notifyChanged();
        return imported.size();
    }

    public synchronized void saveWtk(Path wtkPath) throws IOException {
        byte[] bytes = WtkCodec.encode(toModuleData(), true);
        Files.write(wtkPath, bytes);
    }

    /** Single-pass generic WTK open with zero implicit song-specific templates (M1 §1.1). */
    public synchronized void openWtk(Path wtkPath) throws IOException {
        byte[] bytes = Files.readAllBytes(wtkPath);
        loadModule(WtkCodec.decode(bytes));
    }

    public synchronized void importFc14(Path path) throws IOException {
        String fileName = path.getFileName().toString();
        int dot = fileName.lastIndexOf('.');
        loadModule(Fc14Importer.importModule(Files.readAllBytes(path), dot > 0 ? fileName.substring(0, dot) : fileName));
    }

    public void exportWav(Path wavPath) throws IOException {
        ModuleData snap = toModuleData();
        // Disable looping for clean finite WAV bounce
        ModuleData.Builder nonLoop = ModuleData.builder(snap.title())
                .metadata(snap.metadata())
                .renderIntent(snap.renderIntent())
                .ppq(snap.ppq()).tempoMap(snap.tempoMap()).lengthTicks(snap.lengthTicks());
        for (ProceduralAssetSpec a : snap.proceduralAssets().values()) nonLoop.addProceduralAsset(a);
        for (BusDef b : snap.buses()) nonLoop.addBus(b);
        for (InstrumentDef i : snap.instruments().values()) nonLoop.addInstrument(i);
        for (TrackDef t : snap.tracks()) nonLoop.addTrack(t);
        for (Pattern p : snap.patterns().values()) nonLoop.addPattern(p);
        for (ArrangementEntry a : snap.arrangement()) nonLoop.addArrangement(a);
        for (AutomationCurve c : snap.automations()) nonLoop.addAutomation(c);
        ModuleData bounce = nonLoop.build();

        TrackerPlayer offline = TrackerEngine.create(bounce, config);
        long endFrame = bounce.tempoMap().compile(config.sampleRate(),bounce.ppq()).tickToFrame(bounce.lengthTicks());
        int totalFrames = Math.toIntExact(endFrame + (long) Math.ceil(3.8 * config.sampleRate()));
        float[] l = new float[totalFrames];
        float[] r = new float[totalFrames];
        int block = config.internalBlockSize();
        for (int pos = 0; pos < totalFrames; pos += block) {
            offline.render(l, r, pos, Math.min(block, totalFrames - pos));
        }
        float gainL = outputLevels.master * outputLevels.left;
        float gainR = outputLevels.master * outputLevels.right;
        for (int i = 0; i < totalFrames; i++) {
            l[i] *= gainL;
            r[i] *= gainR;
        }
        WavWriter.writePcm16(wavPath, l, r, totalFrames, config.sampleRate());
    }

    // ---- Read-only getters ----

    public String title() { return title; }
    public int ppq() { return ppq; }
    public double bpm() { return bpm; }
    public TempoMap tempoMap() { return tempoMap; }
    public int realtimeWriteFrames() { return realtimeWriteFrames; }
    public double realtimeTargetBufferMs() { return realtimeTargetBufferMs; }
    public synchronized void setRealtimeAudioParams(int writeFrames, double targetBufferMs) {
        setRealtimeSettings(JavaSoundRealtimeAdapter.Settings.defaults(writeFrames, targetBufferMs));
    }
    public boolean loopEnabled() { return loopEnabled; }
    public long lengthTicks() { return lengthTicks; }
    public List<BusDef> buses() { return List.copyOf(buses); }
    public List<TrackDef> tracks() { return List.copyOf(tracks); }
    public Map<String, InstrumentDef> instruments() { return Map.copyOf(instruments); }
    public Map<String, Pattern> patterns() { return Map.copyOf(patterns); }
    public List<ArrangementEntry> arrangement() { return List.copyOf(arrangement); }
    public List<AutomationCurve> automations() { return List.copyOf(automations); }
    public boolean isPlaybackRunning() { return playbackRunning && audioAdapter != null && audioAdapter.isRunning(); }
    public long currentTick() { return livePlayer != null ? livePlayer.getCurrentTick() : 0L; }
    public int activeVoices() { return livePlayer != null ? livePlayer.getActiveVoiceCount() : 0; }
    public float masterPeakL() { return livePlayer != null ? livePlayer.peakL : 0.0f; }
    public float masterPeakR() { return livePlayer != null ? livePlayer.peakR : 0.0f; }
    public void setMasterVolume(float gain) { outputLevels.master = OutputLevels.checked(gain); }
    public void setLeftVolume(float gain) { outputLevels.left = OutputLevels.checked(gain); }
    public void setRightVolume(float gain) { outputLevels.right = OutputLevels.checked(gain); }
    public float masterVolume() { return outputLevels.master; }
    public float leftVolume() { return outputLevels.left; }
    public float rightVolume() { return outputLevels.right; }
    public float busFaderGain(int i) { return (i >= 0 && i < busFaderGains.length) ? busFaderGains[i] : 1.0f; }
    public boolean isBusMuted(int i) { return (i >= 0 && i < busMuted.length) && busMuted[i]; }
    public boolean isBusSoloed(int i) { return (i >= 0 && i < busSoloed.length) && busSoloed[i]; }
    public float liveBusGain(int i) { return (livePlayer != null && i >= 0 && i < buses.size()) ? livePlayer.getBusGain(i) : 0.0f; }
}
