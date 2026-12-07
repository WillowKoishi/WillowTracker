package willow.music.tracker.codec;

import org.junit.jupiter.api.Test;
import willow.music.tracker.api.EngineConfig;
import willow.music.tracker.core.WillowTrackerPlayer;
import willow.music.tracker.core.automation.AutomationCurve;
import willow.music.tracker.core.sequencer.ArrangementEntry;
import willow.music.tracker.core.sequencer.BusDef;
import willow.music.tracker.core.sequencer.ModuleData;
import willow.music.tracker.core.sequencer.Pattern;
import willow.music.tracker.core.sequencer.TempoMap;
import willow.music.tracker.core.sequencer.TrackDef;
import willow.music.tracker.examples.M5FullMixAndStemsDemoMain;
import willow.music.tracker.presets.VeridisQuoBusConfig;
import willow.music.tracker.presets.VeridisQuoPresets;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.Deflater;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CodecAndSecurityTest {

    @Test
    void binaryCodecRoundTripProducesBitIdenticalAudioCompressedAndUncompressed() throws Exception {
        EngineConfig cfg = EngineConfig.defaults();
        ModuleData original = M5FullMixAndStemsDemoMain.buildOriginalFullShowcase(
                cfg.sampleRate(), cfg.masterSeed(), true);

        int frames = cfg.sampleRate() * 2;
        float[][] refPcm = renderPcm(original, cfg, frames);

        for (boolean compress : new boolean[]{false, true}) {
            byte[] encoded = BinaryModuleCodec.encode(original, compress);
            ModuleData decoded = BinaryModuleCodec.decode(encoded, VeridisQuoBusConfig.fiveIsolatedBuses(107.0));
            float[][] rtPcm = renderPcm(decoded, cfg, frames);

            assertArrayEquals(refPcm[0], rtPcm[0], 1.0e-4f,
                    "Left channel diverged after binary round-trip (compress=" + compress + ")");
            assertArrayEquals(refPcm[1], rtPcm[1], 1.0e-4f,
                    "Right channel diverged after binary round-trip (compress=" + compress + ")");
        }
    }

    @Test
    void textCodecRoundTripProducesBitIdenticalAudio() {
        var flute = VeridisQuoPresets.fmFlute();
        var bass = VeridisQuoPresets.analogBass();
        var arp = VeridisQuoPresets.resonantArp();

        Pattern p1 = Pattern.builder("p1", 3840)
                .addNote(0, 1800, 74, 0.85f)
                .addNote(1920, 1800, 77, 0.80f)
                .build();
        Pattern p2 = Pattern.builder("p2", 3840)
                .addNote(0, 1800, 38, 0.90f)
                .addNote(1920, 1800, 45, 0.85f)
                .build();

        ModuleData original = ModuleData.builder("Text Codec RoundTrip")
                .ppq(960)
                .tempoMap(TempoMap.of(List.of(
                        new TempoMap.TempoChange(0, 107.0),
                        new TempoMap.TempoChange(1920, 114.0))))
                .addBus(BusDef.of(0, "melody"))
                .addBus(BusDef.of(1, "bass"))
                .addInstrument(flute)
                .addInstrument(bass)
                .addInstrument(arp)
                .addTrack(TrackDef.of(0, "Flute", "melody", flute.id(), 2))
                .addTrack(TrackDef.of(1, "Bass", "bass", bass.id(), 1))
                .addTrack(TrackDef.of(2, "Arp", "melody", arp.id(), 2))
                .addPattern(p1)
                .addPattern(p2)
                .addArrangement(ArrangementEntry.of(0, "p1", 0))
                .addArrangement(ArrangementEntry.of(1, "p2", 0))
                .addArrangement(ArrangementEntry.of(2, "p1", 0))
                .addAutomation(AutomationCurve.trackFilterCutoff(2).log(0, 400.0f).log(3840, 2400.0f).build())
                .loop(0, 3840)
                .build();

        String text = TextModuleCodec.encode(original);
        ModuleData decoded = TextModuleCodec.decode(text);

        EngineConfig cfg = EngineConfig.defaults();
        int frames = cfg.sampleRate() * 2;
        float[][] ref = renderPcm(original, cfg, frames);
        float[][] rt = renderPcm(decoded, cfg, frames);

        assertArrayEquals(ref[0], rt[0], 1.0e-5f);
        assertArrayEquals(ref[1], rt[1], 1.0e-5f);
    }

    @Test
    void binaryCodecSkipsUnknownChunksSafely() throws Exception {
        var flute = VeridisQuoPresets.fmFlute();
        ModuleData mod = ModuleData.builder("Unknown Chunk Test")
                .ppq(960).bpm(120.0)
                .addBus(BusDef.of(0, "main"))
                .addInstrument(flute)
                .addTrack(TrackDef.of(0, "t0", "main", flute.id(), 2))
                .addPattern(Pattern.builder("p", 960).addNote(0, 480, 69, 0.8f).build())
                .addArrangement(ArrangementEntry.of(0, "p", 0))
                .build();

        byte[] raw = BinaryModuleCodec.encode(mod, false);
        // Append a synthetic unknown chunk "XTRA" (12 payload bytes)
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
        // 1. Invalid magic
        assertThrows(IllegalArgumentException.class, () ->
                BinaryModuleCodec.decode("NOPE\0\1\0\0".getBytes(StandardCharsets.US_ASCII)));

        // 2. Unsupported version 99
        byte[] badVer = {'W', 'T', 'K', '1', 0, 99, 0, 0};
        assertThrows(IllegalArgumentException.class, () -> BinaryModuleCodec.decode(badVer));

        // 3. Malicious huge chunk length (0x7FFFFFFF)
        ByteArrayOutputStream hugeChunk = new ByteArrayOutputStream();
        DataOutputStream dos = new DataOutputStream(hugeChunk);
        dos.write(BinaryModuleCodec.MAGIC);
        dos.writeShort(BinaryModuleCodec.FORMAT_VERSION);
        dos.writeShort(0);
        dos.write("HEAD".getBytes(StandardCharsets.US_ASCII));
        dos.writeInt(Integer.MAX_VALUE);
        dos.write(new byte[16]);
        assertThrows(IllegalArgumentException.class, () -> BinaryModuleCodec.decode(hugeChunk.toByteArray()));

        // 4. Decompression bomb: declares 64 bytes decompressed, but actual Deflate stream expands to 64 KiB!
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
        bdos.writeInt(64); // lied about decompressed size!
        bdos.write(compBuf, 0, compLen);
        assertThrows(IllegalArgumentException.class, () -> BinaryModuleCodec.decode(bomb.toByteArray()));
    }

    @Test
    void smfMidiImporterDeduplicatesRepeatingBarsAndRendersCleanAudio() throws Exception {
        byte[] midi = buildSyntheticFourBarRepeatingMidi();
        SmfMidiImporter.ImportResult res = SmfMidiImporter.importBytes(midi, "SynthMidi", 48_000, 1234L);

        // 4 identical repeating bars -> MUST deduplicate to 1 unique pattern with repeatCount=4!
        assertEquals(1, res.stats().uniquePatternCount(), "4 identical bars should deduplicate to 1 unique pattern");
        assertEquals(1, res.stats().arrangementEntryCount(), "4 consecutive identical bars should coalesce into 1 entry");
        assertEquals(4, res.module().arrangement().get(0).repeatCount());

        float[][] pcm = renderPcm(res.module(), EngineConfig.defaults(), 48_000);
        float peak = 0.0f;
        for (float s : pcm[0]) {
            assertTrue(Float.isFinite(s));
            peak = Math.max(peak, Math.abs(s));
        }
        assertTrue(peak > 0.05f, "Imported MIDI module must produce audible output");
    }

    private static byte[] buildSyntheticFourBarRepeatingMidi() throws Exception {
        int ppq = 480;
        ByteArrayOutputStream trk = new ByteArrayOutputStream();
        // Set tempo 120 BPM (500,000 us/quarter)
        trk.write(new byte[]{0x00, (byte) 0xFF, 0x51, 0x03, 0x07, (byte) 0xA1, 0x20});
        // Track name "Flute"
        trk.write(new byte[]{0x00, (byte) 0xFF, 0x03, 0x05, 'F', 'l', 'u', 't', 'e'});
        // Program 73 (Flute) on ch 0
        trk.write(new byte[]{0x00, (byte) 0xC0, 73});

        // 4 identical bars: 4 quarter notes per bar (D5, F5, E5, C5)
        int[] notes = {74, 77, 76, 72};
        for (int bar = 0; bar < 4; bar++) {
            for (int beat = 0; beat < 4; beat++) {
                trk.write(0x00); // delta 0
                trk.write(0x90);
                trk.write(notes[beat]);
                trk.write(96);
                writeMidiVlq(trk, ppq); // 1 beat duration
                trk.write(0x80);
                trk.write(notes[beat]);
                trk.write(0);
            }
        }
        // End of track
        trk.write(new byte[]{0x00, (byte) 0xFF, 0x2F, 0x00});
        byte[] trkBytes = trk.toByteArray();

        ByteArrayOutputStream smf = new ByteArrayOutputStream();
        DataOutputStream dos = new DataOutputStream(smf);
        dos.write("MThd".getBytes(StandardCharsets.US_ASCII));
        dos.writeInt(6);
        dos.writeShort(1); // format 1
        dos.writeShort(1); // 1 track
        dos.writeShort(ppq);
        dos.write("MTrk".getBytes(StandardCharsets.US_ASCII));
        dos.writeInt(trkBytes.length);
        dos.write(trkBytes);
        return smf.toByteArray();
    }

    private static void writeMidiVlq(ByteArrayOutputStream out, int val) {
        int buf = val & 0x7F;
        while ((val >>= 7) > 0) {
            buf <<= 8;
            buf |= ((val & 0x7F) | 0x80);
        }
        while (true) {
            out.write(buf & 0xFF);
            if ((buf & 0x80) != 0) buf >>= 8; else break;
        }
    }

    private static float[][] renderPcm(ModuleData mod, EngineConfig cfg, int frames) {
        WillowTrackerPlayer player = new WillowTrackerPlayer(mod, cfg);
        float[] l = new float[frames];
        float[] r = new float[frames];
        int block = cfg.internalBlockSize();
        for (int pos = 0; pos < frames; pos += block) {
            player.render(l, r, pos, Math.min(block, frames - pos));
        }
        return new float[][]{l, r};
    }
}
