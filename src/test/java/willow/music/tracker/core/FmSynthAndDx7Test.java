package willow.music.tracker.core;

import org.junit.jupiter.api.Test;
import willow.music.tracker.api.EngineConfig;
import willow.music.tracker.codec.Dx7SysexImporter;
import willow.music.tracker.core.instrument.FmOperatorDef;
import willow.music.tracker.core.instrument.FmPatchDef;
import willow.music.tracker.core.instrument.InstrumentDef;
import willow.music.tracker.core.instrument.LfoParams;
import willow.music.tracker.core.instrument.MultiStageEnvelopeParams;
import willow.music.tracker.core.sequencer.ArrangementEntry;
import willow.music.tracker.core.sequencer.BusDef;
import willow.music.tracker.core.sequencer.ModuleData;
import willow.music.tracker.core.sequencer.Pattern;
import willow.music.tracker.core.sequencer.TrackDef;
import willow.music.tracker.core.synth.Dx7Algorithms;
import willow.music.tracker.presets.VeridisQuoPresets;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FmSynthAndDx7Test {

    @Test
    void rejectsCyclicModulationGraphAndSelfLoops() {
        FmOperatorDef op = FmOperatorDef.builder().ratio(1.0).outputLevel(0.8f).build();

        // Direct self-loop rejected
        assertThrows(IllegalArgumentException.class, () -> FmPatchDef.builder()
                .operator(0, op)
                .carrier(0, 1.0f)
                .connect(0, 0, 0.5f)
                .build());

        // 3-node cycle 0 -> 1 -> 2 -> 0 rejected
        assertThrows(IllegalArgumentException.class, () -> FmPatchDef.builder()
                .operator(0, op)
                .operator(1, op)
                .operator(2, op)
                .carrier(0, 1.0f)
                .connect(0, 1, 0.5f)
                .connect(1, 2, 0.5f)
                .connect(2, 0, 0.5f)
                .build());
    }

    @Test
    void all32Dx7AlgorithmsBuildValidDagsAndRenderCleanFiniteAudio() {
        FmOperatorDef[] ops = new FmOperatorDef[6];
        for (int i = 0; i < 6; i++) {
            ops[i] = FmOperatorDef.builder()
                    .ratio(i + 1.0)
                    .outputLevel(i == 0 ? 0.9f : 0.45f)
                    .adsr(5.0f, 120.0f, 0.6f, 100.0f)
                    .build();
        }

        EngineConfig cfg = EngineConfig.defaults();
        float[] l = new float[2048];
        float[] r = new float[2048];

        for (int alg = 1; alg <= 32; alg++) {
            FmPatchDef patch = Dx7Algorithms.buildPatch(alg, ops, 0.6f, LfoParams.OFF);
            InstrumentDef inst = InstrumentDef.builder("dx7_alg_" + alg)
                    .fmPatch(patch)
                    .build();
            Pattern pat = Pattern.builder("p", 960).addNote(0, 480, 60, 0.9f).build();
            ModuleData mod = ModuleData.builder("Alg " + alg)
                    .ppq(960)
                    .bpm(120.0)
                    .addBus(BusDef.of(0, "main"))
                    .addInstrument(inst)
                    .addTrack(TrackDef.of(0, "t0", "main", inst.id(), 2))
                    .addPattern(pat)
                    .addArrangement(ArrangementEntry.of(0, "p", 0))
                    .build();

            WillowTrackerPlayer player = new WillowTrackerPlayer(mod, cfg);
            player.render(l, r, 0, l.length);

            float peak = 0.0f;
            for (int i = 0; i < l.length; i++) {
                assertTrue(Float.isFinite(l[i]) && Float.isFinite(r[i]), "Non-finite output in DX7 Alg " + alg);
                peak = Math.max(peak, Math.abs(l[i]));
            }
            assertTrue(peak > 0.02f, "DX7 Alg " + alg + " produced silent output");
        }
    }

    @Test
    void fmFluteHasHarmonicContentAndDecayingModulationBrightness() {
        InstrumentDef flute = VeridisQuoPresets.fmFlute();
        Pattern pat = Pattern.builder("hold", 3840)
                .addNote(0, 3840, 69, 0.9f) // A4 = 440 Hz held 2.0s @ 120 BPM
                .build();
        ModuleData mod = ModuleData.builder("Flute Harmonics")
                .ppq(960)
                .bpm(120.0)
                .addBus(BusDef.of(0, "melody"))
                .addInstrument(flute)
                .addTrack(TrackDef.of(0, "flute", "melody", flute.id(), 2))
                .addPattern(pat)
                .addArrangement(ArrangementEntry.of(0, "hold", 0))
                .build();

        int sr = 48_000;
        WillowTrackerPlayer player = new WillowTrackerPlayer(mod, EngineConfig.builder().sampleRate(sr).build());
        float[] l = new float[sr]; // 1.0s
        float[] r = new float[sr];
        player.render(l, r, 0, sr);

        // Early attack window (10ms..31ms): OP2 peaks at ~0.70 rad right after its 10ms attack
        double earlyFund = dftMag(l, 480, 1024, 440.0, sr);
        double earlyHarm2 = dftMag(l, 480, 1024, 880.0, sr);
        double earlyHarm3 = dftMag(l, 480, 1024, 1320.0, sr);
        double earlyBrightRatio = (earlyHarm2 + earlyHarm3) / Math.max(1e-9, earlyFund);

        // Late sustain window (500ms..521ms): modulation index decayed to ~0.25 / 0.08 rad
        double lateFund = dftMag(l, 24_000, 1024, 440.0, sr);
        double lateHarm2 = dftMag(l, 24_000, 1024, 880.0, sr);
        double lateHarm3 = dftMag(l, 24_000, 1024, 1320.0, sr);
        double lateBrightRatio = (lateHarm2 + lateHarm3) / Math.max(1e-9, lateFund);

        assertTrue(earlyBrightRatio > 0.35,
                "FM Flute must not be a bare sine wave; early harmonic ratio=" + earlyBrightRatio);
        assertTrue(earlyBrightRatio > lateBrightRatio * 1.25,
                "FM Flute brightness should evolve/decay over envelope (early="
                        + earlyBrightRatio + ", late=" + lateBrightRatio + ")");
    }

    @Test
    void fmPipesSupportsSixNoteSingleTrackPolyphonyWithoutClipping() {
        InstrumentDef pipes = VeridisQuoPresets.fmPipes();
        Pattern chord6 = Pattern.builder("c6", 1920)
                .addNote(0, 1800, 55, 0.85f)
                .addNote(0, 1800, 62, 0.80f)
                .addNote(0, 1800, 65, 0.78f)
                .addNote(0, 1800, 69, 0.76f)
                .addNote(0, 1800, 70, 0.75f)
                .addNote(0, 1800, 74, 0.72f)
                .build();
        ModuleData mod = ModuleData.builder("Pipes 6-Voice Chord")
                .ppq(960)
                .bpm(120.0)
                .addBus(BusDef.of(0, "harmony"))
                .addInstrument(pipes)
                .addTrack(TrackDef.of(0, "pipes", "harmony", pipes.id(), 6))
                .addPattern(chord6)
                .addArrangement(ArrangementEntry.of(0, "c6", 0))
                .build();

        EngineConfig cfg = EngineConfig.defaults();
        WillowTrackerPlayer player = new WillowTrackerPlayer(mod, cfg);
        float[] l = new float[16_000];
        float[] r = new float[16_000];
        player.render(l, r, 0, l.length);

        assertEquals(6, player.getActiveVoiceCount(), "All 6 chord tones must sound concurrently on one track");
        float peak = 0.0f;
        for (int i = 0; i < l.length; i++) {
            assertTrue(Float.isFinite(l[i]) && Float.isFinite(r[i]));
            peak = Math.max(peak, Math.abs(l[i]));
        }
        assertTrue(peak > 0.1f && peak <= cfg.masterLimiterCeiling() + 1e-6f);
    }

    @Test
    void dx7SysexImporterParsesValidVcedAndVmemAndRejectsMalformedData() {
        byte[] vced = buildSyntheticVced("FLUTE TEST", 4, 3); // Alg 5 (0-based 4), FB=3
        List<InstrumentDef> single = Dx7SysexImporter.importSysex(vced, "test");
        assertEquals(1, single.size());
        InstrumentDef fluteInst = single.get(0);
        assertEquals("FLUTE TEST", fluteInst.name());
        assertEquals(5, fluteInst.fmPatch().algorithmHint());

        // Verify genuine 4-stage envelope mapping preserved (non-ADSR L1/L2/L3/L4)
        MultiStageEnvelopeParams eg = fluteInst.fmPatch().operator(0).envelope();
        assertTrue(eg.level(0) > eg.level(1) && eg.level(1) > eg.level(2),
                "DX7 4-stage L1 > L2 > L3 levels must not be flattened to ADSR");

        // Verify imported DX7 patch renders cleanly
        Pattern pat = Pattern.builder("p", 960).addNote(0, 480, 64, 0.85f).build();
        ModuleData mod = ModuleData.builder("DX7 Render")
                .ppq(960)
                .bpm(120.0)
                .addBus(BusDef.of(0, "main"))
                .addInstrument(fluteInst)
                .addTrack(TrackDef.of(0, "t0", "main", fluteInst.id(), 4))
                .addPattern(pat)
                .addArrangement(ArrangementEntry.of(0, "p", 0))
                .build();
        float[] l = new float[4096];
        float[] r = new float[4096];
        new WillowTrackerPlayer(mod).render(l, r, 0, 4096);
        float peak = 0.0f;
        for (float s : l) {
            assertTrue(Float.isFinite(s));
            peak = Math.max(peak, Math.abs(s));
        }
        assertTrue(peak > 0.05f, "Imported DX7 patch must produce audible output");

        // Test 32-voice VMEM bank import
        byte[] vmem = buildSyntheticVmemBank();
        List<InstrumentDef> bank = Dx7SysexImporter.importSysex(vmem, "rom");
        assertEquals(32, bank.size());
        assertEquals("VOICE 01", bank.get(0).name());
        assertEquals("VOICE 32", bank.get(31).name());

        // Security / robustness checks: corrupt checksum, wrong manufacturer, bad length
        byte[] badChecksum = vced.clone();
        badChecksum[161] = (byte) ((badChecksum[161] + 1) & 0x7F);
        assertThrows(IllegalArgumentException.class, () -> Dx7SysexImporter.importSysex(badChecksum, "bad"));

        byte[] wrongMfr = vced.clone();
        wrongMfr[1] = 0x41; // Roland instead of Yamaha
        assertThrows(IllegalArgumentException.class, () -> Dx7SysexImporter.importSysex(wrongMfr, "bad"));

        assertThrows(IllegalArgumentException.class, () -> Dx7SysexImporter.importSysex(new byte[50], "bad"));
        assertThrows(IllegalArgumentException.class, () -> Dx7SysexImporter.importSysex(new byte[5000], "bad"));
    }

    private static byte[] buildSyntheticVced(String name, int alg0Based, int feedback) {
        byte[] syx = new byte[Dx7SysexImporter.VCED_TOTAL_BYTES];
        syx[0] = (byte) 0xF0;
        syx[1] = 0x43;
        syx[2] = 0x00;
        syx[3] = 0x00;
        syx[4] = 0x01;
        syx[5] = 0x1B;

        // Fill 6 operators (OP6..OP1) with distinct 4-stage DX7 envelopes L1=99, L2=85, L3=70, L4=0
        for (int op = 0; op < 6; op++) {
            int d = 6 + op * 21;
            syx[d] = 85;     // R1
            syx[d + 1] = 60; // R2
            syx[d + 2] = 45; // R3
            syx[d + 3] = 55; // R4
            syx[d + 4] = 99; // L1
            syx[d + 5] = 85; // L2
            syx[d + 6] = 70; // L3
            syx[d + 7] = 0;  // L4
            syx[d + 8] = 39; // BP = C3
            syx[d + 15] = 3; // KVS
            syx[d + 16] = (byte) (op % 2 == 1 ? 95 : 72); // OL
            syx[d + 17] = 0; // Ratio mode
            syx[d + 18] = (byte) (op == 5 ? 1 : (op % 3) + 1); // Coarse ratio
            syx[d + 19] = 0; // Fine
            syx[d + 20] = 7; // Center detune
        }
        syx[6 + 134] = (byte) alg0Based;
        syx[6 + 135] = (byte) feedback;
        syx[6 + 137] = 35; // LFO speed
        syx[6 + 138] = 15; // LFO delay
        syx[6 + 139] = 20; // LFO PMD
        syx[6 + 143] = 3;  // PMS
        syx[6 + 144] = 24; // Transpose C3

        byte[] ascii = String.format("%-10s", name).substring(0, 10).getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(ascii, 0, syx, 6 + 145, 10);

        syx[161] = Dx7SysexImporter.computeChecksum(syx, 6, Dx7SysexImporter.VCED_DATA_BYTES);
        syx[162] = (byte) 0xF7;
        return syx;
    }

    private static byte[] buildSyntheticVmemBank() {
        byte[] syx = new byte[Dx7SysexImporter.VMEM_TOTAL_BYTES];
        syx[0] = (byte) 0xF0;
        syx[1] = 0x43;
        syx[2] = 0x00;
        syx[3] = 0x09;
        syx[4] = 0x20;
        syx[5] = 0x00;

        for (int v = 0; v < 32; v++) {
            int base = 6 + v * 128;
            for (int op = 0; op < 6; op++) {
                int p = base + op * 17;
                syx[p] = 90;     // R1
                syx[p + 1] = 65; // R2
                syx[p + 2] = 50; // R3
                syx[p + 3] = 60; // R4
                syx[p + 4] = 99; // L1
                syx[p + 5] = 85; // L2
                syx[p + 6] = 75; // L3
                syx[p + 7] = 0;  // L4
                syx[p + 12] = (byte) (7 << 3); // DET=7, RS=0
                syx[p + 14] = (byte) (op % 2 == 1 ? 92 : 70); // OL
                syx[p + 15] = (byte) (1 << 1); // FC=1, ratio mode
            }
            syx[base + 110] = (byte) (v % 32); // Cycle across all 32 algorithms
            syx[base + 111] = 2;               // Feedback=2
            syx[base + 117] = 24;              // Transpose C3
            String vname = String.format("VOICE %02d  ", v + 1);
            byte[] ascii = vname.getBytes(StandardCharsets.US_ASCII);
            System.arraycopy(ascii, 0, syx, base + 118, 10);
        }

        syx[4102] = Dx7SysexImporter.computeChecksum(syx, 6, Dx7SysexImporter.VMEM_DATA_BYTES);
        syx[4103] = (byte) 0xF7;
        return syx;
    }

    private static double dftMag(float[] buf, int offset, int len, double freqHz, int sr) {
        double re = 0.0;
        double im = 0.0;
        double w = 2.0 * Math.PI * freqHz / sr;
        for (int i = 0; i < len; i++) {
            double win = 0.5 * (1.0 - Math.cos(2.0 * Math.PI * i / (len - 1)));
            double s = buf[offset + i] * win;
            re += s * Math.cos(w * i);
            im -= s * Math.sin(w * i);
        }
        return Math.hypot(re, im) / len;
    }
}
