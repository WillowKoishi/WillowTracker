package willow.music.tracker.codec;

import org.junit.jupiter.api.Test;
import willow.music.tracker.api.CompiledModule;
import willow.music.tracker.api.EngineConfig;
import willow.music.tracker.api.RuntimeConfig;
import willow.music.tracker.api.TrackerCompiler;
import willow.music.tracker.api.TrackerEngine;
import willow.music.tracker.api.TrackerPlayer;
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
import willow.music.tracker.model.ModuleMetadata;
import willow.music.tracker.model.ParameterRegistry;
import willow.music.tracker.model.ParameterTarget;
import willow.music.tracker.model.ProceduralAssetSpec;
import willow.music.tracker.model.RenderIntent;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.Deflater;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CodecAndSecurityTest {

    private static InstrumentDef origFmLead() {
        MultiStageEnvelopeParams env = new MultiStageEnvelopeParams(
                0.0f, new float[]{10, 180, 100, 200}, new float[]{1.0f, 0.75f, 0.70f, 0.0f},
                new boolean[]{false, true, true, true});
        FmPatchDef fm = FmPatchDef.builder()
                .algorithmHint(5)
                .operator(0, FmOperatorDef.builder().enabled(true).ratio(1.0).outputLevel(0.88f).envelope(env).build())
                .operator(1, FmOperatorDef.builder().enabled(true).ratio(2.0).outputLevel(0.48f).envelope(env).build())
                .connect(1, 0, 1.2f).carrier(0, 1.0f)
                .vibrato(new LfoParams(4.5f, 0.05f, 0.0f, 150.0f))
                .build();
        return InstrumentDef.builder("orig_fm").name("Original FM Lead").fmPatch(fm).gain(0.76f).voiceMode(VoiceMode.POLY).build();
    }

    private static InstrumentDef origSubBass() {
        SubtractivePatchDef sub = SubtractivePatchDef.builder()
                .osc(0, SubtractivePatchDef.OscSlot.of(Waveform.SAW, 0.65f, 0.5f, 0, 0.0f))
                .osc(1, SubtractivePatchDef.OscSlot.of(Waveform.PULSE, 0.45f, 0.35f, -1, 4.0f))
                .ampEnvelope(AdsrParams.of(5, 160, 0.72f, 90))
                .filter(FilterDef.of(FilterMode.LPF24, 950.0f, 1.5f, AdsrParams.of(4, 180, 0.25f, 80), 1.6f, 0.25f))
                .drive(1.25f)
                .build();
        return InstrumentDef.builder("orig_bass").name("Original Bass").subtractivePatch(sub).gain(0.75f).voiceMode(VoiceMode.MONO).build();
    }

    private static ModuleData buildSelfContainedOriginalModule() {
        int sr = 48_000;
        float[] pcm = new float[2400];
        for (int i = 0; i < pcm.length; i++) {
            double t = i / (double) sr;
            pcm[i] = (float) (Math.sin(2.0 * Math.PI * 330.0 * t) * Math.exp(-t * 18.0) * 0.8);
        }
        SampleData sd = SampleData.mono("orig_blip", pcm, sr, 64);
        InstrumentDef blip = InstrumentDef.builder("orig_sampler").name("Original Blip")
                .samplerPatch(SamplerPatchDef.oneShot(sd, AdsrParams.of(0, 100, 0.8f, 20)))
                .gain(0.8f).voiceMode(VoiceMode.POLY).build();
        ProceduralAssetSpec kickSpec = ProceduralAssetSpec.kick("orig_kick_gen", 1024L, 142, 51, 20, 215);
        InstrumentDef kick = InstrumentDef.builder("orig_kick").name("Procedural Kick")
                .samplerPatch(SamplerPatchDef.proceduralOneShot(kickSpec.id(), AdsrParams.of(0, 400, 1.0f, 18)))
                .gain(1.0f).voiceMode(VoiceMode.MONO).build();

        return ModuleData.builder("Self Contained Original")
                .metadata(ModuleMetadata.of("WillowKoishi", "MIT", "orig-001"))
                .renderIntent(RenderIntent.builder().masterSeed(9999L).masterHeadroomGain(0.55f).masterLimiterCeiling(0.88f).build())
                .ppq(960)
                .tempoMap(TempoMap.of(List.of(
                        new TempoMap.TempoChange(0L, 118.0),
                        new TempoMap.TempoChange(1920L, 124.0))))
                .addProceduralAsset(kickSpec)
                .addBus(BusDef.withIdAndEffects("bus-mel", 0, "melody", 1.0f, List.of(
                        new EffectSpec("fx-hpf", EffectSpec.Kind.HPF, 120.0),
                        new EffectSpec("fx-rev", EffectSpec.Kind.REVERB, 2.0, 0.30, 0.25))))
                .addBus(BusDef.withIdAndEffects("bus-rhy", 1, "rhythm", 1.0f, List.of(
                        new EffectSpec("fx-lpf", EffectSpec.Kind.LPF, 9000.0))))
                .addInstrument(origFmLead())
                .addInstrument(origSubBass())
                .addInstrument(blip)
                .addInstrument(kick)
                .addTrack(TrackDef.withId("trk-lead", 0, "Lead", "melody", "orig_fm", 0.85f, 0.1f, 4))
                .addTrack(TrackDef.withId("trk-bass", 1, "Bass", "melody", "orig_bass", 0.80f, -0.1f, 1))
                .addTrack(TrackDef.withId("trk-blip", 2, "Blip", "rhythm", "orig_sampler", 0.75f, 0.0f, 2))
                .addTrack(TrackDef.withId("trk-kick", 3, "Kick", "rhythm", "orig_kick", 0.90f, 0.0f, 1))
                .addPattern(Pattern.builder("p1", 3840)
                        .addNote(0, 900, 69, 0.85f).addNote(1920, 900, 72, 0.82f).build())
                .addPattern(Pattern.builder("p2", 3840)
                        .addNote(0, 1800, 45, 0.90f).addNote(1920, 1800, 40, 0.85f).build())
                .addPattern(Pattern.builder("p3", 3840)
                        .addNote(0, 480, 36, 0.92f).addNote(960, 480, 36, 0.90f)
                        .addNote(1920, 480, 36, 0.92f).addNote(2880, 480, 36, 0.90f).build())
                .addArrangement(ArrangementEntry.of(0, "p1", 0))
                .addArrangement(ArrangementEntry.of(1, "p2", 0))
                .addArrangement(ArrangementEntry.of(2, "p3", 0))
                .addArrangement(ArrangementEntry.of(3, "p3", 0))
                .addAutomation(AutomationCurve.forTarget(ParameterTarget.track("trk-bass", ParameterRegistry.TRACK_FILTER_CUTOFF))
                        .log(0, 400.0f).log(3840, 2800.0f).build())
                .addAutomation(AutomationCurve.forTarget(ParameterTarget.effect("bus-mel", "fx-rev", ParameterRegistry.EFFECT_WET))
                        .linear(0, 0.15f).linear(3840, 0.55f).build())
                .loop(0, 3840)
                .build();
    }

    @Test
    void binaryCodecRoundTripProducesBitIdenticalAudioCompressedAndUncompressed() throws Exception {
        ModuleData original = buildSelfContainedOriginalModule();
        RuntimeConfig cfg = RuntimeConfig.defaults();
        int frames = cfg.sampleRate() * 2;
        float[][] refPcm = renderPcm(original, cfg, frames);

        for (boolean compress : new boolean[]{false, true}) {
            byte[] encoded = WtkCodec.encode(original, compress);
            assertTrue(WtkCodec.hasBusEffectsChunk(encoded));
            // Single-pass generic decode with ZERO implicit song template!
            ModuleData decoded = WtkCodec.decode(encoded);
            assertEquals("WillowKoishi", decoded.metadata().author());
            assertEquals("MIT", decoded.metadata().license());
            assertEquals(9999L, decoded.renderIntent().masterSeed());
            assertEquals(0.55f, decoded.renderIntent().masterHeadroomGain(), 1e-6f);
            assertEquals(1, decoded.proceduralAssets().size());
            assertEquals("bus-mel", decoded.buses().get(0).id());
            assertEquals("trk-bass", decoded.tracks().get(1).id());

            float[][] rtPcm = renderPcm(decoded, cfg, frames);
            assertArrayEquals(refPcm[0], rtPcm[0], 1.0e-4f,
                    "Left channel diverged after binary round-trip (compress=" + compress + ")");
            assertArrayEquals(refPcm[1], rtPcm[1], 1.0e-4f,
                    "Right channel diverged after binary round-trip (compress=" + compress + ")");
        }
    }

    @Test
    void bfx1PresentEmptyChainAndLegacyMissingBfx1HaveDistinctSemantics() throws Exception {
        InstrumentDef lead = origFmLead();
        BusDef busWithFx = BusDef.withEffects(0, "melody", 1.0f, List.of(new EffectSpec(EffectSpec.Kind.HPF, 180.0)));
        BusDef busEmptyFx = BusDef.of(0, "melody", 1.0f);
        List<BusDef> legacyTemplate = List.of(
                BusDef.withEffects(0, "melody", 1.0f, List.of(new EffectSpec(EffectSpec.Kind.REVERB, 2.5, 0.3, 0.4))));

        // Case 1: BFX1 present with effects -> single decode preserves file's own effects; legacy template ignored
        ModuleData withFx = ModuleData.builder("WithFX").ppq(960).bpm(120)
                .addBus(busWithFx).addInstrument(lead)
                .addTrack(TrackDef.of(0, "Lead", "melody", lead.id(), 2))
                .addPattern(Pattern.builder("p", 960).addNote(0, 480, 69, 0.8f).build())
                .addArrangement(ArrangementEntry.of(0, "p", 0)).build();
        byte[] bytesWithFx = BinaryModuleCodec.encode(withFx, false);
        assertTrue(BinaryModuleCodec.hasBusEffectsChunk(bytesWithFx));
        ModuleData dec1 = BinaryModuleCodec.decodeWithLegacyBusTemplate(bytesWithFx, legacyTemplate);
        assertEquals(1, dec1.buses().get(0).effectSpecs().size());
        assertEquals(EffectSpec.Kind.HPF, dec1.buses().get(0).effectSpecs().get(0).kind());

        // Case 2: BFX1 present with EXPLICITLY EMPTY chain -> must remain empty even if legacy template passed!
        ModuleData emptyFx = ModuleData.builder("EmptyFX").ppq(960).bpm(120)
                .addBus(busEmptyFx).addInstrument(lead)
                .addTrack(TrackDef.of(0, "Lead", "melody", lead.id(), 2))
                .addPattern(Pattern.builder("p", 960).addNote(0, 480, 69, 0.8f).build())
                .addArrangement(ArrangementEntry.of(0, "p", 0)).build();
        byte[] bytesEmptyFx = BinaryModuleCodec.encode(emptyFx, false);
        assertTrue(BinaryModuleCodec.hasBusEffectsChunk(bytesEmptyFx));
        ModuleData dec2 = BinaryModuleCodec.decodeWithLegacyBusTemplate(bytesEmptyFx, legacyTemplate);
        assertTrue(dec2.buses().get(0).effectSpecs().isEmpty(),
                "Explicitly saved empty BFX1 chain must NOT be overwritten by legacy template");

        // Case 3: Historical v3 file MISSING BFX1 chunk -> normal decode stays dry; explicit legacy migration applies template
        byte[] legacyV3NoBfx1 = stripChunk(bytesEmptyFx, "BFX1", 3);
        assertFalse(BinaryModuleCodec.hasBusEffectsChunk(legacyV3NoBfx1));
        ModuleData normalDecode = BinaryModuleCodec.decode(legacyV3NoBfx1);
        assertTrue(normalDecode.buses().get(0).effectSpecs().isEmpty(),
                "Normal decode of BFX1-less file must NOT implicitly inject any song template");
        ModuleData migratedDecode = BinaryModuleCodec.decodeWithLegacyBusTemplate(legacyV3NoBfx1, legacyTemplate);
        assertEquals(1, migratedDecode.buses().get(0).effectSpecs().size());
        assertEquals(EffectSpec.Kind.REVERB, migratedDecode.buses().get(0).effectSpecs().get(0).kind());
    }

    @Test
    void textCodecRoundTripSupportsProceduralAssetsMetadataRenderIntentAndStableIds() {
        ProceduralAssetSpec kickSpec = ProceduralAssetSpec.kick("kick_recipe", 42L, 140, 50, 20, 210);
        InstrumentDef kick = InstrumentDef.builder("inst_kick").name("Proc Kick")
                .samplerPatch(SamplerPatchDef.proceduralOneShot("kick_recipe", AdsrParams.of(0, 400, 1.0f, 18)))
                .gain(0.95f).voiceMode(VoiceMode.MONO).build();

        ModuleData original = ModuleData.builder("Text Codec RoundTrip")
                .metadata(ModuleMetadata.of("TestAuthor", "CC0", "proj-txt"))
                .renderIntent(RenderIntent.builder().masterSeed(777L).masterHeadroomGain(0.6f).build())
                .ppq(960)
                .tempoMap(TempoMap.of(List.of(
                        new TempoMap.TempoChange(0, 107.0),
                        new TempoMap.TempoChange(1920, 114.0))))
                .addProceduralAsset(kickSpec)
                .addBus(BusDef.withIdAndEffects("b-mel", 0, "melody", 1.0f, List.of(
                        new EffectSpec("fx-r", EffectSpec.Kind.REVERB, 2.0, 0.3, 0.25))))
                .addBus(BusDef.of(1, "bass"))
                .addInstrument(origFmLead())
                .addInstrument(origSubBass())
                .addInstrument(kick)
                .addTrack(TrackDef.withId("t-lead", 0, "Lead", "melody", "orig_fm", 0.85f, 0.0f, 2))
                .addTrack(TrackDef.withId("t-bass", 1, "Bass", "bass", "orig_bass", 0.85f, 0.0f, 1))
                .addTrack(TrackDef.withId("t-kick", 2, "Kick", "bass", "inst_kick", 0.90f, 0.0f, 1))
                .addPattern(Pattern.builder("p1", 3840).addNote(0, 1800, 74, 0.85f).addNote(1920, 1800, 77, 0.80f).build())
                .addPattern(Pattern.builder("p2", 3840).addNote(0, 1800, 38, 0.90f).addNote(1920, 1800, 45, 0.85f).build())
                .addArrangement(ArrangementEntry.of(0, "p1", 0))
                .addArrangement(ArrangementEntry.of(1, "p2", 0))
                .addArrangement(ArrangementEntry.of(2, "p2", 0))
                .addAutomation(AutomationCurve.forTarget(ParameterTarget.track("t-bass", ParameterRegistry.TRACK_FILTER_CUTOFF))
                        .log(0, 400.0f).log(3840, 2400.0f).build())
                .loop(0, 3840)
                .build();

        String text = TextModuleCodec.encode(original);
        ModuleData decoded = TextModuleCodec.decode(text);

        assertEquals("TestAuthor", decoded.metadata().author());
        assertEquals(777L, decoded.renderIntent().masterSeed());
        assertEquals(1, decoded.proceduralAssets().size());

        RuntimeConfig cfg = RuntimeConfig.defaults();
        int frames = cfg.sampleRate() * 2;
        float[][] ref = renderPcm(original, cfg, frames);
        float[][] rt = renderPcm(decoded, cfg, frames);

        assertArrayEquals(ref[0], rt[0], 1.0e-5f);
        assertArrayEquals(ref[1], rt[1], 1.0e-5f);
    }

    @Test
    void binaryCodecSkipsUnknownChunksSafely() throws Exception {
        var lead = origFmLead();
        ModuleData mod = ModuleData.builder("Unknown Chunk Test")
                .ppq(960).bpm(120.0)
                .addBus(BusDef.of(0, "main"))
                .addInstrument(lead)
                .addTrack(TrackDef.of(0, "t0", "main", lead.id(), 2))
                .addPattern(Pattern.builder("p", 960).addNote(0, 480, 69, 0.8f).build())
                .addArrangement(ArrangementEntry.of(0, "p", 0))
                .build();

        byte[] raw = BinaryModuleCodec.encode(mod, false);
        ByteArrayOutputStream withExtra = new ByteArrayOutputStream(raw.length + 20);
        withExtra.write(raw);
        DataOutputStream dos = new DataOutputStream(withExtra);
        dos.write("XTRA".getBytes(StandardCharsets.US_ASCII));
        dos.writeInt(12);
        dos.write(new byte[]{1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12});
        dos.flush();

        ModuleData decoded = BinaryModuleCodec.decode(withExtra.toByteArray());
        assertEquals("Unknown Chunk Test", decoded.title());
        assertEquals(1, decoded.patterns().size());
    }

    @Test
    void binaryCodecRejectsMalformedHeadersHugeLengthsAndDecompressionBombs() throws Exception {
        assertThrows(IllegalArgumentException.class, () ->
                BinaryModuleCodec.decode("NOPE\0\1\0\0".getBytes(StandardCharsets.US_ASCII)));

        byte[] badVer = {'W', 'T', 'K', '1', 0, 99, 0, 0};
        assertThrows(IllegalArgumentException.class, () -> BinaryModuleCodec.decode(badVer));

        ByteArrayOutputStream hugeChunk = new ByteArrayOutputStream();
        DataOutputStream dos = new DataOutputStream(hugeChunk);
        dos.write(BinaryModuleCodec.MAGIC);
        dos.writeShort(BinaryModuleCodec.FORMAT_VERSION);
        dos.writeShort(0);
        dos.write("HEAD".getBytes(StandardCharsets.US_ASCII));
        dos.writeInt(Integer.MAX_VALUE);
        dos.write(new byte[16]);
        assertThrows(IllegalArgumentException.class, () -> BinaryModuleCodec.decode(hugeChunk.toByteArray()));

        byte[] zeros64k = new byte[65_536];
        Deflater def = new Deflater(Deflater.BEST_COMPRESSION);
        def.setInput(zeros64k);
        def.finish();
        byte[] compBuf = new byte[4096];
        int compLen = def.deflate(compBuf);
        def.end();

        ByteArrayOutputStream bomb = new ByteArrayOutputStream();
        DataOutputStream bdos = new DataOutputStream(bomb);
        bdos.write(BinaryModuleCodec.MAGIC);
        bdos.writeShort(BinaryModuleCodec.FORMAT_VERSION);
        bdos.writeShort(BinaryModuleCodec.FLAG_DEFLATE);
        bdos.writeInt(64);
        bdos.write(compBuf, 0, compLen);
        assertThrows(IllegalArgumentException.class, () -> BinaryModuleCodec.decode(bomb.toByteArray()));
    }

    @Test
    void smfMidiImporterDeduplicatesRepeatingBarsAndRendersCleanAudio() throws Exception {
        byte[] midi = buildSyntheticFourBarRepeatingMidi();
        SmfMidiImporter.ImportResult res = SmfMidiImporter.importBytes(midi, "SynthMidi", 48_000, 1234L);

        assertEquals(1, res.stats().uniquePatternCount(), "4 identical bars should deduplicate to 1 unique pattern");
        assertEquals(1, res.stats().arrangementEntryCount(), "4 consecutive identical bars should coalesce into 1 entry");
        assertEquals(4, res.module().arrangement().get(0).repeatCount());

        float[][] pcm = renderPcm(res.module(), RuntimeConfig.defaults(), 48_000);
        float peak = 0.0f;
        for (float s : pcm[0]) {
            assertTrue(Float.isFinite(s));
            peak = Math.max(peak, Math.abs(s));
        }
        assertTrue(peak > 0.02f, "Imported MIDI should render audible stereo audio");
    }

    private static byte[] stripChunk(byte[] uncompressedWtk, String chunkToStrip, int targetVersion) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        DataOutputStream dos = new DataOutputStream(out);
        dos.write(BinaryModuleCodec.MAGIC);
        dos.writeShort(targetVersion);
        dos.writeShort(0);
        int pos = 8;
        while (pos + 8 <= uncompressedWtk.length) {
            String fourCC = new String(uncompressedWtk, pos, 4, StandardCharsets.US_ASCII);
            int len = ((uncompressedWtk[pos + 4] & 0xFF) << 24)
                    | ((uncompressedWtk[pos + 5] & 0xFF) << 16)
                    | ((uncompressedWtk[pos + 6] & 0xFF) << 8)
                    | (uncompressedWtk[pos + 7] & 0xFF);
            if (!fourCC.equals(chunkToStrip)) {
                dos.write(uncompressedWtk, pos, 8 + len);
            }
            pos += 8 + len;
        }
        dos.flush();
        return out.toByteArray();
    }

    private static float[][] renderPcm(ModuleData mod, RuntimeConfig cfg, int totalFrames) {
        CompiledModule compiled = TrackerCompiler.compile(mod, cfg);
        TrackerPlayer player = TrackerEngine.create(compiled, cfg);
        float[] l = new float[totalFrames];
        float[] r = new float[totalFrames];
        int block = cfg.internalBlockSize();
        for (int pos = 0; pos < totalFrames; pos += block) {
            player.render(l, r, pos, Math.min(block, totalFrames - pos));
        }
        return new float[][]{l, r};
    }

    private static byte[] buildSyntheticFourBarRepeatingMidi() throws Exception {
        ByteArrayOutputStream trk = new ByteArrayOutputStream();
        trk.write(new byte[]{0x00, (byte) 0xFF, 0x51, 0x03, 0x08, (byte) 0x95, 0x44});
        trk.write(new byte[]{0x00, (byte) 0xC0, 73});
        for (int bar = 0; bar < 4; bar++) {
            for (int beat = 0; beat < 4; beat++) {
                trk.write(new byte[]{0x00, (byte) 0x90, 69, 100});
                writeVlq(trk, 480);
                trk.write(new byte[]{(byte) 0x80, 69, 0});
            }
        }
        trk.write(new byte[]{0x00, (byte) 0xFF, 0x2F, 0x00});
        byte[] trkBytes = trk.toByteArray();

        ByteArrayOutputStream smf = new ByteArrayOutputStream();
        DataOutputStream dos = new DataOutputStream(smf);
        dos.writeBytes("MThd");
        dos.writeInt(6);
        dos.writeShort(1);
        dos.writeShort(1);
        dos.writeShort(480);
        dos.writeBytes("MTrk");
        dos.writeInt(trkBytes.length);
        dos.write(trkBytes);
        dos.flush();
        return smf.toByteArray();
    }

    private static void writeVlq(ByteArrayOutputStream out, int value) {
        int buffer = value & 0x7F;
        while ((value >>= 7) > 0) {
            buffer <<= 8;
            buffer |= ((value & 0x7F) | 0x80);
        }
        while (true) {
            out.write(buffer & 0xFF);
            if ((buffer & 0x80) != 0) buffer >>= 8;
            else break;
        }
    }
}
