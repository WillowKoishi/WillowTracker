package willow.music.tracker.core;

import org.junit.jupiter.api.Test;
import willow.music.tracker.api.EngineConfig;
import willow.music.tracker.core.automation.AutomationCurve;
import willow.music.tracker.core.dsp.EffectSpec;
import willow.music.tracker.core.instrument.AdsrParams;
import willow.music.tracker.core.instrument.FilterDef;
import willow.music.tracker.core.instrument.FilterMode;
import willow.music.tracker.core.instrument.FmOperatorDef;
import willow.music.tracker.core.instrument.FmPatchDef;
import willow.music.tracker.core.instrument.InstrumentDef;
import willow.music.tracker.core.instrument.LfoParams;
import willow.music.tracker.core.instrument.MultiStageEnvelopeParams;
import willow.music.tracker.core.instrument.SampleData;
import willow.music.tracker.core.instrument.SamplerPatchDef;
import willow.music.tracker.core.instrument.SubtractivePatchDef;
import willow.music.tracker.core.instrument.VoiceMode;
import willow.music.tracker.core.instrument.Waveform;
import willow.music.tracker.core.sequencer.ArrangementEntry;
import willow.music.tracker.core.sequencer.BusDef;
import willow.music.tracker.core.sequencer.ModuleData;
import willow.music.tracker.core.sequencer.Pattern;
import willow.music.tracker.core.sequencer.TempoMap;
import willow.music.tracker.core.sequencer.TrackDef;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M0 frozen PCM regression baseline for three original, self-contained fixtures.
 * Locks exact IEEE-754 Float32 PCM output and 5-bus stems across architectural refactoring.
 */
public class OriginalPcmBaselineTest {

    private static final int SAMPLE_RATE = 48_000;
    private static final int BLOCK_SIZE = 256;
    private static final long SEED = 0x57494C4C4F575452L;

    public static ModuleData fixtureBasicMultiTempo() {
        InstrumentDef lead = InstrumentDef.builder("orig_lead")
                .name("Original Pulse Lead")
                .waveform(Waveform.PULSE)
                .pulseDuty(0.35f)
                .gain(0.45f)
                .ampEnvelope(AdsrParams.of(8.0f, 120.0f, 0.70f, 110.0f))
                .voiceMode(VoiceMode.POLY)
                .build();
        InstrumentDef bass = InstrumentDef.builder("orig_bass")
                .name("Original Saw Bass")
                .waveform(Waveform.SAW)
                .gain(0.40f)
                .ampEnvelope(AdsrParams.of(4.0f, 140.0f, 0.65f, 80.0f))
                .voiceMode(VoiceMode.MONO)
                .portamentoMs(25.0f)
                .build();

        Pattern pLead = Pattern.builder("p_lead", 3840)
                .addNote(0, 900, 69, 0.85f)
                .addNote(960, 900, 72, 0.80f)
                .addNote(1920, 900, 76, 0.88f)
                .addNote(2880, 900, 74, 0.82f)
                .build();
        Pattern pBass = Pattern.builder("p_bass", 3840)
                .addNote(0, 1860, 45, 0.90f)
                .addNote(1920, 1860, 40, 0.88f)
                .build();

        return ModuleData.builder("Original Basic Multi-Tempo")
                .ppq(960)
                .tempoMap(TempoMap.of(List.of(
                        new TempoMap.TempoChange(0L, 110.0),
                        new TempoMap.TempoChange(1920L, 132.0),
                        new TempoMap.TempoChange(2880L, 96.0)
                )))
                .addBus(BusDef.of(0, "lead"))
                .addBus(BusDef.of(1, "bass"))
                .addInstrument(lead)
                .addInstrument(bass)
                .addTrack(new TrackDef(0, "Lead", "lead", "orig_lead", 0.85f, 0.15f, 4))
                .addTrack(new TrackDef(1, "Bass", "bass", "orig_bass", 0.90f, -0.10f, 1))
                .addPattern(pLead)
                .addPattern(pBass)
                .addArrangement(ArrangementEntry.of(0, "p_lead", 0L))
                .addArrangement(ArrangementEntry.of(1, "p_bass", 0L))
                .lengthTicks(3840L)
                .build();
    }

    public static ModuleData fixtureFmAndFiveBusDsp() {
        MultiStageEnvelopeParams modEnv = new MultiStageEnvelopeParams(
                0.0f,
                new float[]{5.0f, 220.0f, 100.0f, 180.0f},
                new float[]{1.0f, 0.45f, 0.40f, 0.0f},
                new boolean[]{false, true, true, true});
        MultiStageEnvelopeParams carEnv = new MultiStageEnvelopeParams(
                0.0f,
                new float[]{12.0f, 180.0f, 100.0f, 220.0f},
                new float[]{1.0f, 0.78f, 0.72f, 0.0f},
                new boolean[]{false, true, true, true});

        FmPatchDef fmPatch = FmPatchDef.builder()
                .algorithmHint(5)
                .operator(0, FmOperatorDef.builder().enabled(true).ratio(1.0).outputLevel(0.90f).envelope(carEnv).build())
                .operator(1, FmOperatorDef.builder().enabled(true).ratio(2.0).outputLevel(0.55f).feedbackIndexRad(0.25f).envelope(modEnv).build())
                .connect(1, 0, 1.35f)
                .carrier(0, 1.0f)
                .vibrato(new LfoParams(4.5f, 0.06f, 0.0f, 200.0f))
                .build();
        InstrumentDef fmBell = InstrumentDef.builder("orig_fm_bell")
                .name("Original FM Bell")
                .fmPatch(fmPatch)
                .gain(0.75f)
                .voiceMode(VoiceMode.POLY)
                .build();

        SubtractivePatchDef subPatch = SubtractivePatchDef.builder()
                .osc(0, SubtractivePatchDef.OscSlot.of(Waveform.SAW, 0.55f, 0.5f, 0, -5.0f))
                .osc(1, SubtractivePatchDef.OscSlot.of(Waveform.PULSE, 0.45f, 0.38f, -1, 5.0f))
                .ampEnvelope(AdsrParams.of(15.0f, 200.0f, 0.75f, 240.0f))
                .filter(FilterDef.of(FilterMode.LPF24, 1400.0f, 1.6f,
                        AdsrParams.of(10.0f, 260.0f, 0.25f, 180.0f), 1.8f, 0.35f))
                .drive(1.15f)
                .build();
        InstrumentDef subPad = InstrumentDef.builder("orig_sub_pad")
                .name("Original Subtractive Pad")
                .subtractivePatch(subPatch)
                .gain(0.68f)
                .voiceMode(VoiceMode.POLY)
                .build();

        InstrumentDef perc = InstrumentDef.builder("orig_kick")
                .name("Original Kick")
                .waveform(Waveform.SINE)
                .gain(0.80f)
                .ampEnvelope(AdsrParams.percussive(1.0f, 170.0f))
                .pitchSweep(135.0f, 48.0f, 30.0f)
                .voiceMode(VoiceMode.MONO)
                .build();

        Pattern pFm = Pattern.builder("p_fm", 3840)
                .addNote(0, 1440, 64, 0.86f)
                .addNote(1920, 1440, 71, 0.84f)
                .build();
        Pattern pPad = Pattern.builder("p_pad", 3840)
                .addNote(0, 3600, 52, 0.75f)
                .addNote(0, 3600, 59, 0.72f)
                .addNote(0, 3600, 64, 0.70f)
                .build();
        Pattern pKick = Pattern.builder("p_kick", 3840)
                .addNote(0, 480, 36, 0.92f)
                .addNote(960, 480, 36, 0.88f)
                .addNote(1920, 480, 36, 0.92f)
                .addNote(2880, 480, 36, 0.88f)
                .build();

        double bpm = 120.0;
        return ModuleData.builder("Original FM & 5-Bus DSP")
                .ppq(960)
                .bpm(bpm)
                .addBus(BusDef.withEffects(0, "melody", 1.0f, List.of(
                        new EffectSpec(EffectSpec.Kind.HPF, 120),
                        new EffectSpec(EffectSpec.Kind.CHORUS, 0.30, 14.0, 2.0, 0.25, 0.25),
                        new EffectSpec(EffectSpec.Kind.BPM_DELAY, bpm, 0.75, 0.5, 0.28, 6000, 0.22, 1))))
                .addBus(BusDef.withEffects(1, "harmony", 1.0f, List.of(
                        new EffectSpec(EffectSpec.Kind.LPF, 8500),
                        new EffectSpec(EffectSpec.Kind.REVERB, 2.2, 0.35, 0.26))))
                .addBus(BusDef.withEffects(2, "bass", 1.0f, List.of(
                        new EffectSpec(EffectSpec.Kind.SATURATION, 1.4, 0.30, 1),
                        new EffectSpec(EffectSpec.Kind.LPF, 1800))))
                .addBus(BusDef.withEffects(3, "modulation", 1.0f, List.of(
                        new EffectSpec(EffectSpec.Kind.PHASER, 6, 0.22, 260, 2800, 0.35, 0.42, 0.16),
                        new EffectSpec(EffectSpec.Kind.ROOM, 1.8, 0.30, 0.22, 12.0, 0.40, 1.1, 0.65))))
                .addBus(BusDef.withEffects(4, "rhythm", 1.0f, List.of(
                        new EffectSpec(EffectSpec.Kind.PEAK, 55.0, 1.1, 2.5),
                        new EffectSpec(EffectSpec.Kind.BALANCE, 0.02))))
                .addInstrument(fmBell)
                .addInstrument(subPad)
                .addInstrument(perc)
                .addTrack(new TrackDef(0, "FM Bell", "melody", "orig_fm_bell", 0.85f, 0.10f, 4))
                .addTrack(new TrackDef(1, "Harm Bell", "harmony", "orig_fm_bell", 0.65f, -0.15f, 4))
                .addTrack(new TrackDef(2, "Sub Bass", "bass", "orig_sub_pad", 0.75f, 0.0f, 2))
                .addTrack(new TrackDef(3, "Mod Pad", "modulation", "orig_sub_pad", 0.78f, -0.08f, 6))
                .addTrack(new TrackDef(4, "Kick", "rhythm", "orig_kick", 0.90f, 0.0f, 1))
                .addPattern(pFm)
                .addPattern(pPad)
                .addPattern(pKick)
                .addArrangement(ArrangementEntry.of(0, "p_fm", 0L))
                .addArrangement(ArrangementEntry.of(1, "p_fm", 480L))
                .addArrangement(ArrangementEntry.of(2, "p_pad", 0L))
                .addArrangement(ArrangementEntry.of(3, "p_pad", 0L))
                .addArrangement(ArrangementEntry.of(4, "p_kick", 0L))
                .lengthTicks(3840L)
                .build();
    }

    public static ModuleData fixtureSamplerLoopAndAutomation() {
        int len = 4800;
        float[] mono = new float[len];
        for (int i = 0; i < len; i++) {
            double t = i / (double) SAMPLE_RATE;
            double env = Math.exp(-t * 14.0);
            mono[i] = (float) (Math.sin(2.0 * Math.PI * 220.0 * t) * env * 0.85);
        }
        SampleData sampMono = SampleData.mono("orig_pluck_pcm", mono, SAMPLE_RATE, 57);
        InstrumentDef pluck = InstrumentDef.builder("orig_pluck")
                .name("Original Pluck Sampler")
                .samplerPatch(SamplerPatchDef.oneShot(sampMono, AdsrParams.of(1.0f, 180.0f, 0.8f, 40.0f)))
                .gain(0.85f)
                .voiceMode(VoiceMode.POLY)
                .build();

        SubtractivePatchDef sweepPatch = SubtractivePatchDef.builder()
                .osc(0, SubtractivePatchDef.OscSlot.of(Waveform.SAW, 0.70f, 0.5f, 0, 0.0f))
                .ampEnvelope(AdsrParams.of(5.0f, 120.0f, 0.85f, 80.0f))
                .filter(FilterDef.of(FilterMode.LPF12, 600.0f, 2.0f))
                .build();
        InstrumentDef arp = InstrumentDef.builder("orig_arp")
                .name("Original Filtered Arp")
                .subtractivePatch(sweepPatch)
                .gain(0.70f)
                .voiceMode(VoiceMode.POLY)
                .build();

        Pattern pPluck = Pattern.builder("p_pluck", 3840)
                .addNote(0, 480, 57, 0.90f)
                .addNote(960, 480, 60, 0.85f)
                .addNote(1920, 480, 64, 0.88f)
                .addNote(2880, 480, 69, 0.90f)
                .build();
        Pattern pArp = Pattern.builder("p_arp", 3840)
                .addNote(0, 3600, 45, 0.80f)
                .build();

        return ModuleData.builder("Original Sampler Loop & Automation")
                .ppq(960)
                .bpm(120.0)
                .addBus(BusDef.of(0, "main"))
                .addBus(BusDef.of(1, "synth"))
                .addInstrument(pluck)
                .addInstrument(arp)
                .addTrack(new TrackDef(0, "Pluck", "main", "orig_pluck", 0.85f, -0.20f, 4))
                .addTrack(new TrackDef(1, "Arp", "synth", "orig_arp", 0.80f, 0.20f, 2))
                .addPattern(pPluck)
                .addPattern(pArp)
                .addArrangement(ArrangementEntry.of(0, "p_pluck", 0L))
                .addArrangement(ArrangementEntry.of(1, "p_arp", 0L))
                .addAutomation(AutomationCurve.trackFilterCutoff(1).log(0L, 350.0f).log(3840L, 3600.0f).build())
                .addAutomation(AutomationCurve.trackGain(1).linear(0L, 0.6f).linear(3840L, 1.1f).build())
                .addAutomation(AutomationCurve.busGain(0).linear(0L, 1.0f).linear(1920L, 0.75f).linear(3840L, 1.0f).build())
                .addAutomation(AutomationCurve.busWidth(1).step(0L, 0.5f).step(1920L, 1.5f).build())
                .loop(0L, 3840L)
                .build();
    }

    @Test
    void originalFixturesMatchFrozenFloat32PcmAndFiveBusStems() throws Exception {
        EngineConfig cfg = EngineConfig.builder()
                .sampleRate(SAMPLE_RATE)
                .internalBlockSize(BLOCK_SIZE)
                .masterSeed(SEED)
                .build();

        String hBasic = renderHash(fixtureBasicMultiTempo(), cfg, SAMPLE_RATE * 2);
        String hFm = renderHash(fixtureFmAndFiveBusDsp(), cfg, SAMPLE_RATE * 2);
        String hSamp = renderHash(fixtureSamplerLoopAndAutomation(), cfg, SAMPLE_RATE * 3);
        String[] fmStems = renderStemHashes(fixtureFmAndFiveBusDsp(), cfg, SAMPLE_RATE * 2);

        assertEquals("7cb9a9e198dd2491d5a67bfa50f8bd9807dd7a7b04631f582ff20731f48e70e6", hBasic,
                "Basic multi-tempo fixture PCM diverged from frozen M0 baseline");
        assertEquals("899d1a605f2084c7d693800aa6c2484c2f3f9ea9c5464af6f3a8100a355e5811", hFm,
                "FM + 5-bus DSP fixture PCM diverged from frozen M0 baseline");
        assertEquals("009a207422dc118ac247441415ea6767fe49bf22904d464912bb0d4a69481790", hSamp,
                "Sampler + loop + automation fixture PCM diverged from frozen M0 baseline");
        String[] expectedStems = {
                "9c7dd1e0d5724903278439959cfb184f9e8b7afa145273069bdec5b2dbd80446",
                "adbb254664d3d1b2d3ecb06326855d9153ecf8fc272821ee56c115c590d84cd2",
                "671fbc328e9622e15a9a83cc3fd80ca6f395ae39479487aca2b151d26640c337",
                "008ccc0ecf13d90cddd21c8b81bd61c70b11faf334b780b49a415d50ce0d3b38",
                "5df395b58f58f4f47aaab87be041a95322708a651b20ee0f90131598a007c0b8"
        };
        assertEquals(expectedStems.length, fmStems.length);
        for (int b = 0; b < expectedStems.length; b++) {
            assertEquals(expectedStems[b], fmStems[b], "Bus stem " + b + " diverged from frozen M0 baseline");
        }
    }

    static String renderHash(ModuleData module, EngineConfig cfg, int totalFrames) throws Exception {
        WillowTrackerPlayer player = new WillowTrackerPlayer(module, cfg);
        float[] l = new float[BLOCK_SIZE];
        float[] r = new float[BLOCK_SIZE];
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        ByteBuffer buf = ByteBuffer.allocate(BLOCK_SIZE * 8).order(ByteOrder.LITTLE_ENDIAN);
        int remaining = totalFrames;
        double energy = 0.0;
        while (remaining > 0) {
            int n = Math.min(BLOCK_SIZE, remaining);
            player.render(l, r, 0, n);
            buf.clear();
            for (int i = 0; i < n; i++) {
                buf.putInt(Float.floatToRawIntBits(l[i]));
                buf.putInt(Float.floatToRawIntBits(r[i]));
                energy += l[i] * l[i] + r[i] * r[i];
            }
            md.update(buf.array(), 0, n * 8);
            remaining -= n;
        }
        assertTrue(energy > 0.01, "Rendered fixture must produce audible audio: " + module.title());
        return HexFormat.of().formatHex(md.digest());
    }

    static String[] renderStemHashes(ModuleData module, EngineConfig cfg, int totalFrames) throws Exception {
        WillowTrackerPlayer player = new WillowTrackerPlayer(module, cfg);
        player.setStemCaptureEnabled(true);
        int busCount = module.buses().size();
        MessageDigest[] digests = new MessageDigest[busCount];
        for (int b = 0; b < busCount; b++) {
            digests[b] = MessageDigest.getInstance("SHA-256");
        }
        float[] l = new float[BLOCK_SIZE];
        float[] r = new float[BLOCK_SIZE];
        float[] sl = new float[BLOCK_SIZE];
        float[] sr = new float[BLOCK_SIZE];
        ByteBuffer buf = ByteBuffer.allocate(BLOCK_SIZE * 8).order(ByteOrder.LITTLE_ENDIAN);
        int remaining = totalFrames;
        while (remaining > 0) {
            int n = Math.min(BLOCK_SIZE, remaining);
            player.render(l, r, 0, n);
            for (int b = 0; b < busCount; b++) {
                player.copyLastBusStem(b, sl, sr, 0, n);
                buf.clear();
                for (int i = 0; i < n; i++) {
                    buf.putInt(Float.floatToRawIntBits(sl[i]));
                    buf.putInt(Float.floatToRawIntBits(sr[i]));
                }
                digests[b].update(buf.array(), 0, n * 8);
            }
            remaining -= n;
        }
        String[] out = new String[busCount];
        for (int b = 0; b < busCount; b++) {
            out[b] = HexFormat.of().formatHex(digests[b].digest());
        }
        return out;
    }
}
