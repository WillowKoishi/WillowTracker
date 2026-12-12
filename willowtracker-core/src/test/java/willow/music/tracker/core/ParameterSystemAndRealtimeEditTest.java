package willow.music.tracker.core;

import com.sun.management.ThreadMXBean;
import org.junit.jupiter.api.Test;
import willow.music.tracker.api.CompiledModule;
import willow.music.tracker.api.RuntimeConfig;
import willow.music.tracker.api.TrackerCompiler;
import willow.music.tracker.api.TrackerEngine;
import willow.music.tracker.api.TrackerPlayer;
import willow.music.tracker.core.automation.AutomationCurve;
import willow.music.tracker.core.dsp.EffectSpec;
import willow.music.tracker.core.instrument.AdsrParams;
import willow.music.tracker.core.instrument.FilterDef;
import willow.music.tracker.core.instrument.FilterMode;
import willow.music.tracker.core.instrument.InstrumentDef;
import willow.music.tracker.core.instrument.SubtractivePatchDef;
import willow.music.tracker.core.instrument.VoiceMode;
import willow.music.tracker.core.instrument.Waveform;
import willow.music.tracker.core.mixer.CommandQueue;
import willow.music.tracker.core.sequencer.ArrangementEntry;
import willow.music.tracker.core.sequencer.BusDef;
import willow.music.tracker.core.sequencer.ModuleData;
import willow.music.tracker.core.sequencer.Pattern;
import willow.music.tracker.core.sequencer.TrackDef;
import willow.music.tracker.model.ParameterRegistry;
import willow.music.tracker.model.ParameterTarget;

import java.lang.management.ManagementFactory;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies M3 unified parameter descriptors, stable ID binding across reorders/renames,
 * invalid target rejection, and M5 zero-allocation real-time parameter updates.
 */
class ParameterSystemAndRealtimeEditTest {

    private static InstrumentDef synthVoice(String id) {
        SubtractivePatchDef patch = SubtractivePatchDef.builder()
                .osc(0, SubtractivePatchDef.OscSlot.of(Waveform.SAW, 0.7f, 0.5f, 0, 0.0f))
                .ampEnvelope(AdsrParams.of(4, 120, 0.8f, 80))
                .filter(FilterDef.of(FilterMode.LPF12, 800.0f, 1.8f))
                .build();
        return InstrumentDef.builder(id).subtractivePatch(patch).gain(0.75f).voiceMode(VoiceMode.POLY).build();
    }

    @Test
    void stableIdAutomationSurvivesTrackReorderBusRenameAndEffectReorder() {
        InstrumentDef inst = synthVoice("s1");
        Pattern pat = Pattern.builder("p", 3840).addNote(0, 3600, 57, 0.85f).build();

        AutomationCurve cutoffAuto = AutomationCurve.forTarget(
                ParameterTarget.track("trk-sweep", ParameterRegistry.TRACK_FILTER_CUTOFF))
                .log(0, 350.0f).log(3840, 3200.0f).build();
        AutomationCurve wetAuto = AutomationCurve.forTarget(
                ParameterTarget.effect("bus-fx", "fx-rev", ParameterRegistry.EFFECT_WET))
                .linear(0, 0.1f).linear(3840, 0.7f).build();

        // Original layout: trk-sweep at index 0, bus-fx named "Main Bus" with fx-rev at index 0
        ModuleData layoutA = ModuleData.builder("Layout A").ppq(960).bpm(120)
                .addBus(BusDef.withIdAndEffects("bus-fx", 0, "Main Bus", 1.0f, List.of(
                        new EffectSpec("fx-rev", EffectSpec.Kind.REVERB, 1.8, 0.3, 0.25))))
                .addBus(BusDef.withIdAndEffects("bus-other", 1, "Other", 1.0f, List.of()))
                .addInstrument(inst)
                .addTrack(TrackDef.withId("trk-sweep", 0, "Sweep", "Main Bus", "s1", 0.85f, 0.0f, 4))
                .addTrack(TrackDef.withId("trk-idle", 1, "Idle", "Other", "s1", 0.85f, 0.0f, 2))
                .addPattern(pat)
                .addArrangement(ArrangementEntry.of(0, "p", 0))
                .addAutomation(cutoffAuto)
                .addAutomation(wetAuto)
                .build();

        // Reordered & renamed layout: trk-sweep moved to index 1, bus-fx renamed to "Renamed Bus" at index 1!
        ModuleData layoutB = ModuleData.builder("Layout B").ppq(960).bpm(120)
                .addBus(BusDef.withIdAndEffects("bus-other", 0, "Other Renamed", 1.0f, List.of()))
                .addBus(BusDef.withIdAndEffects("bus-fx", 1, "Renamed Bus", 1.0f, List.of(
                        new EffectSpec("fx-rev", EffectSpec.Kind.REVERB, 1.8, 0.3, 0.25))))
                .addInstrument(inst)
                .addTrack(TrackDef.withId("trk-idle", 0, "Idle", "Other Renamed", "s1", 0.85f, 0.0f, 2))
                .addTrack(TrackDef.withId("trk-sweep", 1, "Sweep Renamed", "Renamed Bus", "s1", 0.85f, 0.0f, 4))
                .addPattern(pat)
                .addArrangement(ArrangementEntry.of(1, "p", 0))
                .addAutomation(cutoffAuto)
                .addAutomation(wetAuto)
                .build();

        RuntimeConfig cfg = RuntimeConfig.defaults();
        int frames = 24_000;
        float[] aL = new float[frames], aR = new float[frames];
        float[] bL = new float[frames], bR = new float[frames];
        TrackerEngine.create(layoutA, cfg).render(aL, aR, 0, frames);
        TrackerEngine.create(layoutB, cfg).render(bL, bR, 0, frames);

        assertArrayEquals(aL, bL, 1.0e-6f, "Stable-ID automation diverged after track reorder & bus rename (L)");
        assertArrayEquals(aR, bR, 1.0e-6f, "Stable-ID automation diverged after track reorder & bus rename (R)");
    }

    @Test
    void rejectsInvalidValuesUnknownIdsAndNonAutomatableParameters() {
        // Non-automatable master structural parameter
        assertThrows(IllegalArgumentException.class, () ->
                AutomationCurve.forTarget(ParameterTarget.master(ParameterRegistry.MASTER_HEADROOM)));
        // Unknown parameter ID
        assertThrows(IllegalArgumentException.class, () ->
                AutomationCurve.forTarget(ParameterTarget.track("t0", "nonexistent.param")));
        // Out-of-range value
        assertThrows(IllegalArgumentException.class, () ->
                AutomationCurve.forTarget(ParameterTarget.track("t0", ParameterRegistry.TRACK_GAIN))
                        .linear(0, 99.0f).build());

        // Unknown track ID in ModuleData validation
        InstrumentDef inst = synthVoice("s1");
        assertThrows(IllegalArgumentException.class, () ->
                ModuleData.builder("Bad Ref").ppq(960).bpm(120)
                        .addBus(BusDef.of(0, "main"))
                        .addInstrument(inst)
                        .addTrack(TrackDef.withId("t-real", 0, "Real", "main", "s1", 1.0f, 0.0f, 2))
                        .addPattern(Pattern.builder("p", 960).build())
                        .addArrangement(ArrangementEntry.of(0, "p", 0))
                        .addAutomation(AutomationCurve.forTarget(ParameterTarget.track("t-missing", ParameterRegistry.TRACK_GAIN))
                                .linear(0, 0.5f).build())
                        .build());
    }

    @Test
    void realtimeSlotParameterUpdatesAllocateZeroBytesAndProtectCriticalCommands() {
        ModuleData module = OriginalPcmBaselineTest.fixtureFmAndFiveBusDsp();
        RuntimeConfig cfg = RuntimeConfig.defaults();
        CompiledModule compiled = TrackerCompiler.compile(module, cfg);
        TrackerPlayer player = TrackerEngine.create(compiled, cfg);

        int gainSlot = player.resolveParameterSlot(ParameterTarget.track("track_0", ParameterRegistry.TRACK_GAIN));
        int panSlot = player.resolveParameterSlot(ParameterTarget.track("track_0", ParameterRegistry.TRACK_PAN));
        int cutSlot = player.resolveParameterSlot(ParameterTarget.track("track_2", ParameterRegistry.TRACK_FILTER_CUTOFF));
        int widthSlot = player.resolveParameterSlot(ParameterTarget.bus("melody", ParameterRegistry.BUS_WIDTH));
        int wetSlot = player.resolveParameterSlot(ParameterTarget.effect("harmony", "fx_1", ParameterRegistry.EFFECT_WET));
        assertTrue(gainSlot >= 0 && panSlot >= 0 && cutSlot >= 0 && widthSlot >= 0 && wetSlot >= 0);

        float[] l = new float[256];
        float[] r = new float[256];
        // Warm up JIT
        for (int i = 0; i < 60; i++) {
            player.setParameter(gainSlot, 0.7f + (i % 5) * 0.05f, 0.0f);
            player.setParameter(panSlot, -0.3f + (i % 5) * 0.15f, 0.0f);
            player.setParameter(cutSlot, 600.0f + i * 20.0f, 0.0f);
            player.setParameter(widthSlot, 0.8f + (i % 4) * 0.2f, 0.0f);
            player.setParameter(wetSlot, 0.1f + (i % 5) * 0.1f, 0.0f);
            player.render(l, r, 0, 256);
        }

        ThreadMXBean bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        long allocBefore = bean.getCurrentThreadAllocatedBytes();
        for (int i = 0; i < 40; i++) {
            player.setParameter(gainSlot, 0.6f + (i % 4) * 0.1f, 0.0f);
            player.setParameter(wetSlot, 0.2f + (i % 3) * 0.1f, 0.0f);
            player.render(l, r, 0, 256);
        }
        long allocAfter = bean.getCurrentThreadAllocatedBytes();
        assertEquals(0L, allocAfter - allocBefore, "Real-time slot parameter updates + render must allocate 0 bytes");

        // Verify CommandQueue coalesces high-frequency parameter floods while preserving critical STOP/SEEK headroom
        CommandQueue q = new CommandQueue(16);
        int accepted = 0;
        for (int i = 0; i < 20; i++) {
            if (q.offerParameter(CommandQueue.CMD_SET_TRACK_GAIN, 0, 0L, 0.5f, 0.0f)) accepted++;
        }
        assertTrue(accepted < 16 && q.coalescedCount() > 0, "Excess param floods should coalesce before hitting full capacity");
        assertTrue(q.offer(CommandQueue.CMD_STOP, 0, 0L, 0.0f, 0.0f),
                "Critical STOP command must still succeed in reserved transport headroom");
        assertFalse(q.isEmpty());
    }
}
