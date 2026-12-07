package willow.music.tracker.benchmarks;

import com.sun.management.ThreadMXBean;
import willow.music.tracker.api.EngineConfig;
import willow.music.tracker.core.WillowTrackerPlayer;
import willow.music.tracker.core.instrument.AdsrParams;
import willow.music.tracker.core.instrument.InstrumentDef;
import willow.music.tracker.core.instrument.Waveform;
import willow.music.tracker.core.sequencer.ArrangementEntry;
import willow.music.tracker.core.sequencer.BusDef;
import willow.music.tracker.core.sequencer.ModuleData;
import willow.music.tracker.core.sequencer.Pattern;
import willow.music.tracker.core.sequencer.TrackDef;
import willow.music.tracker.examples.M5FullMixAndStemsDemoMain;
import willow.music.tracker.presets.VeridisQuoPresets;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.util.Arrays;

/**
 * M7 Real-Time Performance & Allocation Benchmark.
 *
 * <p>Measures p50/p95/p99/max block render latency (256 frames @ 48 kHz; deadline 5.33 ms,
 * headroom target 2.67 ms), steady-state heap allocation bytes, and GC counts across:
 * <ol>
 *   <li>128 Active Voices — PolyBLEP Saw + ADSR</li>
 *   <li>128 Active Voices — 6-OP PM/FM (FM Pipes patch)</li>
 *   <li>Veridis Quo 10-Track + 5 Isolated Bus DSP Reference Load</li>
 * </ol>
 */
public final class EngineBenchmarkMain {

    private static final int WARMUP_BLOCKS = 1_000;
    private static final int MEASURE_BLOCKS = 2_000;

    public static void main(String[] args) {
        System.out.println("=== WillowTracker Engine Performance Benchmark (M7) ===");
        System.out.printf("Hardware/JVM: %s %s (%d cores) | %s %s%n",
                System.getProperty("os.name"),
                System.getProperty("os.arch"),
                Runtime.getRuntime().availableProcessors(),
                System.getProperty("java.vm.name"),
                System.getProperty("java.version"));
        System.out.println("Format: 48 kHz Stereo Float32 | Block: 256 frames | Deadline: 5.333 ms | Target p99: < 2.667 ms");
        System.out.println();

        EngineConfig cfg = EngineConfig.defaults();

        // Scenario 1: 128-Voice Basic PolyBLEP Saw
        InstrumentDef saw128 = InstrumentDef.builder("bench_saw")
                .waveform(Waveform.SAW)
                .gain(0.08f)
                .ampEnvelope(AdsrParams.of(5.0f, 50.0f, 0.9f, 100.0f))
                .build();
        runScenario("128-Voice PolyBLEP Saw", buildDenseStressModule("128 Saw", saw128, 128), cfg);

        // Scenario 2: 128-Voice 6-OP PM/FM (FM Pipes)
        InstrumentDef fm128 = VeridisQuoPresets.fmPipes();
        runScenario("128-Voice 6-OP PM/FM (FM Pipes)", buildDenseStressModule("128 FM", fm128, 128), cfg);

        // Scenario 3: Reference 10-Track + 5 Isolated Bus DSP Mix
        ModuleData refMix = M5FullMixAndStemsDemoMain.buildOriginalFullShowcase(cfg.sampleRate(), cfg.masterSeed(), true);
        runScenario("Veridis Quo 10-Track + 5-Bus Full DSP", refMix, cfg);
    }

    private static ModuleData buildDenseStressModule(String title, InstrumentDef inst, int voices) {
        long len = 960L * 4 * 8; // 8 bars
        Pattern.Builder pb = Pattern.builder("dense", len);
        for (int v = 0; v < voices; v++) {
            int midi = 36 + (v % 48);
            pb.addNote(0L, len - 20L, v + 1, midi, 0.7f);
        }
        return ModuleData.builder(title)
                .ppq(960)
                .bpm(120.0)
                .addBus(BusDef.of(0, "main"))
                .addInstrument(inst)
                .addTrack(TrackDef.of(0, "stress", "main", inst.id(), voices))
                .addPattern(pb.build())
                .addArrangement(ArrangementEntry.of(0, "dense", 0L))
                .loop(0L, len)
                .build();
    }

    private static void runScenario(String name, ModuleData module, EngineConfig cfg) {
        WillowTrackerPlayer player = new WillowTrackerPlayer(module, cfg);
        int block = cfg.internalBlockSize();
        float[] left = new float[block];
        float[] right = new float[block];

        // Warmup JIT
        for (int i = 0; i < WARMUP_BLOCKS; i++) {
            player.render(left, right, 0, block);
        }

        // Pre-allocate timing array BEFORE measuring steady-state audio thread allocations
        long[] nanos = new long[MEASURE_BLOCKS];
        ThreadMXBean tBean = (ManagementFactory.getThreadMXBean() instanceof ThreadMXBean sun) ? sun : null;
        long gcBefore = totalGcCount();
        long allocBefore = tBean != null ? tBean.getCurrentThreadAllocatedBytes() : -1L;

        int activeVoicesSnapshot = 0;
        for (int i = 0; i < MEASURE_BLOCKS; i++) {
            long t0 = System.nanoTime();
            player.render(left, right, 0, block);
            nanos[i] = System.nanoTime() - t0;
            if (i == MEASURE_BLOCKS / 2) {
                activeVoicesSnapshot = player.getActiveVoiceCount();
            }
        }

        long allocAfter = tBean != null ? tBean.getCurrentThreadAllocatedBytes() : -1L;
        long gcAfter = totalGcCount();

        Arrays.sort(nanos);
        double p50 = nanos[(int) (MEASURE_BLOCKS * 0.50)] / 1e6;
        double p95 = nanos[(int) (MEASURE_BLOCKS * 0.95)] / 1e6;
        double p99 = nanos[(int) (MEASURE_BLOCKS * 0.99)] / 1e6;
        double max = nanos[MEASURE_BLOCKS - 1] / 1e6;
        double budgetMs = (block * 1000.0) / cfg.sampleRate();
        double p99LoadPct = (p99 / budgetMs) * 100.0;
        long allocatedBytes = (tBean != null) ? (allocAfter - allocBefore) : -1L;

        System.out.printf("%-40s | voices=%3d | p50=%.3fms p95=%.3fms p99=%.3fms (%.1f%% RT) max=%.3fms | alloc=%d B | GC=%d%n",
                name, activeVoicesSnapshot, p50, p95, p99, p99LoadPct, max, allocatedBytes, (gcAfter - gcBefore));
    }

    private static long totalGcCount() {
        long count = 0L;
        for (GarbageCollectorMXBean gc : ManagementFactory.getGarbageCollectorMXBeans()) {
            long c = gc.getCollectionCount();
            if (c > 0) count += c;
        }
        return count;
    }
}
