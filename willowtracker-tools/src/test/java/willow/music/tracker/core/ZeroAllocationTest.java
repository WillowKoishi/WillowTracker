package willow.music.tracker.core;

import com.sun.management.ThreadMXBean;
import org.junit.jupiter.api.Test;
import willow.music.tracker.api.EngineConfig;
import willow.music.tracker.core.sequencer.ArrangementEntry;
import willow.music.tracker.core.sequencer.BusDef;
import willow.music.tracker.core.sequencer.ModuleData;
import willow.music.tracker.core.sequencer.Pattern;
import willow.music.tracker.core.sequencer.TrackDef;
import willow.music.tracker.examples.OriginalDemoSong;
import willow.music.tracker.presets.VeridisQuoPresets;

import java.lang.management.ManagementFactory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ZeroAllocationTest {

    @Test
    void steadyStateRenderAndBusControlAllocateZeroBytes() {
        java.lang.management.ThreadMXBean baseBean = ManagementFactory.getThreadMXBean();
        assertTrue(baseBean instanceof ThreadMXBean, "Expected Sun/HotSpot ThreadMXBean");
        ThreadMXBean bean = (ThreadMXBean) baseBean;
        assertTrue(bean.isThreadAllocatedMemorySupported(), "Thread allocation tracking must be supported");

        ModuleData song = OriginalDemoSong.create(true);
        EngineConfig cfg = EngineConfig.defaults();
        WillowTrackerPlayer player = new WillowTrackerPlayer(song, cfg);

        int block = cfg.internalBlockSize();
        float[] left = new float[block];
        float[] right = new float[block];
        int melodyBusIdx = player.getBusIndex("melody");

        // Warm up JIT and class loading
        for (int i = 0; i < 400; i++) {
            if (i % 50 == 0) {
                player.setBusGain(melodyBusIdx, (i % 100 == 0) ? 0.5f : 1.0f, 50.0f);
            }
            player.render(left, right, 0, block);
        }

        // Measure steady-state allocations over 200 blocks (includes looping & bus gain ramps)
        long before = bean.getCurrentThreadAllocatedBytes();
        for (int i = 0; i < 200; i++) {
            if (i == 50) {
                player.setBusGain(melodyBusIdx, 0.0f, 100.0f);
            } else if (i == 120) {
                player.setBusGain(melodyBusIdx, 1.0f, 100.0f);
            }
            player.render(left, right, 0, block);
        }
        long after = bean.getCurrentThreadAllocatedBytes();

        assertEquals(0L, after - before,
                "Audio render loop must allocate 0 bytes in steady state, allocated: " + (after - before));
    }

    @Test
    void steadyStateSixOpFmPolyphonicRenderAllocatesZeroBytes() {
        ThreadMXBean bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        var pipes = VeridisQuoPresets.fmPipes();
        var flute = VeridisQuoPresets.fmFlute();

        Pattern chordPat = Pattern.builder("ch", 3840)
                .addNote(0, 3600, 55, 0.8f)
                .addNote(0, 3600, 62, 0.75f)
                .addNote(0, 3600, 65, 0.75f)
                .addNote(0, 3600, 69, 0.7f)
                .addNote(0, 3600, 70, 0.7f)
                .addNote(0, 3600, 74, 0.68f)
                .build();
        Pattern leadPat = Pattern.builder("ld", 3840)
                .addNote(0, 1800, 74, 0.85f)
                .addNote(1920, 1800, 77, 0.85f)
                .build();

        ModuleData mod = ModuleData.builder("FM Zero Alloc")
                .ppq(960)
                .bpm(107.0)
                .addBus(BusDef.of(0, "melody"))
                .addBus(BusDef.of(1, "harmony"))
                .addInstrument(flute)
                .addInstrument(pipes)
                .addTrack(TrackDef.of(0, "flute", "melody", flute.id(), 2))
                .addTrack(TrackDef.of(1, "pipes", "harmony", pipes.id(), 6))
                .addPattern(leadPat)
                .addPattern(chordPat)
                .addArrangement(ArrangementEntry.of(0, leadPat.id(), 0))
                .addArrangement(ArrangementEntry.of(1, chordPat.id(), 0))
                .loop(0, 3840)
                .build();

        EngineConfig cfg = EngineConfig.defaults();
        WillowTrackerPlayer player = new WillowTrackerPlayer(mod, cfg);
        int block = cfg.internalBlockSize();
        float[] left = new float[block];
        float[] right = new float[block];

        for (int i = 0; i < 400; i++) {
            player.render(left, right, 0, block);
        }

        long before = bean.getCurrentThreadAllocatedBytes();
        for (int i = 0; i < 200; i++) {
            player.render(left, right, 0, block);
        }
        long after = bean.getCurrentThreadAllocatedBytes();

        assertEquals(0L, after - before,
                "6-OP FM polyphonic render allocated bytes in steady state: " + (after - before));
    }
}
