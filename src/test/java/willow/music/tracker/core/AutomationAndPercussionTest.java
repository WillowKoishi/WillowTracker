package willow.music.tracker.core;

import com.sun.management.ThreadMXBean;
import org.junit.jupiter.api.Test;
import willow.music.tracker.api.EngineConfig;
import willow.music.tracker.core.automation.AutomationCurve;
import willow.music.tracker.core.instrument.InstrumentDef;
import willow.music.tracker.core.sequencer.ArrangementEntry;
import willow.music.tracker.core.sequencer.BusDef;
import willow.music.tracker.core.sequencer.ModuleData;
import willow.music.tracker.core.sequencer.Pattern;
import willow.music.tracker.core.sequencer.TrackDef;
import willow.music.tracker.examples.M5FullMixAndStemsDemoMain;
import willow.music.tracker.presets.ProceduralPercussion;
import willow.music.tracker.presets.VeridisQuoBusConfig;
import willow.music.tracker.presets.VeridisQuoPresets;

import java.lang.management.ManagementFactory;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AutomationAndPercussionTest {

    @Test
    void automationSupportsStepLinearAndLogarithmicInterpolation() {
        AutomationCurve logCurve = AutomationCurve.trackFilterCutoff(0)
                .log(0, 400.0f)
                .log(1000, 1600.0f)
                .build();
        // Logarithmic midpoint between 400 and 1600 Hz MUST be geometric mean = 800 Hz (not 1000 Hz)
        assertEquals(800.0f, logCurve.evaluateAtTick(500), 1.0f);

        AutomationCurve linCurve = AutomationCurve.trackFilterCutoff(0)
                .linear(0, 400.0f)
                .linear(1000, 1600.0f)
                .build();
        assertEquals(1000.0f, linCurve.evaluateAtTick(500), 1.0f);

        AutomationCurve stepCurve = AutomationCurve.trackFilterCutoff(0)
                .step(0, 400.0f)
                .step(1000, 1600.0f)
                .build();
        assertEquals(400.0f, stepCurve.evaluateAtTick(999), 1e-4f);
        assertEquals(1600.0f, stepCurve.evaluateAtTick(1000), 1e-4f);
    }

    @Test
    void crossPatternLogCutoffAutomationSweepsResonantArpBlockSizeInvariantly() {
        InstrumentDef arp = VeridisQuoPresets.resonantArp();
        Pattern pat = Pattern.builder("arp_bar", 3840)
                .addNote(0, 900, 50, 0.9f)
                .addNote(960, 900, 50, 0.9f)
                .addNote(1920, 900, 50, 0.9f)
                .addNote(2880, 900, 50, 0.9f)
                .build();

        AutomationCurve sweep = AutomationCurve.trackFilterCutoff(0)
                .log(0, 250.0f)
                .log(7680, 5000.0f) // spans across 2 repeated patterns!
                .build();

        ModuleData mod = ModuleData.builder("Cross-Pattern Automation")
                .ppq(960).bpm(120.0)
                .addBus(BusDef.of(0, "modulation"))
                .addInstrument(arp)
                .addTrack(TrackDef.of(0, "arp", "modulation", arp.id(), 2))
                .addPattern(pat)
                .addArrangement(ArrangementEntry.repeat(0, "arp_bar", 0, 2))
                .addAutomation(sweep)
                .lengthTicks(7680)
                .build();

        EngineConfig cfg = EngineConfig.defaults();
        int frames = cfg.sampleRate() * 4;

        float[] l256 = new float[frames];
        float[] r256 = new float[frames];
        WillowTrackerPlayer p256 = new WillowTrackerPlayer(mod, cfg);
        for (int pos = 0; pos < frames; pos += 256) {
            p256.render(l256, r256, pos, Math.min(256, frames - pos));
        }

        float[] l113 = new float[frames];
        float[] r113 = new float[frames];
        WillowTrackerPlayer p113 = new WillowTrackerPlayer(mod, cfg);
        for (int pos = 0; pos < frames; pos += 113) {
            p113.render(l113, r113, pos, Math.min(113, frames - pos));
        }

        assertArrayEquals(l256, l113, 0.0f, "Cross-pattern automation must remain block-size invariant");
        assertArrayEquals(r256, r113, 0.0f);
    }

    @Test
    void proceduralPercussionIsDeterministicAndHatsChokeCleanly() {
        int sr = 48_000;
        long seed = 424242L;
        InstrumentDef k1 = ProceduralPercussion.kick(sr, seed);
        InstrumentDef k2 = ProceduralPercussion.kick(sr, seed);
        InstrumentDef s1 = ProceduralPercussion.snare(sr, seed);
        InstrumentDef ch = ProceduralPercussion.closedHat(sr, seed);
        InstrumentDef oh = ProceduralPercussion.openHat(sr, seed);
        InstrumentDef aux = ProceduralPercussion.auxTransition(sr, seed);

        // Kick & snare deterministic PCM check
        assertEquals(k1.samplerPatch().sample().frameCount(), k2.samplerPatch().sample().frameCount());
        for (int i = 0; i < k1.samplerPatch().sample().frameCount(); i++) {
            assertEquals(k1.samplerPatch().sample().sampleLeft(i), k2.samplerPatch().sample().sampleLeft(i));
        }
        assertEquals(ProceduralPercussion.HAT_CHOKE_GROUP, ch.chokeGroup());
        assertEquals(ProceduralPercussion.HAT_CHOKE_GROUP, oh.chokeGroup());
        assertTrue(s1.samplerPatch().sample().frameCount() > 1000);
        assertTrue(aux.samplerPatch().sample().isStereo());
    }

    @Test
    void fullFiveBusDspMixStrictSilenceAndZeroAllocation() {
        ThreadMXBean bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        EngineConfig cfg = EngineConfig.defaults();
        ModuleData song = M5FullMixAndStemsDemoMain.buildOriginalFullShowcase(cfg.sampleRate(), cfg.masterSeed(), true);
        WillowTrackerPlayer player = new WillowTrackerPlayer(song, cfg);

        int sr = cfg.sampleRate();
        int block = cfg.internalBlockSize();
        float[] l = new float[block];
        float[] r = new float[block];

        // Warmup full 10-track + 5-bus DSP (Chorus, Phaser, Delay, FDN Reverbs, Saturation, Compressor)
        float initialPeak = 0.0f;
        for (int i = 0; i < 400; i++) {
            player.render(l, r, 0, block);
            for (int k = 0; k < block; k++) {
                assertTrue(Float.isFinite(l[k]) && Float.isFinite(r[k]));
                initialPeak = Math.max(initialPeak, Math.max(Math.abs(l[k]), Math.abs(r[k])));
            }
        }
        assertTrue(initialPeak > 0.1f, "Full 5-bus mix must produce audible output");

        // Verify steady-state ZERO heap allocation on full 10-track + 5-bus DSP + automation mix!
        long before = bean.getCurrentThreadAllocatedBytes();
        for (int i = 0; i < 200; i++) {
            player.render(l, r, 0, block);
        }
        long after = bean.getCurrentThreadAllocatedBytes();
        assertEquals(0L, after - before,
                "Full 5-bus DSP + automation mix allocated bytes in steady state: " + (after - before));

        // Mute ALL 5 buses over 500 ms (Book of Truth integration test with active 1.5s FDN Reverbs!)
        String[] buses = {
                VeridisQuoBusConfig.BUS_MELODY,
                VeridisQuoBusConfig.BUS_HARMONY,
                VeridisQuoBusConfig.BUS_BASS,
                VeridisQuoBusConfig.BUS_MODULATION,
                VeridisQuoBusConfig.BUS_RHYTHM
        };
        for (String b : buses) {
            player.setBusGain(b, 0.0f, 500.0f);
        }
        // Render 550 ms so ramp completes fully
        int rampBlocks = (int) Math.ceil((sr * 0.55) / block);
        for (int i = 0; i < rampBlocks; i++) {
            player.render(l, r, 0, block);
        }

        // Now render 1.0s while all 5 buses are muted -> EVERY sample must be strictly 0.0f
        long frameBeforeSilence = player.getCurrentSampleFrame();
        int silentBlocks = (int) Math.ceil(sr / (double) block);
        for (int i = 0; i < silentBlocks; i++) {
            player.render(l, r, 0, block);
            for (int k = 0; k < block; k++) {
                assertEquals(0.0f, l[k], "Reverb/DSP tail leaked non-zero audio on left channel when all 5 buses muted");
                assertEquals(0.0f, r[k], "Reverb/DSP tail leaked non-zero audio on right channel when all 5 buses muted");
            }
        }
        assertEquals(frameBeforeSilence + (long) silentBlocks * block, player.getCurrentSampleFrame());

        // Restore all 5 buses -> audio resumes without restarting
        for (String b : buses) {
            player.setBusGain(b, 1.0f, 500.0f);
        }
        float resumedPeak = 0.0f;
        for (int i = 0; i < rampBlocks; i++) {
            player.render(l, r, 0, block);
            for (int k = 0; k < block; k++) {
                resumedPeak = Math.max(resumedPeak, Math.abs(l[k]));
            }
        }
        assertTrue(resumedPeak > 0.1f, "Resumed 5-bus mix must smoothly return to full audibility");
    }
}
