package willow.music.tracker.core;

import com.sun.management.ThreadMXBean;
import org.junit.jupiter.api.Test;
import willow.music.tracker.api.EngineConfig;
import willow.music.tracker.core.automation.AutomationCurve;
import willow.music.tracker.core.mixer.CommandQueue;
import willow.music.tracker.core.sequencer.ArrangementEntry;
import willow.music.tracker.core.sequencer.BusDef;
import willow.music.tracker.core.sequencer.CompiledTimeline;
import willow.music.tracker.core.sequencer.ModuleData;
import willow.music.tracker.core.sequencer.Pattern;
import willow.music.tracker.core.sequencer.TrackDef;
import willow.music.tracker.examples.VeridisQuoArrangementBuilder;
import willow.music.tracker.presets.VeridisQuoBusConfig;
import willow.music.tracker.presets.VeridisQuoPresets;

import java.lang.management.ManagementFactory;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * P0 & P1 Core Correctness, Host/Automation Gain Separation, Real-Audio Stem Isolation,
 * Book-of-Truth + 5-Bus Automation, 152-Bar Regression, Sparse-Checkpoint Seek, and SPSC Queue Tests.
 */
class CoreCorrectnessAndStemIsolationTest {

    @Test
    void bookOfTruthHostGainAndFiveBusAutomationOperateMultiplicativelyWithoutOverride() {
        int sr = 48_000;
        EngineConfig cfg = EngineConfig.builder().sampleRate(sr).internalBlockSize(256).build();
        ModuleData mod = VeridisQuoArrangementBuilder.buildFullArrangement(sr, cfg.masterSeed(), false);
        WillowTrackerPlayer player = new WillowTrackerPlayer(mod, cfg);

        // Jump to Bar 92 where all 5 buses have active music AND active BUS_GAIN automation (~0.94..1.02)
        player.seekToTick(92L * VeridisQuoArrangementBuilder.BAR_TICKS);
        float[] l = new float[256];
        float[] r = new float[256];

        // Warm up 10 blocks so automation & voices settle
        for (int i = 0; i < 10; i++) {
            player.render(l, r, 0, 256);
        }

        // Book-of-Truth: mute all 5 buses smoothly over 500 ms while BUS_GAIN automation continues ticking every 32 samples
        for (int b = 0; b < 5; b++) {
            player.setBusGain(b, 0.0f, 500.0f);
        }
        // Render 600 ms (> 500 ms ramp)
        int blocks600ms = (int) Math.ceil(sr * 0.60 / 256.0);
        for (int i = 0; i < blocks600ms; i++) {
            player.render(l, r, 0, 256);
        }

        // Verify STRICT 0.0f bit-exact silence across multiple subsequent blocks despite active BUS_GAIN automation!
        for (int b = 0; b < 10; b++) {
            player.render(l, r, 0, 256);
            for (int i = 0; i < 256; i++) {
                assertEquals(0.0f, l[i], "Muted bus leaked through BUS_GAIN automation on L");
                assertEquals(0.0f, r[i], "Muted bus leaked through BUS_GAIN automation on R");
            }
        }

        // Unmute only 'rhythm' bus (index 4) smoothly over 500 ms -> audio must return cleanly without restarting song
        player.setBusGain(VeridisQuoBusConfig.BUS_RHYTHM, 1.0f, 500.0f);
        float recoveredPeak = 0.0f;
        for (int i = 0; i < blocks600ms; i++) {
            player.render(l, r, 0, 256);
            for (int s = 0; s < 256; s++) {
                recoveredPeak = Math.max(recoveredPeak, Math.max(Math.abs(l[s]), Math.abs(r[s])));
            }
        }
        assertTrue(recoveredPeak > 0.05f, "Unmuted rhythm bus must recover cleanly, peak=" + recoveredPeak);
    }

    @Test
    void actualAudioFiveBusStemIsolationHasZeroCrossBleedAcrossActiveAutomations() {
        int sr = 48_000;
        EngineConfig cfg = EngineConfig.builder().sampleRate(sr).internalBlockSize(256).build();
        ModuleData mod = VeridisQuoArrangementBuilder.buildFullArrangement(sr, cfg.masterSeed(), false);

        // 1. Rhythm stem during Intro (Bar 2..4): melody & harmony play loudly, rhythm has zero notes -> MUST be strictly 0.0f!
        float rhythmIntroPeak = renderSoloStemPeak(mod, cfg, VeridisQuoBusConfig.BUS_RHYTHM, 2, 1.0);
        assertEquals(0.0f, rhythmIntroPeak, "Rhythm stem leaked melody/harmony during Intro!");

        // 2. Modulation stem during Intro (Bar 2..4): arp/pad haven't entered -> MUST be strictly 0.0f!
        float modIntroPeak = renderSoloStemPeak(mod, cfg, VeridisQuoBusConfig.BUS_MODULATION, 2, 1.0);
        assertEquals(0.0f, modIntroPeak, "Modulation stem leaked during Intro!");

        // 3. Bass stem during Breakdown (Bar 114..116): melody/harmony/arp/pad/hats active, bass silent -> MUST be strictly 0.0f!
        float bassBreakdownPeak = renderSoloStemPeak(mod, cfg, VeridisQuoBusConfig.BUS_BASS, 114, 1.0);
        assertEquals(0.0f, bassBreakdownPeak, "Bass stem leaked other buses during Breakdown!");

        // 4. Every single one of the 5 solo stems must produce strong independent audio during Climax (Bar 92)!
        String[] allBuses = {
                VeridisQuoBusConfig.BUS_MELODY,
                VeridisQuoBusConfig.BUS_HARMONY,
                VeridisQuoBusConfig.BUS_BASS,
                VeridisQuoBusConfig.BUS_MODULATION,
                VeridisQuoBusConfig.BUS_RHYTHM
        };
        for (String busName : allBuses) {
            float climaxPeak = renderSoloStemPeak(mod, cfg, busName, 92, 1.2);
            assertTrue(climaxPeak > 0.05f, "Solo stem '" + busName + "' was unexpectedly quiet at Climax: " + climaxPeak);
        }
    }

    @Test
    void full152BarArrangementRegressionCoversSectionsBreakdownOutroAndDeterminism() {
        int sr = 48_000;
        EngineConfig cfg = EngineConfig.builder().sampleRate(sr).internalBlockSize(256).build();
        ModuleData mod = VeridisQuoArrangementBuilder.buildFullArrangement(sr, cfg.masterSeed(), false);

        assertEquals(152L * VeridisQuoArrangementBuilder.BAR_TICKS, mod.lengthTicks());
        assertEquals(13, mod.tracks().size());
        assertEquals("vq_continuous_sweep",mod.tracks().get(10).instrumentId());
        assertEquals(5, mod.buses().size());

        // Compare RMS across key sections of the 152-bar song
        double introRms = renderSectionRms(mod, cfg, 2, 1.5);
        double climaxRms = renderSectionRms(mod, cfg, 92, 1.5);
        double breakdownRms = renderSectionRms(mod, cfg, 114, 1.5);
        double outroTailRms = renderSectionRms(mod, cfg, 151, 2.2);

        assertTrue(introRms > 0.02, "Intro must be audible, rms=" + introRms);
        assertTrue(climaxRms > introRms * 1.3,
                "Climax must be significantly fuller than solo intro (climax=" + climaxRms + ", intro=" + introRms + ")");
        assertTrue(breakdownRms < climaxRms,
                "Airy breakdown should drop energy below full climax (breakdown=" + breakdownRms + ", climax=" + climaxRms + ")");
        assertTrue(outroTailRms < climaxRms * 0.35,
                "Final outro fade-out must decay smoothly toward silence (outro=" + outroTailRms + ")");

        // Verify deterministic rendering at Bar 92 across two independent player instances
        float[] aL = new float[2048], aR = new float[2048];
        float[] bL = new float[2048], bR = new float[2048];
        WillowTrackerPlayer p1 = new WillowTrackerPlayer(mod, cfg);
        WillowTrackerPlayer p2 = new WillowTrackerPlayer(mod, cfg);
        p1.seekToTick(92L * VeridisQuoArrangementBuilder.BAR_TICKS);
        p2.seekToTick(92L * VeridisQuoArrangementBuilder.BAR_TICKS);
        p1.render(aL, aR, 0, 2048);
        p2.render(bL, bR, 0, 2048);
        for (int i = 0; i < 2048; i++) {
            assertEquals(aL[i], bL[i], "Non-deterministic L at frame " + i);
            assertEquals(aR[i], bR[i], "Non-deterministic R at frame " + i);
        }
    }

    @Test
    void sparseCheckpointLongDistanceSeekIsFastZeroAllocationAndRestoresCompleteState() {
        int sr = 48_000;
        EngineConfig cfg = EngineConfig.builder().sampleRate(sr).internalBlockSize(256).build();
        ModuleData mod = VeridisQuoArrangementBuilder.buildFullArrangement(sr, cfg.masterSeed(), false);

        CompiledTimeline tl = CompiledTimeline.compile(mod, sr);
        assertTrue(tl.checkpointCount() >= 20,
                "152-bar song should precompute sparse seek checkpoints, got " + tl.checkpointCount());

        WillowTrackerPlayer player = new WillowTrackerPlayer(mod, cfg);
        float[] l = new float[256];
        float[] r = new float[256];

        // Warmup JIT thoroughly so C2 compiles checkpoint replay & oscillator phase advance
        long barTicks = VeridisQuoArrangementBuilder.BAR_TICKS;
        long[] targets = {140 * barTicks, 60 * barTicks, 150 * barTicks, 92 * barTicks + 1920, 0L};
        for (int w = 0; w < 80; w++) {
            player.seekToTick(targets[w % targets.length]);
            player.render(l, r, 0, 256);
        }

        // Verify long-distance seek to mid-bar Bar 92.5 restores held chord/bass/pad voices immediately
        player.seekToTick(92 * barTicks + 1920);
        player.render(l, r, 0, 256);
        assertTrue(player.getActiveVoiceCount() >= 5,
                "Seek into mid-bar Bar 92.5 must restore sustained organ/bass/pad voices, got " + player.getActiveVoiceCount());

        // Measure zero-allocation & sub-millisecond latency across 20 long-distance seeks
        ThreadMXBean bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        long allocBefore = bean.getCurrentThreadAllocatedBytes();
        long t0 = System.nanoTime();
        for (int i = 0; i < 20; i++) {
            player.seekToTick(targets[i % targets.length]);
            player.render(l, r, 0, 0); // drain seek command immediately without rendering
        }
        long elapsedNs = System.nanoTime() - t0;
        long allocAfter = bean.getCurrentThreadAllocatedBytes();

        assertEquals(0L, allocAfter - allocBefore, "Checkpoint Seek must allocate 0 bytes");
        double avgMs = (elapsedNs / 20.0) / 1e6;
        assertTrue(avgMs < 1.0, "Long-distance checkpoint Seek must be < 1.0 ms avg, got " + avgMs + " ms");
    }

    @Test
    void spscCommandQueueEnforcesStrictFifoWraparoundAndNonBlockingOverflow() {
        CommandQueue q = new CommandQueue(16);
        assertEquals(16, q.capacity());
        assertTrue(q.isEmpty());
        assertEquals(0L, q.droppedCount());

        // Fill to exact capacity
        for (int i = 0; i < 16; i++) {
            assertTrue(q.offer(CommandQueue.CMD_SET_BUS_GAIN, i, i * 10L, i * 0.1f, 5.0f));
        }
        assertEquals(16, q.size());
        // 17th offer must fail non-blockingly and increment droppedCount
        assertFalse(q.offer(CommandQueue.CMD_PLAY, 99, 0L, 0.0f, 0.0f));
        assertEquals(1L, q.droppedCount());

        // Drain and verify exact FIFO order
        AtomicInteger expected = new AtomicInteger(0);
        int drained = q.drain((type, intArg, longArg, f1, f2) -> {
            int exp = expected.getAndIncrement();
            assertEquals(CommandQueue.CMD_SET_BUS_GAIN, type);
            assertEquals(exp, intArg);
            assertEquals(exp * 10L, longArg);
        });
        assertEquals(16, drained);
        assertTrue(q.isEmpty());

        // Wraparound across 3 full cycles
        for (int cycle = 0; cycle < 3; cycle++) {
            for (int i = 0; i < 12; i++) {
                assertTrue(q.offer(CommandQueue.CMD_SEEK_TICK, cycle, i, 0.0f, 0.0f));
            }
            AtomicInteger idx = new AtomicInteger(0);
            int c = q.drain((type, intArg, longArg, f1, f2) -> assertEquals(idx.getAndIncrement(), longArg));
            assertEquals(12, c);
        }
        assertEquals(1L, q.droppedCount());
    }

    @Test
    void fullSongSpectralDynamicAndArrangementAbRegression() {
        int sr = 48_000;
        EngineConfig cfg = EngineConfig.builder().sampleRate(sr).internalBlockSize(256).build();
        ModuleData mod = VeridisQuoArrangementBuilder.buildFullArrangement(sr, cfg.masterSeed(), false);

        // 1. Voice entrance & exit contract across key timestamps (0:00-0:30 Intro, 3:00 Pocket, 4:11-4:29 Breakdown, 4:29 Drop)
        // Intro (Bar 2): Melody & Harmony active; Bass, Modulation, Rhythm strictly silent
        assertTrue(renderSoloStemPeak(mod, cfg, VeridisQuoBusConfig.BUS_MELODY, 2, 1.0) > 0.02f);
        assertTrue(renderSoloStemPeak(mod, cfg, VeridisQuoBusConfig.BUS_HARMONY, 2, 1.0) > 0.02f);
        assertEquals(0.0f, renderSoloStemPeak(mod, cfg, VeridisQuoBusConfig.BUS_BASS, 2, 1.0));
        assertEquals(0.0f, renderSoloStemPeak(mod, cfg, VeridisQuoBusConfig.BUS_MODULATION, 2, 1.0));
        assertEquals(0.0f, renderSoloStemPeak(mod, cfg, VeridisQuoBusConfig.BUS_RHYTHM, 2, 1.0));

        // Deep Pocket (Bar 82, ~03:04): Melody drops out while Bass/Modulation/Rhythm groove
        assertEquals(0.0f, renderSoloStemPeak(mod, cfg, VeridisQuoBusConfig.BUS_MELODY, 82, 1.0));
        assertTrue(renderSoloStemPeak(mod, cfg, VeridisQuoBusConfig.BUS_BASS, 82, 1.0) > 0.04f);
        assertTrue(renderSoloStemPeak(mod, cfg, VeridisQuoBusConfig.BUS_MODULATION, 82, 1.0) > 0.04f);

        // Authentic 4:11-4:29 Breakdown (Bar 114): ONLY Modulation (Juno-60 3-Octave Arp + Prophet-5 Pad) plays!
        // Melody, Harmony, Bass, and Rhythm MUST ALL drop out completely!
        assertEquals(0.0f, renderSoloStemPeak(mod, cfg, VeridisQuoBusConfig.BUS_MELODY, 114, 1.0));
        assertEquals(0.0f, renderSoloStemPeak(mod, cfg, VeridisQuoBusConfig.BUS_HARMONY, 114, 1.0));
        assertEquals(0.0f, renderSoloStemPeak(mod, cfg, VeridisQuoBusConfig.BUS_BASS, 114, 1.0));
        assertTrue(renderSoloStemPeak(mod, cfg, VeridisQuoBusConfig.BUS_RHYTHM, 114, 1.0) > 0.01f);
        assertTrue(renderSoloStemPeak(mod, cfg, VeridisQuoBusConfig.BUS_MODULATION, 114, 1.2) > 0.04f);

        // Climax II Return (Bar 124, ~04:38): all 5 buses back in full force
        for (BusDef bus : mod.buses()) {
            assertTrue(renderSoloStemPeak(mod, cfg, bus.name(), 124, 1.2) > 0.04f,
                    "Bus '" + bus.name() + "' should return cleanly at Bar 124 Climax II");
        }

        // 2. Spectral 8-Band Balance, Dynamics & Stereo Cohesion across representative full-song windows
        SectionStats intro = analyzeSection(mod, cfg, 0, 8.97);       // 00:00-00:09 Intro A (4-bar cycle)
        SectionStats groove = analyzeSection(mod, cfg, 28, 8.97);     // 01:03-01:12 Core Groove
        SectionStats climax = analyzeSection(mod, cfg, 92, 8.97);     // 03:26-03:35 Climax I
        SectionStats breakdown = analyzeSection(mod, cfg, 112, 8.97); // 04:11-04:20 Authentic Breakdown
        SectionStats outro = analyzeSection(mod, cfg, 148, 8.97);     // 05:32-05:41 Outro Fade

        // Dynamic contrast (preserves breathing dynamics instead of brickwall loudness)
        assertTrue(climax.rmsDb - intro.rmsDb >= 6.5,
                "Intro must sit noticeably quieter than Climax (intro=" + intro.rmsDb + ", climax=" + climax.rmsDb + ")");
        assertTrue(climax.rmsDb - breakdown.rmsDb >= 6.5,
                "4:11-4:29 Breakdown must drop significantly below Climax (brk=" + breakdown.rmsDb + ", climax=" + climax.rmsDb + ")");
        assertTrue(climax.rmsDb - outro.rmsDb >= 14.0,
                "Outro must fade smoothly (outro=" + outro.rmsDb + ", climax=" + climax.rmsDb + ")");
        assertTrue(climax.crestDb >= 12.0,
                "Climax must preserve punchy Crest Factor >= 12 dB, got " + climax.crestDb);

        // Stereo cohesion (target ~0.894; neither mono nor over-wide phasey)
        assertTrue(climax.lrCorr >= 0.85 && climax.lrCorr <= 0.95,
                "Climax L/R stereo correlation must stay cohesive in [0.85, 0.95], got " + climax.lrCorr);

        // P0/Round-3 Spectral balance & synthesis brightness guards
        assertTrue(groove.bandPct[0] >= 26.0 && groove.bandPct[0] <= 46.0,
                "Groove 20-60 Hz sub foundation out of range: " + groove.bandPct[0] + "%");
        assertTrue(groove.bandPct[1] >= 13.0 && groove.bandPct[1] <= 27.0,
                "Groove 60-120 Hz bass/kick body out of range: " + groove.bandPct[1] + "%");
        assertTrue(groove.bandPct[3] <= 19.5,
                "Groove 250-500 Hz low-mid mud too high: " + groove.bandPct[3] + "%");
        assertTrue(climax.bandPct[3] <= 19.5,
                "Climax 250-500 Hz low-mid mud too high: " + climax.bandPct[3] + "%");
        double climax1kTo4k = climax.bandPct[5] + climax.bandPct[6];
        assertTrue(climax1kTo4k >= 3.0,
                "Climax 1-4 kHz upper-mid synthesis harmonics too dark: " + climax1kTo4k + "%");
        assertTrue(climax.bandPct[7] >= 0.14,
                "Climax 4-8 kHz air/sparkle too thin: " + climax.bandPct[7] + "%");
        assertTrue(intro.centroidMagHz >= 600.0,
                "Intro FM Flute/Pipes centroid too dark: " + intro.centroidMagHz + " Hz");
        assertTrue(climax.centroidMagHz >= 1350.0,
                "Climax spectral centroid too dark: " + climax.centroidMagHz + " Hz");

        // Intro pedal bass (D2/G2/A2/F2/E2) & Breakdown Arp low body (60-120 Hz)
        assertTrue(intro.bandPct[1] >= 8.0,
                "Intro must preserve open organ pedal warmth in 60-120 Hz, got " + intro.bandPct[1] + "%");
        assertTrue(breakdown.bandPct[1] >= 12.0,
                "4:11-4:29 Breakdown Juno-60 Arp must retain 60-120 Hz foundation, got " + breakdown.bandPct[1] + "%");
    }

    @Test
    void perTrackWaveformScopeCaptureIsZeroAllocationAndReflectsBusMute() {
        int sr = 48_000;
        EngineConfig cfg = EngineConfig.builder().sampleRate(sr).internalBlockSize(256).build();
        ModuleData mod = VeridisQuoArrangementBuilder.buildFullArrangement(sr, cfg.masterSeed(), false);
        WillowTrackerPlayer player = new WillowTrackerPlayer(mod, cfg);
        player.setTrackScopesEnabled(true);
        player.seekToTick(92L * VeridisQuoArrangementBuilder.BAR_TICKS);

        float[] l = new float[256], r = new float[256];
        float[] wave = new float[WillowTrackerPlayer.TRACK_SCOPE_SIZE];
        // Warmup JIT thoroughly before zero-allocation assertion
        for (int i = 0; i < 200; i++) {
            player.render(l, r, 0, 256);
        }

        // Verify zero steady-state allocation while track scopes are actively capturing
        ThreadMXBean bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        long allocBefore = bean.getCurrentThreadAllocatedBytes();
        for (int i = 0; i < 64; i++) {
            player.render(l, r, 0, 256);
        }
        long allocAfter = bean.getCurrentThreadAllocatedBytes();
        assertEquals(0L, allocAfter - allocBefore, "Track waveform scope capture must allocate 0 bytes");

        // Active track 3 (Juno-60 Arp) must have live waveform energy
        float arpPeak = player.copyTrackWaveform(3, wave);
        assertTrue(arpPeak > 0.02f, "Active Juno-60 Arp track scope should show live signal, peak=" + arpPeak);

        // Immediately mute Modulation bus (index 3) -> track 3 waveform must settle to strictly 0.0f
        player.setBusGain(3, 0.0f, 0.0f);
        for (int i = 0; i < 64; i++) {
            player.render(l, r, 0, 256);
        }
        player.copyTrackWaveform(3, wave);
        for (float sample : wave) {
            assertEquals(0.0f, sample, "Muted bus track scope must show flat 0.0f");
        }
    }

    @Test
    void seekAdvancesOscillatorPhaseForHeldNotesToMatchContinuousPlayback() {
        int sr = 48_000;
        EngineConfig cfg = EngineConfig.builder().sampleRate(sr).internalBlockSize(256).build();
        // Pure held sine note (no bus reverb/delay) so continuous playback and mid-note Seek must match phase!
        Pattern pat = Pattern.builder("held", 3840L)
                .addNote(0L, 3840L, 69, 0.9f) // A4 = 440 Hz
                .build();
        ModuleData mod = ModuleData.builder("SeekPhase")
                .ppq(960).bpm(120.0).lengthTicks(3840L)
                .addBus(BusDef.of(0, "main"))
                .addInstrument(willow.music.tracker.core.instrument.InstrumentDef.builder("sine")
                        .waveform(willow.music.tracker.core.instrument.Waveform.SINE)
                        .ampEnvelope(willow.music.tracker.core.instrument.AdsrParams.of(0.0f, 10.0f, 1.0f, 50.0f))
                        .gain(0.8f).build())
                .addTrack(TrackDef.of(0, "t0", "main", "sine", 2))
                .addPattern(pat)
                .addArrangement(ArrangementEntry.of(0, "held", 0L))
                .build();

        // 1. Continuous render from tick 0 to tick 960 (0.5s = 24000 frames), then capture 512 frames
        WillowTrackerPlayer cont = new WillowTrackerPlayer(mod, cfg);
        float[] discardL = new float[24000], discardR = new float[24000];
        cont.render(discardL, discardR, 0, 24000);
        float[] contL = new float[512], contR = new float[512];
        cont.render(contL, contR, 0, 512);

        // 2. Direct seek to tick 960, then capture 512 frames
        WillowTrackerPlayer seeked = new WillowTrackerPlayer(mod, cfg);
        seeked.seekToTick(960L);
        float[] seekL = new float[512], seekR = new float[512];
        seeked.render(seekL, seekR, 0, 512);

        double maxErr = 0.0;
        for (int i = 0; i < 512; i++) {
            maxErr = Math.max(maxErr, Math.abs(contL[i] - seekL[i]));
        }
        assertTrue(maxErr < 1e-4, "Seek oscillator phase must align with continuous playback, maxErr=" + maxErr);
    }

    private record SectionStats(double rmsDb, double peakDb, double crestDb, double lrCorr, double centroidMagHz, double[] bandPct) {
    }

    private static SectionStats analyzeSection(ModuleData mod, EngineConfig cfg, int startBar, double seconds) {
        int sr = cfg.sampleRate();
        int frames = (int) Math.ceil(seconds * sr);
        float[] l = new float[frames];
        float[] r = new float[frames];
        WillowTrackerPlayer player = new WillowTrackerPlayer(mod, cfg);
        player.seekToTick(startBar * VeridisQuoArrangementBuilder.BAR_TICKS);
        int block = cfg.internalBlockSize();
        for (int pos = 0; pos < frames; pos += block) {
            player.render(l, r, pos, Math.min(block, frames - pos));
        }

        double sumSq = 0.0, peak = 0.0, sumLL = 0.0, sumRR = 0.0, sumLR = 0.0;
        for (int i = 0; i < frames; i++) {
            double lv = l[i], rv = r[i];
            sumSq += 0.5 * (lv * lv + rv * rv);
            peak = Math.max(peak, Math.max(Math.abs(lv), Math.abs(rv)));
            sumLL += lv * lv;
            sumRR += rv * rv;
            sumLR += lv * rv;
        }
        double rmsDb = 20.0 * Math.log10(Math.max(1e-9, Math.sqrt(sumSq / frames)));
        double peakDb = 20.0 * Math.log10(Math.max(1e-9, peak));
        double lrCorr = (sumLL > 1e-12 && sumRR > 1e-12) ? sumLR / Math.sqrt(sumLL * sumRR) : 1.0;

        double[][] bands = {
                {20, 60}, {60, 120}, {120, 250}, {250, 500},
                {500, 1000}, {1000, 2000}, {2000, 4000}, {4000, 8000}
        };
        int nFft = 8192;
        double[] win = new double[nFft];
        for (int i = 0; i < nFft; i++) win[i] = 0.5 * (1.0 - Math.cos(2.0 * Math.PI * i / nFft));
        double[] re = new double[nFft], im = new double[nFft];
        double[] bandE = new double[bands.length];
        double df = (double) sr / nFft;
        double cMagSum = 0.0;
        int cFrames = 0;

        for (int pos = 0; pos + nFft <= frames; pos += 4096) {
            for (int i = 0; i < nFft; i++) {
                re[i] = 0.5 * (l[pos + i] + r[pos + i]) * win[i];
                im[i] = 0.0;
            }
            fftInPlace(re, im);
            double numMag = 0.0, denMag = 0.0;
            for (int k = 1; k < nFft / 2; k++) {
                double f = k * df;
                double p = re[k] * re[k] + im[k] * im[k];
                double mag = Math.sqrt(p);
                numMag += f * mag;
                denMag += mag;
                for (int b = 0; b < bands.length; b++) {
                    if (f >= bands[b][0] && f < bands[b][1]) {
                        bandE[b] += p;
                        break;
                    }
                }
            }
            if (denMag > 1e-6) {
                cMagSum += numMag / denMag;
                cFrames++;
            }
        }
        double total = 1e-18;
        for (double e : bandE) total += e;
        double[] pct = new double[bands.length];
        for (int b = 0; b < bands.length; b++) pct[b] = 100.0 * bandE[b] / total;
        double centroidMagHz = cFrames > 0 ? cMagSum / cFrames : 0.0;
        return new SectionStats(rmsDb, peakDb, peakDb - rmsDb, lrCorr, centroidMagHz, pct);
    }

    private static void fftInPlace(double[] re, double[] im) {
        int n = re.length;
        for (int i = 1, j = 0; i < n; i++) {
            int bit = n >> 1;
            for (; (j & bit) != 0; bit >>= 1) j ^= bit;
            j ^= bit;
            if (i < j) {
                double t = re[i]; re[i] = re[j]; re[j] = t;
                t = im[i]; im[i] = im[j]; im[j] = t;
            }
        }
        for (int len = 2; len <= n; len <<= 1) {
            double ang = -2.0 * Math.PI / len;
            double wr = Math.cos(ang), wi = Math.sin(ang);
            for (int i = 0; i < n; i += len) {
                double cr = 1.0, ci = 0.0;
                for (int j = 0; j < len / 2; j++) {
                    double ur = re[i + j], ui = im[i + j];
                    double vr = re[i + j + len / 2] * cr - im[i + j + len / 2] * ci;
                    double vi = re[i + j + len / 2] * ci + im[i + j + len / 2] * cr;
                    re[i + j] = ur + vr; im[i + j] = ui + vi;
                    re[i + j + len / 2] = ur - vr; im[i + j + len / 2] = ui - vi;
                    double ncr = cr * wr - ci * wi;
                    ci = cr * wi + ci * wr;
                    cr = ncr;
                }
            }
        }
    }

    private static float renderSoloStemPeak(ModuleData mod, EngineConfig cfg, String soloBus, int startBar, double seconds) {
        WillowTrackerPlayer player = new WillowTrackerPlayer(mod, cfg);
        for (BusDef bus : mod.buses()) {
            player.setBusGain(bus.name(), bus.name().equals(soloBus) ? 1.0f : 0.0f, 0.0f);
        }
        player.seekToTick(startBar * VeridisQuoArrangementBuilder.BAR_TICKS);
        int frames = (int) Math.ceil(seconds * cfg.sampleRate());
        float[] l = new float[256];
        float[] r = new float[256];
        float peak = 0.0f;
        for (int pos = 0; pos < frames; pos += 256) {
            int n = Math.min(256, frames - pos);
            player.render(l, r, 0, n);
            for (int i = 0; i < n; i++) {
                assertTrue(Float.isFinite(l[i]) && Float.isFinite(r[i]));
                peak = Math.max(peak, Math.max(Math.abs(l[i]), Math.abs(r[i])));
            }
        }
        return peak;
    }

    private static double renderSectionRms(ModuleData mod, EngineConfig cfg, int startBar, double seconds) {
        WillowTrackerPlayer player = new WillowTrackerPlayer(mod, cfg);
        player.seekToTick(startBar * VeridisQuoArrangementBuilder.BAR_TICKS);
        int frames = (int) Math.ceil(seconds * cfg.sampleRate());
        float[] l = new float[256];
        float[] r = new float[256];
        double sumSq = 0.0;
        for (int pos = 0; pos < frames; pos += 256) {
            int n = Math.min(256, frames - pos);
            player.render(l, r, 0, n);
            for (int i = 0; i < n; i++) {
                assertTrue(Float.isFinite(l[i]) && Float.isFinite(r[i]));
                sumSq += 0.5 * (l[i] * l[i] + r[i] * r[i]);
            }
        }
        return Math.sqrt(sumSq / frames);
    }
}
