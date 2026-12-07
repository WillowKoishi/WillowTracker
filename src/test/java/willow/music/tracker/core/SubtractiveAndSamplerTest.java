package willow.music.tracker.core;

import com.sun.management.ThreadMXBean;
import org.junit.jupiter.api.Test;
import willow.music.tracker.api.EngineConfig;
import willow.music.tracker.core.dsp.TptSvfFilter;
import willow.music.tracker.core.instrument.AdsrParams;
import willow.music.tracker.core.instrument.InstrumentDef;
import willow.music.tracker.core.instrument.SampleData;
import willow.music.tracker.core.instrument.SamplerPatchDef;
import willow.music.tracker.core.sequencer.ArrangementEntry;
import willow.music.tracker.core.sequencer.BusDef;
import willow.music.tracker.core.sequencer.ModuleData;
import willow.music.tracker.core.sequencer.Pattern;
import willow.music.tracker.core.sequencer.TrackDef;
import willow.music.tracker.presets.VeridisQuoPresets;

import java.lang.management.ManagementFactory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SubtractiveAndSamplerTest {

    @Test
    void tptSvf24dBAttenuatesSteeperThan12dBAndRemainsStableAtHighQ() {
        int sr = 48_000;
        double cutoff = 500.0;
        double passFreq = 100.0;
        double stopFreq = 4000.0; // 3 octaves above cutoff

        double gain12Pass = measureFilterGain(TptSvfFilter.Mode.LPF12, cutoff, 0.7071, passFreq, sr);
        double gain12Stop = measureFilterGain(TptSvfFilter.Mode.LPF12, cutoff, 0.7071, stopFreq, sr);
        double gain24Pass = measureFilterGain(TptSvfFilter.Mode.LPF24, cutoff, 0.7071, passFreq, sr);
        double gain24Stop = measureFilterGain(TptSvfFilter.Mode.LPF24, cutoff, 0.7071, stopFreq, sr);

        assertTrue(gain12Pass > 0.90, "12dB LPF passband gain should be ~1.0, got " + gain12Pass);
        assertTrue(gain24Pass > 0.90, "24dB LPF passband gain should be ~1.0, got " + gain24Pass);
        assertTrue(gain12Stop < 0.05, "12dB LPF 3 octaves above cutoff should attenuate strongly, got " + gain12Stop);
        assertTrue(gain24Stop < gain12Stop * 0.15,
                "24dB LPF (" + gain24Stop + ") must attenuate far steeper than 12dB LPF (" + gain12Stop + ")");

        // High-Q stability test (Q = 8.0 under rapid cutoff sweep)
        TptSvfFilter highQ = new TptSvfFilter();
        for (int i = 0; i < 48_000; i++) {
            double fc = 200.0 + 4000.0 * (0.5 + 0.5 * Math.sin(2.0 * Math.PI * 5.0 * i / sr));
            float in = (i % 100 == 0) ? 1.0f : 0.0f;
            float out = highQ.processSample(in, TptSvfFilter.Mode.LPF12, fc, 8.0, sr);
            assertTrue(Float.isFinite(out) && Math.abs(out) < 20.0f,
                    "High-Q TPT SVF became unstable at sample " + i + ": " + out);
        }
    }

    @Test
    void analogBassResonantArpAndPhaserPadRenderCleanly() {
        InstrumentDef[] presets = {
                VeridisQuoPresets.analogBass(),
                VeridisQuoPresets.resonantArp(),
                VeridisQuoPresets.phaserPad()
        };
        EngineConfig cfg = EngineConfig.defaults();
        for (InstrumentDef inst : presets) {
            Pattern pat = Pattern.builder("p", 1920)
                    .addNote(0, 1200, 48, 0.85f)
                    .addNote(0, 1200, 55, 0.80f)
                    .build();
            ModuleData mod = ModuleData.builder("Preset " + inst.id())
                    .ppq(960).bpm(107.0)
                    .addBus(BusDef.of(0, "main"))
                    .addInstrument(inst)
                    .addTrack(TrackDef.of(0, "t0", "main", inst.id(), 4))
                    .addPattern(pat)
                    .addArrangement(ArrangementEntry.of(0, "p", 0))
                    .build();
            WillowTrackerPlayer player = new WillowTrackerPlayer(mod, cfg);
            float[] l = new float[24_000];
            float[] r = new float[24_000];
            player.render(l, r, 0, l.length);
            float peak = 0.0f;
            for (int i = 0; i < l.length; i++) {
                assertTrue(Float.isFinite(l[i]) && Float.isFinite(r[i]));
                peak = Math.max(peak, Math.abs(l[i]));
            }
            assertTrue(peak > 0.05f && peak <= cfg.masterLimiterCeiling() + 1e-6f,
                    "Unexpected peak for " + inst.id() + ": " + peak);
        }
    }

    @Test
    void samplerLoopsSeamlesslyAndTransposesPitchAccurately() {
        int sr = 48_000;
        // Generate exact 220 Hz sine wave (A3 = MIDI 57), length = 0.1s (4800 frames = exact 22 cycles)
        int len = 4800;
        float[] pcm = new float[len];
        for (int i = 0; i < len; i++) {
            pcm[i] = (float) Math.sin(2.0 * Math.PI * 220.0 * i / sr);
        }
        // Loop over exact 10 cycles [436.36..)? Use exact integer cycle count: 220 Hz @ 48000 Hz -> 11 cycles = 2400 frames!
        SampleData looped = SampleData.monoLooped("a3_loop", pcm, sr, 57, 0, 2400);
        InstrumentDef sampler = InstrumentDef.builder("samp")
                .samplerPatch(SamplerPatchDef.pitched(looped, AdsrParams.of(0.0f, 10.0f, 1.0f, 20.0f), null))
                .gain(1.0f)
                .build();

        // Trigger MIDI 69 (A4 = 1 octave above A3 -> must play at 440 Hz and sustain far past 0.1s via loop!)
        Pattern pat = Pattern.builder("p", 3840).addNote(0, 3840, 69, 1.0f).build();
        ModuleData mod = ModuleData.builder("Sampler Test")
                .ppq(960).bpm(120.0)
                .addBus(BusDef.of(0, "main"))
                .addInstrument(sampler)
                .addTrack(TrackDef.of(0, "t0", "main", "samp", 2))
                .addPattern(pat)
                .addArrangement(ArrangementEntry.of(0, "p", 0))
                .build();

        WillowTrackerPlayer player = new WillowTrackerPlayer(mod, EngineConfig.builder().sampleRate(sr).build());
        float[] l = new float[sr]; // 1.0s (10x longer than the 0.1s sample!)
        float[] r = new float[sr];
        player.render(l, r, 0, sr);

        // Measure zero-crossing pitch in second half [0.5s .. 0.9s] (purely looped region!)
        int crossings = 0;
        for (int i = sr / 2 + 1; i < (sr * 9) / 10; i++) {
            if (l[i - 1] <= 0.0f && l[i] > 0.0f) {
                crossings++;
            }
        }
        double measuredHz = crossings / 0.4;
        assertEquals(440.0, measuredHz, 2.0, "Sampler octave-up looped pitch should be ~440 Hz");
    }

    @Test
    void subtractiveAndSamplerAllocateZeroBytesInSteadyState() {
        ThreadMXBean bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        InstrumentDef bass = VeridisQuoPresets.analogBass();
        InstrumentDef arp = VeridisQuoPresets.resonantArp();

        Pattern p1 = Pattern.builder("p1", 1920).addNote(0, 1800, 38, 0.9f).build();
        Pattern p2 = Pattern.builder("p2", 1920)
                .addNote(0, 400, 62, 0.8f)
                .addNote(480, 400, 65, 0.8f)
                .addNote(960, 400, 69, 0.8f)
                .addNote(1440, 400, 72, 0.8f)
                .build();
        ModuleData mod = ModuleData.builder("Sub Zero Alloc")
                .ppq(960).bpm(107.0)
                .addBus(BusDef.of(0, "bass"))
                .addBus(BusDef.of(1, "modulation"))
                .addInstrument(bass)
                .addInstrument(arp)
                .addTrack(TrackDef.of(0, "bass", "bass", bass.id(), 1))
                .addTrack(TrackDef.of(1, "arp", "modulation", arp.id(), 2))
                .addPattern(p1)
                .addPattern(p2)
                .addArrangement(ArrangementEntry.of(0, "p1", 0))
                .addArrangement(ArrangementEntry.of(1, "p2", 0))
                .loop(0, 1920)
                .build();

        EngineConfig cfg = EngineConfig.defaults();
        WillowTrackerPlayer player = new WillowTrackerPlayer(mod, cfg);
        int block = cfg.internalBlockSize();
        float[] l = new float[block];
        float[] r = new float[block];

        for (int i = 0; i < 400; i++) {
            player.render(l, r, 0, block);
        }
        long before = bean.getCurrentThreadAllocatedBytes();
        for (int i = 0; i < 200; i++) {
            player.render(l, r, 0, block);
        }
        long after = bean.getCurrentThreadAllocatedBytes();
        assertEquals(0L, after - before, "Subtractive render allocated bytes in steady state: " + (after - before));
    }

    private static double measureFilterGain(
            TptSvfFilter.Mode mode, double cutoff, double q, double freqHz, int sr) {
        TptSvfFilter filter = new TptSvfFilter();
        int warmup = 4096;
        int measure = 4096;
        double sumSq = 0.0;
        for (int i = 0; i < warmup + measure; i++) {
            float in = (float) Math.sin(2.0 * Math.PI * freqHz * i / sr);
            float out = filter.processSample(in, mode, cutoff, q, sr);
            if (i >= warmup) {
                sumSq += out * out;
            }
        }
        // RMS of unit sine is 1/sqrt(2), so gain = rms * sqrt(2)
        return Math.sqrt(sumSq / measure) * Math.sqrt(2.0);
    }
}
