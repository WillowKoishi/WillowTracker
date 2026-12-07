package willow.music.tracker.editor;

import willow.music.tracker.adapter.JavaSoundRealtimeAdapter;
import willow.music.tracker.api.EngineConfig;
import willow.music.tracker.api.TrackerPlayer;
import willow.music.tracker.codec.BinaryModuleCodec;
import willow.music.tracker.codec.Dx7SysexImporter;
import willow.music.tracker.codec.SmfMidiImporter;
import willow.music.tracker.core.WillowTrackerPlayer;
import willow.music.tracker.core.automation.AutomationCurve;
import willow.music.tracker.core.instrument.InstrumentDef;
import willow.music.tracker.core.sequencer.ArrangementEntry;
import willow.music.tracker.core.sequencer.BusDef;
import willow.music.tracker.core.sequencer.ModuleData;
import willow.music.tracker.core.sequencer.NoteEvent;
import willow.music.tracker.core.sequencer.Pattern;
import willow.music.tracker.core.sequencer.TempoMap;
import willow.music.tracker.core.sequencer.TrackDef;
import willow.music.tracker.examples.M5FullMixAndStemsDemoMain;
import willow.music.tracker.examples.VeridisQuoArrangementBuilder;
import willow.music.tracker.io.WavWriter;
import willow.music.tracker.presets.VeridisQuoBusConfig;

import javax.sound.sampled.LineUnavailableException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Headless, testable project model & live playback coordinator for the M8 WillowTracker Editor GUI.
 *
 * <p>Holds mutable project structures (notes, patterns, arrangement, instruments, automations, bus states),
 * compiles immutable {@link ModuleData} snapshots on demand, and drives live playback through
 * {@link WillowTrackerPlayer} + {@link JavaSoundRealtimeAdapter} with real-time master metering.
 */
public final class EditorProjectModel {

    public record EditableNote(long startTick, long durationTicks, int midiNote, float velocity) {
    }

    public interface Listener {
        void onProjectChanged();
    }

    /**
     * Immutable snapshot of real-time engine & JVM performance telemetry for UI display.
     */
    public record PerfSnapshot(
            boolean running,
            float dspCpuPct,
            float dspCpuPeakPct,
            float renderMs,
            float budgetMs,
            int activeVoices,
            int maxVoices,
            long xrunCount,
            long lastAudioAllocBytes,
            float bufferFillPct,
            float bufferCapacityMs,
            long heapUsedMb,
            long heapMaxMb,
            int sampleRate) {
    }

    /**
     * Lightweight peak-metering, DSP performance telemetry & lock-free oscilloscope proxy
     * wrapping a {@link TrackerPlayer}. All audio-thread updates are strictly zero-allocation.
     */
    private static final class MeteredPlayerProxy implements TrackerPlayer {
        private static final int SCOPE_SIZE = 256;
        private static final int CPU_HIST_SIZE = 64;
        private static final com.sun.management.ThreadMXBean THREAD_ALLOC_BEAN = resolveAllocBean();

        private final WillowTrackerPlayer rawPlayer;
        private final TrackerPlayer delegate;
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
        volatile long xrunCount;
        volatile long lastAudioAllocBytes;
        private int blockCounter;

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

        MeteredPlayerProxy(WillowTrackerPlayer delegate) {
            this.rawPlayer = delegate;
            this.delegate = delegate;
        }

        float copyTrackWaveform(int trackIndex, float[] dst) {
            return rawPlayer.copyTrackWaveform(trackIndex, dst);
        }

        @Override
        public void render(float[] left, float[] right, int offset, int frames) {
            long allocBefore = (THREAD_ALLOC_BEAN != null && (blockCounter & 7) == 0)
                    ? THREAD_ALLOC_BEAN.getCurrentThreadAllocatedBytes() : -1L;
            long t0 = System.nanoTime();
            delegate.render(left, right, offset, frames);
            long elapsedNs = System.nanoTime() - t0;
            if (allocBefore >= 0L) {
                long delta = THREAD_ALLOC_BEAN.getCurrentThreadAllocatedBytes() - allocBefore;
                lastAudioAllocBytes = Math.max(0L, delta);
            }
            blockCounter++;

            double budgetNs = (frames * 1_000_000_000.0) / Math.max(1, delegate.getSampleRate());
            float instCpu = (budgetNs > 0.0) ? (float) Math.min(999.0, (elapsedNs * 100.0) / budgetNs) : 0.0f;
            dspCpuPct = (dspCpuPct == 0.0f) ? instCpu : (dspCpuPct * 0.82f + instCpu * 0.18f);
            dspCpuPeakPct = Math.max(instCpu, dspCpuPeakPct * 0.988f);
            lastRenderMs = (float) (elapsedNs / 1_000_000.0);
            lastBudgetMs = (float) (budgetNs / 1_000_000.0);
            if (elapsedNs > budgetNs && frames > 0) {
                xrunCount++;
            }
            int hp = cpuHistWritePos;
            cpuHist[hp] = dspCpuPct;
            cpuHistWritePos = (hp + 1) & (CPU_HIST_SIZE - 1);

            float maxL = 0.0f;
            float maxR = 0.0f;
            int wp = scopeWritePos;
            // Downsample by 2 for wide readable retro oscilloscope window
            for (int i = 0; i < frames; i++) {
                float sl = left[offset + i];
                float sr = right[offset + i];
                float al = Math.abs(sl);
                float ar = Math.abs(sr);
                if (al > maxL) maxL = al;
                if (ar > maxR) maxR = ar;
                if ((i & 1) == 0) {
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
    }

    private final EngineConfig config;
    private final List<Listener> listeners = new ArrayList<>();

    private String title;
    private int ppq;
    private double bpm;
    private boolean loopEnabled;
    private long loopStartTick;
    private long loopEndTick;
    private long lengthTicks;

    private final List<BusDef> buses = new ArrayList<>();
    private final List<TrackDef> tracks = new ArrayList<>();
    private final Map<String, InstrumentDef> instruments = new LinkedHashMap<>();
    private final Map<String, Pattern> patterns = new LinkedHashMap<>();
    private final List<ArrangementEntry> arrangement = new ArrayList<>();
    private final List<AutomationCurve> automations = new ArrayList<>();

    // Interactive bus mixer state (persists across live reloads)
    private float[] busFaderGains = new float[0];
    private boolean[] busMuted = new boolean[0];
    private boolean[] busSoloed = new boolean[0];

    private MeteredPlayerProxy livePlayer;
    private JavaSoundRealtimeAdapter audioAdapter;
    private volatile boolean playbackRunning;
    private final Object auditionLock = new Object();
    private volatile JavaSoundRealtimeAdapter activeAuditionAdapter;

    public EditorProjectModel() {
        this(EngineConfig.defaults());
    }

    public EditorProjectModel(EngineConfig config) {
        this.config = config;
        loadModule(M5FullMixAndStemsDemoMain.buildOriginalFullShowcase(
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

    public synchronized void loadVeridisQuoFullArrangement() {
        loadModule(VeridisQuoArrangementBuilder.buildFullArrangement(
                config.sampleRate(), config.masterSeed(), true));
    }

    public synchronized void loadOriginalShowcase() {
        loadModule(M5FullMixAndStemsDemoMain.buildOriginalFullShowcase(
                config.sampleRate(), config.masterSeed(), true));
    }

    public synchronized byte[] exportWtkBytes() throws IOException {
        return BinaryModuleCodec.encode(toModuleData(), true);
    }

    public synchronized void openWtkBytes(byte[] bytes) throws IOException {
        ModuleData raw = BinaryModuleCodec.decode(bytes);
        double fileBpm = raw.tempoMap().getBpmAtTick(0L);
        ModuleData withFx = BinaryModuleCodec.decode(bytes, VeridisQuoBusConfig.fiveIsolatedBuses(fileBpm));
        loadModule(withFx);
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
        this.title = m.title();
        this.ppq = m.ppq();
        this.bpm = m.tempoMap().getBpmAtTick(0L);
        this.lengthTicks = m.lengthTicks();
        this.loopEnabled = m.loopEnabled();
        this.loopStartTick = m.loopStartTick();
        this.loopEndTick = m.loopEndTick() > 0 ? m.loopEndTick() : m.lengthTicks();

        this.buses.clear();
        this.buses.addAll(m.buses());
        this.tracks.clear();
        this.tracks.addAll(m.tracks());
        this.instruments.clear();
        this.instruments.putAll(m.instruments());
        this.patterns.clear();
        this.patterns.putAll(m.patterns());
        this.arrangement.clear();
        this.arrangement.addAll(m.arrangement());
        this.automations.clear();
        this.automations.addAll(m.automations());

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
                .ppq(ppq)
                .tempoMap(TempoMap.constant(bpm))
                .lengthTicks(Math.max(ppq * 4L, lengthTicks));
        if (loopEnabled && loopEndTick > loopStartTick) {
            mb.loop(loopStartTick, loopEndTick);
        }
        // Refresh bus DSP chains cleanly at current BPM
        List<BusDef> veridisBuses = VeridisQuoBusConfig.fiveIsolatedBuses(bpm);
        Map<String, BusDef> fxTemplates = new LinkedHashMap<>();
        for (BusDef vb : veridisBuses) fxTemplates.put(vb.name(), vb);

        for (int i = 0; i < buses.size(); i++) {
            BusDef b = buses.get(i);
            BusDef tmpl = fxTemplates.get(b.name());
            mb.addBus(new BusDef(i, b.name(), busFaderGains[i],
                    tmpl != null ? tmpl.effectFactories() : b.effectFactories()));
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
        if (playbackRunning) {
            return;
        }
        long resumeTick = (livePlayer != null && !livePlayer.isFinished()) ? livePlayer.getCurrentTick() : 0L;
        rebuildPlayerAtTick(resumeTick, true);
        audioAdapter = new JavaSoundRealtimeAdapter(livePlayer, 1024);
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
        }
    }

    public synchronized void seekToTick(long tick) {
        if (livePlayer != null) {
            livePlayer.seekToTick(Math.max(0L, tick));
        }
    }

    private void rebuildPlayerAtTick(long tick, boolean playing) {
        ModuleData snap = toModuleData();
        WillowTrackerPlayer raw = new WillowTrackerPlayer(snap, config);
        raw.setTrackScopesEnabled(true);
        if (!playing) {
            raw.pause();
        }
        if (tick > 0L) {
            raw.seekToTick(tick);
        }
        this.livePlayer = new MeteredPlayerProxy(raw);
        applyAllBusGainsToLivePlayer(0.0f);
    }

    private void hotReloadIfPlaying() {
        boolean wasPlaying = playbackRunning;
        long curTick = livePlayer != null ? livePlayer.getCurrentTick() : 0L;
        if (wasPlaying) {
            pausePlayback();
            try {
                rebuildPlayerAtTick(curTick, true);
                audioAdapter = new JavaSoundRealtimeAdapter(livePlayer, 1024);
                audioAdapter.start();
                playbackRunning = true;
            } catch (LineUnavailableException ignored) {
                playbackRunning = false;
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
            ModuleData mod = ModuleData.builder("Audition")
                    .ppq(ppq).bpm(bpm)
                    .addBus(BusDef.of(0, "aud"))
                    .addInstrument(inst)
                    .addTrack(TrackDef.of(0, "aud", "aud", inst.id(), Math.max(4, midiNotes.length)))
                    .addPattern(pb.build())
                    .addArrangement(ArrangementEntry.of(0, "aud", 0L))
                    .lengthTicks(durTicks + ppq)
                    .build();
            WillowTrackerPlayer p = new WillowTrackerPlayer(mod, config);
            JavaSoundRealtimeAdapter out = new JavaSoundRealtimeAdapter(p, 1024);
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
        if (lp != null && playbackRunning) {
            return lp.copyTrackWaveform(trackIndex, out);
        }
        java.util.Arrays.fill(out, 0.0f);
        return 0.0f;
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
        float bufCap = ad != null ? ad.getBufferCapacityMs() : 170.7f;
        float bufFill = (run && ad != null) ? ad.getBufferFillPercent() : 0.0f;
        if (!run) {
            return new PerfSnapshot(
                    false, 0.0f, 0.0f, 0.0f, (1024.0f * 1000.0f) / config.sampleRate(),
                    0, config.maxVoices(), 0L, 0L, 0.0f, bufCap, usedMb, maxMb, config.sampleRate());
        }
        return new PerfSnapshot(
                true,
                lp.dspCpuPct,
                lp.dspCpuPeakPct,
                lp.lastRenderMs,
                lp.lastBudgetMs > 0.0f ? lp.lastBudgetMs : (1024.0f * 1000.0f) / config.sampleRate(),
                lp.getActiveVoiceCount(),
                config.maxVoices(),
                lp.xrunCount,
                lp.lastAudioAllocBytes,
                bufFill,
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

    // ---- Editing Operations (Pattern, Arrangement, Instrument, Automation, File I/O) ----

    public synchronized void setBpm(double newBpm) {
        this.bpm = Math.max(TempoMap.MIN_BPM, Math.min(TempoMap.MAX_BPM, newBpm));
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
                    notes.add(new EditableNote(on.tickOffset(), dur, on.midiNote(), on.velocity()));
                }
            }
        }
        // Close any trailing notes at pattern end
        for (List<NoteEvent> list : pending.values()) {
            for (NoteEvent on : list) {
                long dur = Math.max(30L, pat.lengthTicks() - on.tickOffset());
                notes.add(new EditableNote(on.tickOffset(), dur, on.midiNote(), on.velocity()));
            }
        }
        notes.sort(Comparator.comparingLong(EditableNote::startTick).thenComparingInt(EditableNote::midiNote));
        return notes;
    }

    public synchronized void updatePatternNotes(String patternId, long lengthTicks, List<EditableNote> notes) {
        Pattern.Builder pb = Pattern.builder(patternId, Math.max(ppq, lengthTicks));
        for (EditableNote n : notes) {
            if (n.startTick() >= 0 && n.startTick() < lengthTicks) {
                pb.addNote(n.startTick(), Math.max(30L, Math.min(n.durationTicks(), lengthTicks - n.startTick())),
                        n.midiNote(), n.velocity());
            }
        }
        patterns.put(patternId, pb.build());
        hotReloadIfPlaying();
        notifyChanged();
    }

    public synchronized String createNewPattern(long lengthTicks) {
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
            arrangement.remove(index);
            hotReloadIfPlaying();
            notifyChanged();
        }
    }

    public synchronized void putInstrument(InstrumentDef updated) {
        instruments.put(updated.id(), updated);
        hotReloadIfPlaying();
        notifyChanged();
    }

    public synchronized void assignTrackInstrument(int trackIndex, String instrumentId) {
        if (trackIndex < 0 || trackIndex >= tracks.size() || !instruments.containsKey(instrumentId)) return;
        TrackDef old = tracks.get(trackIndex);
        tracks.set(trackIndex, new TrackDef(
                old.index(), old.name(), old.busName(), instrumentId,
                old.gain(), old.pan(), old.polyphonyLimit()));
        hotReloadIfPlaying();
        notifyChanged();
    }

    public synchronized void setAutomation(int index, AutomationCurve curve) {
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
        byte[] bytes = BinaryModuleCodec.encode(toModuleData(), true);
        Files.write(wtkPath, bytes);
    }

    public synchronized void openWtk(Path wtkPath) throws IOException {
        byte[] bytes = Files.readAllBytes(wtkPath);
        ModuleData raw = BinaryModuleCodec.decode(bytes);
        double fileBpm = raw.tempoMap().getBpmAtTick(0L);
        ModuleData withFx = BinaryModuleCodec.decode(bytes, VeridisQuoBusConfig.fiveIsolatedBuses(fileBpm));
        loadModule(withFx);
    }

    public void exportWav(Path wavPath) throws IOException {
        ModuleData snap = toModuleData();
        // Disable looping for clean finite WAV bounce
        ModuleData.Builder nonLoop = ModuleData.builder(snap.title())
                .ppq(snap.ppq()).tempoMap(snap.tempoMap()).lengthTicks(snap.lengthTicks());
        for (BusDef b : snap.buses()) nonLoop.addBus(b);
        for (InstrumentDef i : snap.instruments().values()) nonLoop.addInstrument(i);
        for (TrackDef t : snap.tracks()) nonLoop.addTrack(t);
        for (Pattern p : snap.patterns().values()) nonLoop.addPattern(p);
        for (ArrangementEntry a : snap.arrangement()) nonLoop.addArrangement(a);
        for (AutomationCurve c : snap.automations()) nonLoop.addAutomation(c);
        ModuleData bounce = nonLoop.build();

        WillowTrackerPlayer offline = new WillowTrackerPlayer(bounce, config);
        double sec = (bounce.lengthTicks() / (double) bounce.ppq()) * (60.0 / bpm) + 3.8;
        int totalFrames = (int) Math.ceil(sec * config.sampleRate());
        float[] l = new float[totalFrames];
        float[] r = new float[totalFrames];
        int block = config.internalBlockSize();
        for (int pos = 0; pos < totalFrames; pos += block) {
            offline.render(l, r, pos, Math.min(block, totalFrames - pos));
        }
        WavWriter.writePcm16(wavPath, l, r, totalFrames, config.sampleRate());
    }

    // ---- Read-only getters ----

    public String title() { return title; }
    public int ppq() { return ppq; }
    public double bpm() { return bpm; }
    public boolean loopEnabled() { return loopEnabled; }
    public long lengthTicks() { return lengthTicks; }
    public List<BusDef> buses() { return List.copyOf(buses); }
    public List<TrackDef> tracks() { return List.copyOf(tracks); }
    public Map<String, InstrumentDef> instruments() { return Map.copyOf(instruments); }
    public Map<String, Pattern> patterns() { return Map.copyOf(patterns); }
    public List<ArrangementEntry> arrangement() { return List.copyOf(arrangement); }
    public List<AutomationCurve> automations() { return List.copyOf(automations); }
    public boolean isPlaybackRunning() { return playbackRunning; }
    public long currentTick() { return livePlayer != null ? livePlayer.getCurrentTick() : 0L; }
    public int activeVoices() { return livePlayer != null ? livePlayer.getActiveVoiceCount() : 0; }
    public float masterPeakL() { return livePlayer != null ? livePlayer.peakL : 0.0f; }
    public float masterPeakR() { return livePlayer != null ? livePlayer.peakR : 0.0f; }
    public float busFaderGain(int i) { return (i >= 0 && i < busFaderGains.length) ? busFaderGains[i] : 1.0f; }
    public boolean isBusMuted(int i) { return (i >= 0 && i < busMuted.length) && busMuted[i]; }
    public boolean isBusSoloed(int i) { return (i >= 0 && i < busSoloed.length) && busSoloed[i]; }
    public float liveBusGain(int i) { return (livePlayer != null && i >= 0 && i < buses.size()) ? livePlayer.getBusGain(i) : 0.0f; }
}
