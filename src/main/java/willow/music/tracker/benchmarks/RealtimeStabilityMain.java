package willow.music.tracker.benchmarks;

import willow.music.tracker.adapter.JavaSoundRealtimeAdapter;
import willow.music.tracker.api.*;
import willow.music.tracker.core.WillowTrackerPlayer;
import willow.music.tracker.core.diagnostics.TimingStats;
import willow.music.tracker.core.sequencer.*;
import willow.music.tracker.examples.VeridisQuoArrangementBuilder;
import willow.music.tracker.presets.VeridisQuoPresets;
import java.nio.file.*;
import java.io.*;
import javax.sound.sampled.AudioSystem;

/** Real wall-clock JavaSound test; silent PCM at the final host boundary avoids a 30-minute audible loop. */
public final class RealtimeStabilityMain {
    private RealtimeStabilityMain() { }
    public static void main(String[] args) throws Exception {
        Path output = Path.of(args[0]);
        int seconds = args.length > 1 ? Integer.parseInt(args[1]) : 1800;
        int sr = args.length > 2 ? Integer.parseInt(args[2]) : 48000;
        var mode = args.length > 3 ? JavaSoundRealtimeAdapter.Mode.valueOf(args[3]) : JavaSoundRealtimeAdapter.Mode.BUFFERED;
        int frames = args.length > 4 ? Integer.parseInt(args[4]) : 512;
        double ms = args.length > 5 ? Double.parseDouble(args[5]) : 40;
        int voices = args.length > 6 ? Integer.parseInt(args[6]) : 0;
        boolean scopes = args.length > 7 && Boolean.parseBoolean(args[7]);
        int targetBlocks = args.length > 8 ? Integer.parseInt(args[8]) : 4;
        EngineConfig cfg = EngineConfig.builder().sampleRate(sr).build();
        ModuleData mod;
        if (voices == 0) mod = VeridisQuoArrangementBuilder.buildFullArrangement(sr, cfg.masterSeed(), true);
        else {
            var patch = VeridisQuoPresets.fmPipes();
            var pattern = Pattern.builder("stress", 960L * 7200);
            for (int i = 0; i < voices; i++) pattern.addNote(0, 960L * 7199, 48 + i % 36, .6f);
            mod = ModuleData.builder("FM stress " + voices).bpm(120).ppq(960)
                    .addBus(BusDef.of(0, "test")).addInstrument(patch)
                    .addTrack(TrackDef.of(0, "test", "test", patch.id(), voices)).addPattern(pattern.build())
                    .addArrangement(ArrangementEntry.of(0, "stress", 0)).lengthTicks(960L * 7200).build();
        }
        WillowTrackerPlayer raw = new WillowTrackerPlayer(mod, cfg);
        raw.setTrackScopesEnabled(scopes);
        raw.setRenderTimingsEnabled(true);
        TrackerPlayer quiet = new QuietPlayer(raw);
        var adapter = new JavaSoundRealtimeAdapter(quiet, new JavaSoundRealtimeAdapter.Settings(frames, ms, 8, targetBlocks, .5, mode));
        Files.createDirectories(output.toAbsolutePath().getParent());
        long start = System.nanoTime();
        try (PrintWriter report = new PrintWriter(Files.newBufferedWriter(output))) {
            report.println("# os=" + System.getProperty("os.name") + " " + System.getProperty("os.version")
                    + ";jvm=" + System.getProperty("java.runtime.version") + ";cpu=" + System.getenv("PROCESSOR_IDENTIFIER"));
            for (var mixer : AudioSystem.getMixerInfo()) report.println("# device=" + mixer);
            report.println("# sampleRate=" + sr + ";mode=" + mode + ";frames=" + frames + ";targetMs=" + ms
                    + ";voices=" + voices + ";targetBlocks=" + targetBlocks + ";trackScopes=" + scopes + ";output=silent host PCM;window=8192 samples");
            report.println("seconds,voices,coreP50ms,coreP95ms,coreP99ms,coreMaxms,adapterP99ms,adapterMaxms,encodeP99ms,writeP99ms,cycleP99ms,producerWaitP99ms,consumerWaitP99ms,ringUnderflow,unexpectedStop,lowWaterAlerts,minHardwarePct,ringMs,queuedMs,prefillFrames,coreMisses,adapterMisses");
            adapter.start();
            for (int elapsed = 0; elapsed < seconds; elapsed++) {
                Thread.sleep(1000);
                if (adapter.failure() != null) throw new IllegalStateException("Realtime output failed", adapter.failure());
                if ((elapsed + 1) % 10 != 0 && elapsed + 1 != seconds) continue;
                var core = raw.blockTimings().snapshot(); var render = adapter.renderStats().snapshot();
                report.printf(java.util.Locale.ROOT,
                        "%.3f,%d,%.6f,%.6f,%.6f,%.6f,%.6f,%.6f,%.6f,%.6f,%.6f,%.6f,%.6f,%d,%d,%d,%.3f,%.3f,%.3f,%d,%d,%d%n",
                        (System.nanoTime() - start) / 1e9, raw.getActiveVoiceCount(), core.p50Ns()/1e6, core.p95Ns()/1e6,
                        core.p99Ns()/1e6, core.maxNs()/1e6, render.p99Ns()/1e6, render.maxNs()/1e6,
                        adapter.encodeStats().snapshot().p99Ns()/1e6, adapter.writeStats().snapshot().p99Ns()/1e6,
                        adapter.cycleStats().snapshot().p99Ns()/1e6, adapter.producerWaitStats().snapshot().p99Ns()/1e6,
                        adapter.consumerWaitStats().snapshot().p99Ns()/1e6, adapter.getRingUnderflowCount(), adapter.getUnexpectedStopCount(),
                        adapter.getLowWaterAlertCount(), adapter.getMinBufferFillPercent(), adapter.getRingLatencyMs(),
                        adapter.getQueuedLatencyMs(), adapter.getPrefillFrames(), core.deadlineMisses(), render.deadlineMisses());
                report.flush();
            }
            report.println("# completed=true");
        } finally { adapter.close(); }
        System.out.println("Completed " + output);
    }

    private record QuietPlayer(TrackerPlayer delegate) implements TrackerPlayer {
        public void render(float[] l, float[] r, int offset, int frames) {
            delegate.render(l, r, offset, frames);
            java.util.Arrays.fill(l, offset, offset + frames, 0);
            java.util.Arrays.fill(r, offset, offset + frames, 0);
        }
        public void play() { delegate.play(); } public void pause() { delegate.pause(); }
        public void stop() { delegate.stop(); } public void seekToTick(long t) { delegate.seekToTick(t); }
        public boolean isPlaying() { return delegate.isPlaying(); } public boolean isFinished() { return delegate.isFinished(); }
        public long getCurrentSampleFrame() { return delegate.getCurrentSampleFrame(); }
        public long getCurrentTick() { return delegate.getCurrentTick(); }
        public int getActiveVoiceCount() { return delegate.getActiveVoiceCount(); }
        public int getSampleRate() { return delegate.getSampleRate(); }
        public void setBusGain(String b, float g, float ms) { delegate.setBusGain(b,g,ms); }
        public void setBusGain(int b, float g, float ms) { delegate.setBusGain(b,g,ms); }
        public int getBusIndex(String b) { return delegate.getBusIndex(b); }
        public float getBusGain(int b) { return delegate.getBusGain(b); }
    }
}
