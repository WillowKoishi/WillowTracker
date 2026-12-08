package willow.music.tracker.codec;

import willow.music.tracker.core.automation.AutomationCurve;
import willow.music.tracker.core.dsp.TptSvfFilter;
import willow.music.tracker.core.dsp.EffectSpec;
import willow.music.tracker.core.instrument.AdsrParams;
import willow.music.tracker.core.instrument.Fc14Patch;
import willow.music.tracker.core.instrument.FilterDef;
import willow.music.tracker.core.instrument.FmOperatorDef;
import willow.music.tracker.core.instrument.FmPatchDef;
import willow.music.tracker.core.instrument.InstrumentDef;
import willow.music.tracker.core.instrument.LfoParams;
import willow.music.tracker.core.instrument.MultiStageEnvelopeParams;
import willow.music.tracker.core.instrument.SampleData;
import willow.music.tracker.core.instrument.SamplerPatchDef;
import willow.music.tracker.core.instrument.SubtractivePatchDef;
import willow.music.tracker.core.instrument.SynthType;
import willow.music.tracker.core.instrument.VoiceMode;
import willow.music.tracker.core.instrument.Waveform;
import willow.music.tracker.core.sequencer.ArrangementEntry;
import willow.music.tracker.core.sequencer.BusDef;
import willow.music.tracker.core.sequencer.ModuleData;
import willow.music.tracker.core.sequencer.NoteEvent;
import willow.music.tracker.core.sequencer.Pattern;
import willow.music.tracker.core.sequencer.TempoMap;
import willow.music.tracker.core.sequencer.TrackDef;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.ByteArrayInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/**
 * Versioned big-endian binary container codec (.wtk) with chunk framing
 * ({@code HEAD}, {@code BUSS}, {@code SAMP}, {@code INST}, {@code PATT}, {@code ARRG}, {@code AUTO}),
 * unknown-chunk skipping, delta-tick varint sparse event encoding, optional JDK Deflate compression,
 * and strict anti-bomb / bounds validation (ADR-006).
 */
public final class BinaryModuleCodec {

    public static final byte[] MAGIC = {'W', 'T', 'K', '1'};
    public static final int FORMAT_VERSION = 5; // FC14 banks and per-note pitch commands.
    public static final int FLAG_DEFLATE = 0x0001;

    // Hard security limits against malformed inputs & decompression bombs
    public static final int MAX_COMPRESSED_BYTES = 16 * 1024 * 1024;
    public static final int MAX_DECOMPRESSED_BYTES = 32 * 1024 * 1024;
    public static final int MAX_CHUNKS = 4096;
    public static final int MAX_STRING_BYTES = 4096;
    public static final int MAX_BUSES = 64;
    public static final int MAX_TRACKS = 256;
    public static final int MAX_INSTRUMENTS = 1024;
    public static final int MAX_SAMPLES = 512;
    public static final int MAX_SAMPLE_FRAMES = 48_000 * 60; // 60s max per embedded sample
    public static final int MAX_PATTERNS = 65_536;
    public static final int MAX_EVENTS_PER_PATTERN = 200_000;
    public static final int MAX_ARRANGEMENT_ENTRIES = 200_000;
    public static final int MAX_AUTOMATIONS = 1024;
    public static final int MAX_POINTS_PER_AUTOMATION = 100_000;

    private BinaryModuleCodec() {
    }

    public static byte[] encode(ModuleData module, boolean compress) throws IOException {
        ByteArrayOutputStream bodyOut = new ByteArrayOutputStream(4096);
        DataOutputStream body = new DataOutputStream(bodyOut);

        // Collect unique embedded samples referenced by SAMPLER instruments
        Map<String, SampleData> sampleMap = new LinkedHashMap<>();
        List<String> sampleIds = new ArrayList<>();
        for (InstrumentDef inst : module.instruments().values()) {
            if (inst.synthType() == SynthType.SAMPLER) {
                SampleData s = inst.samplerPatch().sample();
                if (!sampleMap.containsKey(s.id())) {
                    sampleMap.put(s.id(), s);
                    sampleIds.add(s.id());
                }
            }
        }

        // Index pattern IDs and instrument IDs for compact integer references
        List<String> instIds = new ArrayList<>(module.instruments().keySet());
        Map<String, Integer> instIndex = new LinkedHashMap<>();
        for (int i = 0; i < instIds.size(); i++) {
            instIndex.put(instIds.get(i), i);
        }
        List<String> patternIds = new ArrayList<>(module.patterns().keySet());
        Map<String, Integer> patternIndex = new LinkedHashMap<>();
        for (int i = 0; i < patternIds.size(); i++) {
            patternIndex.put(patternIds.get(i), i);
        }

        writeChunk(body, "HEAD", encodeHead(module));
        writeChunk(body, "BUSS", encodeBusesAndTracks(module, instIndex));
        writeChunk(body, "BFX1", encodeBusEffects(module.buses()));
        if (!sampleIds.isEmpty()) {
            writeChunk(body, "SAMP", encodeSamples(sampleMap, sampleIds));
        }
        Map<Fc14Patch.Bank, Integer> fc14Banks = new LinkedHashMap<>();
        for (String id : instIds) {
            Fc14Patch patch = module.instruments().get(id).fc14Patch();
            if (patch != null) fc14Banks.computeIfAbsent(patch.bank(), bank -> fc14Banks.size());
        }
        if (!fc14Banks.isEmpty()) writeChunk(body, "FC14", encodeFc14Banks(fc14Banks));
        writeChunk(body, "INST", encodeInstruments(module, instIds, fc14Banks));
        writeChunk(body, "PATT", encodePatterns(module, patternIds));
        writeChunk(body, "ARRG", encodeArrangement(module, patternIndex));
        if (!module.automations().isEmpty()) {
            writeChunk(body, "AUTO", encodeAutomations(module));
        }
        body.flush();
        byte[] rawBody = bodyOut.toByteArray();

        ByteArrayOutputStream fileOut = new ByteArrayOutputStream(rawBody.length + 16);
        DataOutputStream out = new DataOutputStream(fileOut);
        out.write(MAGIC);
        out.writeShort(FORMAT_VERSION);
        out.writeShort(compress ? FLAG_DEFLATE : 0);
        if (compress) {
            byte[] compressed = deflate(rawBody);
            out.writeInt(rawBody.length);
            out.write(compressed);
        } else {
            out.write(rawBody);
        }
        out.flush();
        return fileOut.toByteArray();
    }

    public static ModuleData decode(byte[] bytes) throws IOException {
        return decode(bytes, null);
    }

    /**
     * Decodes a binary {@code .wtk} module, optionally attaching pre-configured bus DSP chains
     * (by bus name) from {@code busEffectTemplate} so isolated runtime DSP chains are restored cleanly.
     */
    public static ModuleData decode(byte[] bytes, List<BusDef> busEffectTemplate) throws IOException {
        if (bytes == null || bytes.length < 8) {
            throw new IllegalArgumentException("Input too short to be a valid WTK file");
        }
        if (bytes.length > MAX_COMPRESSED_BYTES) {
            throw new IllegalArgumentException("Input exceeds maximum allowed size: " + bytes.length);
        }
        for (int i = 0; i < 4; i++) {
            if (bytes[i] != MAGIC[i]) {
                throw new IllegalArgumentException("Invalid WTK magic header");
            }
        }
        DataInputStream headerIn = new DataInputStream(new ByteArrayInputStream(bytes, 4, bytes.length - 4));
        int version = headerIn.readUnsignedShort();
        if (version < 1 || version > FORMAT_VERSION) {
            throw new IllegalArgumentException("Unsupported WTK format version: " + version);
        }
        int flags = headerIn.readUnsignedShort();
        boolean compressed = (flags & FLAG_DEFLATE) != 0;

        byte[] bodyBytes;
        if (compressed) {
            int expectedSize = headerIn.readInt();
            if (expectedSize < 0 || expectedSize > MAX_DECOMPRESSED_BYTES) {
                throw new IllegalArgumentException("Invalid or oversized declared decompressed size: " + expectedSize);
            }
            bodyBytes = inflateSafe(bytes, 12, bytes.length - 12, expectedSize);
        } else {
            bodyBytes = new byte[bytes.length - 8];
            System.arraycopy(bytes, 8, bodyBytes, 0, bodyBytes.length);
        }

        // Parse chunks in a single pass, storing raw chunk slices by FourCC (skipping unknown chunks safely!)
        Map<String, byte[]> chunks = new LinkedHashMap<>();
        int pos = 0;
        int chunkCount = 0;
        while (pos < bodyBytes.length) {
            if (++chunkCount > MAX_CHUNKS) {
                throw new IllegalArgumentException("Too many chunks in WTK file");
            }
            if (pos + 8 > bodyBytes.length) {
                throw new IllegalArgumentException("Truncated chunk header at byte " + pos);
            }
            String fourCC = new String(bodyBytes, pos, 4, StandardCharsets.US_ASCII);
            int chunkLen = ((bodyBytes[pos + 4] & 0xFF) << 24)
                    | ((bodyBytes[pos + 5] & 0xFF) << 16)
                    | ((bodyBytes[pos + 6] & 0xFF) << 8)
                    | (bodyBytes[pos + 7] & 0xFF);
            pos += 8;
            if (chunkLen < 0 || pos + (long) chunkLen > bodyBytes.length) {
                throw new IllegalArgumentException("Invalid chunk length " + chunkLen + " for chunk " + fourCC);
            }
            // Known chunks are captured; unknown chunks are skipped safely!
            if (isKnownChunk(fourCC)) {
                byte[] slice = new byte[chunkLen];
                System.arraycopy(bodyBytes, pos, slice, 0, chunkLen);
                chunks.put(fourCC, slice);
            }
            pos += chunkLen;
        }

        byte[] headBytes = requireChunk(chunks, "HEAD");
        byte[] bussBytes = requireChunk(chunks, "BUSS");
        byte[] instBytes = requireChunk(chunks, "INST");
        byte[] pattBytes = requireChunk(chunks, "PATT");
        byte[] arrgBytes = requireChunk(chunks, "ARRG");

        HeadData head = decodeHead(headBytes);
        Map<String, SampleData> samples = chunks.containsKey("SAMP")
                ? decodeSamples(chunks.get("SAMP"))
                : Map.of();
        List<Fc14Patch.Bank> fc14Banks = version >= 5 && chunks.containsKey("FC14")
                ? decodeFc14Banks(chunks.get("FC14")) : List.of();
        List<InstrumentDef> instruments = decodeInstruments(instBytes, samples, fc14Banks);
        BussTrackData bt = decodeBusesAndTracks(bussBytes, instruments, busEffectTemplate);
        if (chunks.containsKey("BFX1")) bt = new BussTrackData(decodeBusEffects(chunks.get("BFX1"),bt.buses),bt.tracks);
        List<Pattern> patterns = decodePatterns(pattBytes, version);
        List<ArrangementEntry> arrangement = decodeArrangement(arrgBytes, patterns, bt.tracks.size());
        List<AutomationCurve> automations = chunks.containsKey("AUTO")
                ? decodeAutomations(chunks.get("AUTO"))
                : List.of();

        ModuleData.Builder mb = ModuleData.builder(head.title)
                .ppq(head.ppq)
                .tempoMap(head.tempoMap)
                .lengthTicks(head.lengthTicks);
        if (head.loopEnabled) {
            mb.loop(head.loopStartTick, head.loopEndTick).resetOnLoop(head.resetOnLoop);
        }
        for (BusDef bus : bt.buses) mb.addBus(bus);
        for (InstrumentDef inst : instruments) mb.addInstrument(inst);
        for (TrackDef track : bt.tracks) mb.addTrack(track);
        for (Pattern pat : patterns) mb.addPattern(pat);
        for (ArrangementEntry e : arrangement) mb.addArrangement(e);
        for (AutomationCurve c : automations) mb.addAutomation(c);
        return mb.build();
    }

    private static boolean isKnownChunk(String id) {
        return switch (id) {
            case "HEAD", "BUSS", "BFX1", "SAMP", "INST", "PATT", "ARRG", "AUTO", "FC14" -> true;
            default -> false;
        };
    }

    private static byte[] requireChunk(Map<String, byte[]> chunks, String id) {
        byte[] data = chunks.get(id);
        if (data == null) {
            throw new IllegalArgumentException("Missing required WTK chunk: " + id);
        }
        return data;
    }

    private static void writeChunk(DataOutputStream out, String fourCC, byte[] payload) throws IOException {
        byte[] tag = fourCC.getBytes(StandardCharsets.US_ASCII);
        if (tag.length != 4) {
            throw new IllegalArgumentException("Chunk ID must be 4 ASCII chars: " + fourCC);
        }
        out.write(tag);
        out.writeInt(payload.length);
        out.write(payload);
    }

    // ---- HEAD ----

    private record HeadData(
            String title, int ppq, long lengthTicks,
            boolean loopEnabled, long loopStartTick, long loopEndTick, TempoMap tempoMap, boolean resetOnLoop) {
    }

    private static byte[] encodeHead(ModuleData m) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream(128);
        DataOutputStream out = new DataOutputStream(baos);
        writeString(out, m.title());
        writeVarLong(out, m.ppq());
        writeVarLong(out, m.lengthTicks());
        out.writeBoolean(m.loopEnabled());
        writeVarLong(out, m.loopStartTick());
        writeVarLong(out, m.loopEndTick());

        List<TempoMap.TempoChange> changes = m.tempoMap().changes();
        writeVarLong(out, changes.size());
        long prevTick = 0L;
        for (TempoMap.TempoChange tc : changes) {
            writeVarLong(out, tc.tick() - prevTick);
            prevTick = tc.tick();
            out.writeDouble(tc.bpm());
        }
        out.writeBoolean(m.resetOnLoop());
        return baos.toByteArray();
    }

    private static HeadData decodeHead(byte[] data) throws IOException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(data));
        String title = readString(in);
        int ppq = (int) readVarLongBounded(in, 24, 3840, "ppq");
        long lengthTicks = readVarLongBounded(in, 1, Long.MAX_VALUE / 4, "lengthTicks");
        boolean loopEnabled = in.readBoolean();
        long loopStart = readVarLongBounded(in, 0, Long.MAX_VALUE / 4, "loopStartTick");
        long loopEnd = readVarLongBounded(in, 0, Long.MAX_VALUE / 4, "loopEndTick");

        int tempoCount = (int) readVarLongBounded(in, 1, 65_536, "tempoCount");
        List<TempoMap.TempoChange> changes = new ArrayList<>(tempoCount);
        long tick = 0L;
        for (int i = 0; i < tempoCount; i++) {
            tick += readVarLongBounded(in, 0, Long.MAX_VALUE / 4, "tempoDeltaTick");
            double bpm = in.readDouble();
            changes.add(new TempoMap.TempoChange(tick, bpm));
        }
        boolean resetOnLoop=in.available()>0 && in.readBoolean();
        return new HeadData(title, ppq, lengthTicks, loopEnabled, loopStart, loopEnd, TempoMap.of(changes),resetOnLoop);
    }

    // ---- BUSS (Buses + Tracks) ----

    private static byte[] encodeBusEffects(List<BusDef> buses) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        writeVarLong(out,buses.size());
        for (BusDef bus : buses) {
            bus.requireSerializableEffects();
            if (bus.effectSpecs().size() > 32) throw new IllegalArgumentException("Too many bus effects");
            writeVarLong(out,bus.effectSpecs().size());
            for (EffectSpec effect : bus.effectSpecs()) {
                writeString(out,effect.kind().name());
                writeVarLong(out,effect.parameterCount());
                for (int i=0;i<effect.parameterCount();i++) out.writeDouble(effect.parameter(i));
            }
        }
        return bytes.toByteArray();
    }

    private static List<BusDef> decodeBusEffects(byte[] bytes, List<BusDef> buses) throws IOException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes));
        int count = (int) readVarLongBounded(in,1,MAX_BUSES,"effect bus count");
        if (count != buses.size()) throw new IllegalArgumentException("BFX1 bus count mismatch");
        List<BusDef> result = new ArrayList<>(count);
        for (BusDef bus : buses) {
            int effects = (int) readVarLongBounded(in,0,32,"effect count");
            List<EffectSpec> specs = new ArrayList<>(effects);
            for (int e=0;e<effects;e++) {
                EffectSpec.Kind kind = EffectSpec.Kind.valueOf(readString(in));
                int n = (int) readVarLongBounded(in,1,8,"effect parameter count");
                if (n != kind.parameterCount()) throw new IllegalArgumentException("Effect parameter count mismatch");
                double[] values = new double[n];
                for (int i=0;i<n;i++) values[i] = in.readDouble();
                specs.add(new EffectSpec(kind,values));
            }
            result.add(BusDef.withEffects(bus.index(),bus.name(),bus.initialGain(),specs));
        }
        if (in.available() != 0) throw new IllegalArgumentException("Trailing BFX1 bytes");
        return result;
    }

    private record BussTrackData(List<BusDef> buses, List<TrackDef> tracks) {
    }

    private static byte[] encodeBusesAndTracks(ModuleData m, Map<String, Integer> instIndex) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream(256);
        DataOutputStream out = new DataOutputStream(baos);

        List<BusDef> buses = m.buses();
        Map<String, Integer> busIndex = new LinkedHashMap<>();
        writeVarLong(out, buses.size());
        for (BusDef bus : buses) {
            busIndex.put(bus.name(), bus.index());
            writeString(out, bus.name());
            out.writeFloat(bus.initialGain());
        }

        List<TrackDef> tracks = m.tracks();
        writeVarLong(out, tracks.size());
        for (TrackDef t : tracks) {
            writeString(out, t.name());
            writeVarLong(out, busIndex.get(t.busName()));
            writeVarLong(out, instIndex.get(t.instrumentId()));
            out.writeFloat(t.gain());
            out.writeFloat(t.pan());
            writeVarLong(out, t.polyphonyLimit());
        }
        return baos.toByteArray();
    }

    private static BussTrackData decodeBusesAndTracks(
            byte[] data, List<InstrumentDef> instruments, List<BusDef> template) throws IOException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(data));
        Map<String, BusDef> templateMap = new LinkedHashMap<>();
        if (template != null) {
            for (BusDef b : template) {
                templateMap.put(b.name(), b);
            }
        }

        int busCount = (int) readVarLongBounded(in, 1, MAX_BUSES, "busCount");
        List<BusDef> buses = new ArrayList<>(busCount);
        for (int i = 0; i < busCount; i++) {
            String name = readString(in);
            float initialGain = in.readFloat();
            BusDef tmpl = templateMap.get(name);
            buses.add(tmpl != null ? tmpl.withIndexAndGain(i,initialGain) : BusDef.of(i,name,initialGain));
        }

        int trackCount = (int) readVarLongBounded(in, 1, MAX_TRACKS, "trackCount");
        List<TrackDef> tracks = new ArrayList<>(trackCount);
        for (int i = 0; i < trackCount; i++) {
            String name = readString(in);
            int bIdx = (int) readVarLongBounded(in, 0, busCount - 1, "trackBusIndex");
            int iIdx = (int) readVarLongBounded(in, 0, instruments.size() - 1, "trackInstIndex");
            float gain = in.readFloat();
            float pan = in.readFloat();
            int poly = (int) readVarLongBounded(in, 1, 1024, "trackPolyphony");
            tracks.add(new TrackDef(i, name, buses.get(bIdx).name(), instruments.get(iIdx).id(), gain, pan, poly));
        }
        return new BussTrackData(buses, tracks);
    }

    // ---- SAMP ----

    private static byte[] encodeSamples(Map<String, SampleData> sampleMap, List<String> sampleIds) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream(4096);
        DataOutputStream out = new DataOutputStream(baos);
        writeVarLong(out, sampleIds.size());
        for (String id : sampleIds) {
            SampleData s = sampleMap.get(id);
            writeString(out, s.id());
            out.writeBoolean(s.isStereo());
            writeVarLong(out, s.sampleRate());
            out.writeByte(s.rootMidiNote());
            out.writeBoolean(s.loopEnabled());
            writeVarLong(out, s.loopStartFrame());
            writeVarLong(out, s.loopEndFrame());
            writeVarLong(out, s.frameCount());
            for (int i = 0; i < s.frameCount(); i++) {
                out.writeFloat(s.sampleLeft(i));
            }
            if (s.isStereo()) {
                for (int i = 0; i < s.frameCount(); i++) {
                    out.writeFloat(s.sampleRight(i));
                }
            }
        }
        return baos.toByteArray();
    }

    private static Map<String, SampleData> decodeSamples(byte[] data) throws IOException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(data));
        int count = (int) readVarLongBounded(in, 0, MAX_SAMPLES, "sampleCount");
        Map<String, SampleData> result = new LinkedHashMap<>();
        for (int s = 0; s < count; s++) {
            String id = readString(in);
            boolean stereo = in.readBoolean();
            int sr = (int) readVarLongBounded(in, 8_000, 192_000, "sampleRate");
            int root = in.readUnsignedByte();
            boolean loop = in.readBoolean();
            int loopStart = (int) readVarLongBounded(in, 0, MAX_SAMPLE_FRAMES, "loopStart");
            int loopEnd = (int) readVarLongBounded(in, 0, MAX_SAMPLE_FRAMES, "loopEnd");
            int frames = (int) readVarLongBounded(in, 1, MAX_SAMPLE_FRAMES, "frameCount");
            float[] left = new float[frames];
            for (int i = 0; i < frames; i++) left[i] = in.readFloat();
            SampleData sd;
            if (stereo) {
                float[] right = new float[frames];
                for (int i = 0; i < frames; i++) right[i] = in.readFloat();
                sd = loop
                        ? SampleData.stereoLooped(id, left, right, sr, root, loopStart, loopEnd)
                        : SampleData.stereo(id, left, right, sr, root);
            } else {
                sd = loop
                        ? SampleData.monoLooped(id, left, sr, root, loopStart, loopEnd)
                        : SampleData.mono(id, left, sr, root);
            }
            result.put(id, sd);
        }
        return result;
    }

    // ---- INST ----

    private static byte[] encodeFc14Banks(Map<Fc14Patch.Bank, Integer> banks) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        writeVarLong(out, banks.size());
        for (Fc14Patch.Bank bank : banks.keySet()) {
            writeBlob(out, bank.frequencyScripts());
            writeBlob(out, bank.volumeScripts());
            for (Fc14Patch.Wave wave : bank.waves()) {
                writeBlob(out, wave.pcm());
                writeVarLong(out, wave.loopStart());
                writeVarLong(out, wave.loopLength());
            }
        }
        return bytes.toByteArray();
    }

    private static List<Fc14Patch.Bank> decodeFc14Banks(byte[] data) throws IOException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(data));
        int count = (int) readVarLongBounded(in, 1, MAX_INSTRUMENTS, "FC14 bank count");
        List<Fc14Patch.Bank> banks = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            byte[] frequency = readBlob(in, Fc14Patch.MAX_SCRIPT_BYTES);
            byte[] volume = readBlob(in, Fc14Patch.MAX_SCRIPT_BYTES);
            List<Fc14Patch.Wave> waves = new ArrayList<>(Fc14Patch.WAVE_COUNT);
            for (int w = 0; w < Fc14Patch.WAVE_COUNT; w++) {
                byte[] pcm = readBlob(in, Fc14Patch.MAX_WAVE_BYTES);
                int start = (int) readVarLongBounded(in, 0, Fc14Patch.MAX_WAVE_BYTES, "FC14 loop start");
                int length = (int) readVarLongBounded(in, 0, Fc14Patch.MAX_WAVE_BYTES, "FC14 loop length");
                waves.add(new Fc14Patch.Wave(pcm, start, length));
            }
            banks.add(new Fc14Patch.Bank(frequency, volume, waves));
        }
        if (in.available() != 0) throw new IOException("Unexpected data after FC14 banks");
        return banks;
    }

    private static void writeBlob(DataOutputStream out, byte[] data) throws IOException {
        writeVarLong(out, data.length);
        out.write(data);
    }

    private static byte[] readBlob(DataInputStream in, int limit) throws IOException {
        int length = (int) readVarLongBounded(in, 0, limit, "FC14 blob length");
        byte[] data = new byte[length];
        in.readFully(data);
        return data;
    }

    private static byte[] encodeInstruments(ModuleData m, List<String> instIds,
                                            Map<Fc14Patch.Bank, Integer> fc14Banks) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream(1024);
        DataOutputStream out = new DataOutputStream(baos);
        writeVarLong(out, instIds.size());
        for (String id : instIds) {
            InstrumentDef inst = m.instruments().get(id);
            writeString(out, inst.id());
            writeString(out, inst.name());
            out.writeByte(inst.synthType().ordinal());
            out.writeFloat(inst.gain());
            out.writeFloat(inst.detuneCents());
            out.writeByte(inst.octaveShift());
            out.writeByte(inst.voiceMode().ordinal());
            out.writeFloat(inst.portamentoMs());
            out.writeByte(inst.chokeGroup());

            switch (inst.synthType()) {
                case BASIC -> {
                    out.writeByte(inst.waveform().ordinal());
                    out.writeFloat(inst.pulseDuty());
                    writeAdsr(out, inst.ampEnvelope());
                    out.writeBoolean(inst.pitchSweepEnabled());
                    if (inst.pitchSweepEnabled()) {
                        out.writeFloat(inst.pitchSweepStartHz());
                        out.writeFloat(inst.pitchSweepEndHz());
                        out.writeFloat(inst.pitchSweepDecayMs());
                    }
                }
                case FM -> writeFmPatch(out, inst.fmPatch());
                case SUBTRACTIVE -> writeSubtractivePatch(out, inst.subtractivePatch());
                case SAMPLER -> {
                    SamplerPatchDef sp = inst.samplerPatch();
                    writeString(out, sp.sample().id());
                    writeAdsr(out, sp.ampEnvelope());
                    writeFilter(out, sp.filter());
                    out.writeBoolean(sp.ignorePitch());
                }
                case FC14 -> {
                    Fc14Patch patch = inst.fc14Patch();
                    writeVarLong(out, fc14Banks.get(patch.bank()));
                    out.writeByte(patch.instrument());
                }
            }
        }
        return baos.toByteArray();
    }

    private static List<InstrumentDef> decodeInstruments(byte[] data, Map<String, SampleData> samples,
                                                         List<Fc14Patch.Bank> fc14Banks) throws IOException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(data));
        int count = (int) readVarLongBounded(in, 1, MAX_INSTRUMENTS, "instrumentCount");
        SynthType[] synthTypes = SynthType.values();
        VoiceMode[] voiceModes = VoiceMode.values();
        Waveform[] waveforms = Waveform.values();

        List<InstrumentDef> result = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            String id = readString(in);
            String name = readString(in);
            int stOrd = in.readUnsignedByte();
            if (stOrd >= synthTypes.length) {
                throw new IllegalArgumentException("Invalid SynthType ordinal: " + stOrd);
            }
            SynthType synthType = synthTypes[stOrd];
            float gain = in.readFloat();
            float detune = in.readFloat();
            int octave = in.readByte();
            int vmOrd = in.readUnsignedByte();
            if (vmOrd >= voiceModes.length) {
                throw new IllegalArgumentException("Invalid VoiceMode ordinal: " + vmOrd);
            }
            VoiceMode vm = voiceModes[vmOrd];
            float portamento = in.readFloat();
            int choke = in.readUnsignedByte();

            InstrumentDef.Builder b = InstrumentDef.builder(id)
                    .name(name)
                    .gain(gain)
                    .detuneCents(detune)
                    .octaveShift(octave)
                    .voiceMode(vm)
                    .portamentoMs(portamento)
                    .chokeGroup(choke);

            switch (synthType) {
                case BASIC -> {
                    int wfOrd = in.readUnsignedByte();
                    if (wfOrd >= waveforms.length) {
                        throw new IllegalArgumentException("Invalid Waveform ordinal: " + wfOrd);
                    }
                    b.waveform(waveforms[wfOrd])
                            .pulseDuty(in.readFloat())
                            .ampEnvelope(readAdsr(in));
                    if (in.readBoolean()) {
                        b.pitchSweep(in.readFloat(), in.readFloat(), in.readFloat());
                    }
                }
                case FM -> b.fmPatch(readFmPatch(in));
                case SUBTRACTIVE -> b.subtractivePatch(readSubtractivePatch(in, waveforms));
                case SAMPLER -> {
                    String sampleId = readString(in);
                    SampleData sd = samples.get(sampleId);
                    if (sd == null) {
                        throw new IllegalArgumentException("Sampler instrument references unknown sample: " + sampleId);
                    }
                    AdsrParams amp = readAdsr(in);
                    FilterDef filt = readFilter(in);
                    boolean ignorePitch = in.readBoolean();
                    b.samplerPatch(new SamplerPatchDef(sd, amp, filt, ignorePitch));
                }
                case FC14 -> {
                    int bank = (int) readVarLongBounded(in, 0, fc14Banks.size() - 1, "FC14 bank index");
                    b.fc14Patch(new Fc14Patch(fc14Banks.get(bank), in.readUnsignedByte()));
                }
            }
            result.add(b.build());
        }
        return result;
    }

    private static void writeFmPatch(DataOutputStream out, FmPatchDef fm) throws IOException {
        out.writeByte(fm.algorithmHint());
        out.writeByte(fm.feedbackSrcOp());
        out.writeByte(fm.feedbackDstOp());
        out.writeFloat(fm.delayedFeedbackRad());
        writeLfo(out, fm.vibrato());
        out.writeFloat(fm.breathNoiseGain());

        for (int i = 0; i < FmPatchDef.MAX_OPERATORS; i++) {
            FmOperatorDef op = fm.operator(i);
            out.writeBoolean(op.enabled());
            out.writeFloat(fm.carrierGain(i));
            if (op.enabled()) {
                out.writeBoolean(op.fixedFrequency());
                out.writeDouble(op.fixedFrequency() ? op.fixedFrequencyHz() : op.frequencyRatio());
                out.writeFloat(op.detuneCents());
                out.writeFloat(op.outputLevel());
                out.writeFloat(op.velocitySensitivity());
                out.writeFloat(op.keyRateScaling());
                out.writeByte(op.keyLevelBreakMidi());
                out.writeFloat(op.keyLevelLeftDbPerOct());
                out.writeFloat(op.keyLevelRightDbPerOct());
                out.writeFloat(op.feedbackIndexRad());
                writeMultiEnv(out, op.envelope());
            }
        }
        // Sparse modulation matrix edges
        int edgeCount = 0;
        for (int s = 0; s < 6; s++) {
            for (int d = 0; d < 6; d++) {
                if (fm.modDepthRad(s, d) > 0.0f) edgeCount++;
            }
        }
        out.writeByte(edgeCount);
        for (int s = 0; s < 6; s++) {
            for (int d = 0; d < 6; d++) {
                float depth = fm.modDepthRad(s, d);
                if (depth > 0.0f) {
                    out.writeByte((s << 4) | d);
                    out.writeFloat(depth);
                }
            }
        }
    }

    private static FmPatchDef readFmPatch(DataInputStream in) throws IOException {
        FmPatchDef.Builder fb = FmPatchDef.builder();
        fb.algorithmHint(in.readUnsignedByte());
        int fbSrc = in.readByte();
        int fbDst = in.readByte();
        float fbRad = in.readFloat();
        if (fbSrc >= 0 && fbDst >= 0) {
            fb.delayedFeedback(fbSrc, fbDst, fbRad);
        }
        fb.vibrato(readLfo(in));
        fb.breathNoiseGain(in.readFloat());

        for (int i = 0; i < FmPatchDef.MAX_OPERATORS; i++) {
            boolean enabled = in.readBoolean();
            float carrierGain = in.readFloat();
            fb.carrier(i, carrierGain);
            if (enabled) {
                boolean fixed = in.readBoolean();
                double freqVal = in.readDouble();
                FmOperatorDef.Builder ob = FmOperatorDef.builder().enabled(true);
                if (fixed) ob.fixedHz(freqVal); else ob.ratio(freqVal);
                ob.detuneCents(in.readFloat())
                        .outputLevel(in.readFloat())
                        .velocitySensitivity(in.readFloat())
                        .keyRateScaling(in.readFloat())
                        .keyLevelScaling(in.readUnsignedByte(), in.readFloat(), in.readFloat())
                        .feedbackIndexRad(in.readFloat())
                        .envelope(readMultiEnv(in));
                fb.operator(i, ob.build());
            } else {
                fb.operator(i, FmOperatorDef.DISABLED);
            }
        }
        int edgeCount = in.readUnsignedByte();
        if (edgeCount > 36) {
            throw new IllegalArgumentException("Invalid FM edge count: " + edgeCount);
        }
        for (int e = 0; e < edgeCount; e++) {
            int packed = in.readUnsignedByte();
            int s = (packed >>> 4) & 0x0F;
            int d = packed & 0x0F;
            fb.connect(s, d, in.readFloat());
        }
        return fb.build();
    }

    private static void writeSubtractivePatch(DataOutputStream out, SubtractivePatchDef sub) throws IOException {
        for (int i = 0; i < SubtractivePatchDef.MAX_OSCILLATORS; i++) {
            SubtractivePatchDef.OscSlot osc = sub.oscillator(i);
            out.writeBoolean(osc.enabled());
            if (osc.enabled()) {
                out.writeByte(osc.waveform().ordinal());
                out.writeFloat(osc.gain());
                out.writeFloat(osc.pulseDuty());
                out.writeByte(osc.octaveShift());
                out.writeFloat(osc.detuneCents());
            }
        }
        writeAdsr(out, sub.ampEnvelope());
        writeFilter(out, sub.filter());
        out.writeFloat(sub.drive());
        writeLfo(out, sub.vibrato());
    }

    private static SubtractivePatchDef readSubtractivePatch(DataInputStream in, Waveform[] waveforms) throws IOException {
        SubtractivePatchDef.Builder sb = SubtractivePatchDef.builder();
        for (int i = 0; i < SubtractivePatchDef.MAX_OSCILLATORS; i++) {
            if (in.readBoolean()) {
                int wfOrd = in.readUnsignedByte();
                if (wfOrd >= waveforms.length) {
                    throw new IllegalArgumentException("Invalid waveform ordinal: " + wfOrd);
                }
                sb.osc(i, SubtractivePatchDef.OscSlot.of(
                        waveforms[wfOrd], in.readFloat(), in.readFloat(), in.readByte(), in.readFloat()));
            }
        }
        sb.ampEnvelope(readAdsr(in))
                .filter(readFilter(in))
                .drive(in.readFloat())
                .vibrato(readLfo(in));
        return sb.build();
    }

    // ---- PATT (Delta-tick + Varint + Sparse Events) ----

    private static byte[] encodePatterns(ModuleData m, List<String> patternIds) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream(2048);
        DataOutputStream out = new DataOutputStream(baos);
        writeVarLong(out, patternIds.size());
        for (String id : patternIds) {
            Pattern p = m.patterns().get(id);
            writeString(out, p.id());
            writeVarLong(out, p.lengthTicks());
            List<NoteEvent> events = p.events();
            writeVarLong(out, events.size());

            long prevTick = 0L;
            for (NoteEvent ev : events) {
                long delta = ev.tickOffset() - prevTick;
                prevTick = ev.tickOffset();
                writeVarLong(out, delta);

                int flags = (ev.type() == NoteEvent.Type.NOTE_ON ? 1 : 0)
                        | (ev.noteId() > 0 ? 2 : 0)
                        | (ev.microtimingFrames() != 0 ? 4 : 0)
                        | (ev.instrumentId() != null ? 8 : 0)
                        | (!ev.pitchChanges().isEmpty() ? 16 : 0);
                out.writeByte(flags);
                out.writeByte(ev.midiNote());
                if (ev.type() == NoteEvent.Type.NOTE_ON) {
                    // Quantize velocity to 14-bit fixed point [0..16383] for compact exactness
                    int vel14 = Math.max(0, Math.min(16383, Math.round(ev.velocity() * 16383.0f)));
                    out.writeShort(vel14);
                }
                if (ev.noteId() > 0) {
                    writeVarLong(out, ev.noteId());
                }
                if (ev.microtimingFrames() != 0) {
                    out.writeInt(ev.microtimingFrames());
                }
                if (ev.instrumentId() != null) writeString(out, ev.instrumentId());
                if (!ev.pitchChanges().isEmpty()) {
                    writeVarLong(out, ev.pitchChanges().size());
                    for (NoteEvent.PitchChange change : ev.pitchChanges()) {
                        writeVarLong(out, change.tickOffset());
                        out.writeByte(change.semitones());
                        out.writeByte(change.periodSlide());
                    }
                }
            }
        }
        return baos.toByteArray();
    }

    private static List<Pattern> decodePatterns(byte[] data, int version) throws IOException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(data));
        int count = (int) readVarLongBounded(in, 0, MAX_PATTERNS, "patternCount");
        List<Pattern> result = new ArrayList<>(count);
        for (int p = 0; p < count; p++) {
            String id = readString(in);
            long lenTicks = readVarLongBounded(in, 1, Long.MAX_VALUE / 4, "patternLengthTicks");
            int evCount = (int) readVarLongBounded(in, 0, MAX_EVENTS_PER_PATTERN, "patternEventCount");
            Pattern.Builder pb = Pattern.builder(id, lenTicks);
            long tick = 0L;
            for (int e = 0; e < evCount; e++) {
                tick += readVarLongBounded(in, 0, lenTicks, "eventDeltaTick");
                int flags = in.readUnsignedByte();
                if ((flags & ~(version >= 5 ? 31 : 15)) != 0) throw new IOException("Invalid note event flags");
                NoteEvent.Type type = (flags & 1) != 0 ? NoteEvent.Type.NOTE_ON : NoteEvent.Type.NOTE_OFF;
                int midi = in.readUnsignedByte();
                float vel = 0.0f;
                if (type == NoteEvent.Type.NOTE_ON) {
                    int vel14 = in.readUnsignedShort();
                    if (vel14 > 16383) {
                        throw new IllegalArgumentException("Invalid velocity value: " + vel14);
                    }
                    vel = vel14 / 16383.0f;
                }
                int noteId = (flags & 2) != 0 ? (int) readVarLongBounded(in, 0, Integer.MAX_VALUE, "noteId") : 0;
                int micro = (flags & 4) != 0 ? in.readInt() : 0;
                String instrumentId = (flags & 8) != 0 ? readString(in) : null;
                List<NoteEvent.PitchChange> changes = List.of();
                if ((flags & 16) != 0) {
                    int n = (int) readVarLongBounded(in, 1, NoteEvent.MAX_PITCH_CHANGES, "pitch change count");
                    changes = new ArrayList<>(n);
                    for (int c = 0; c < n; c++) {
                        changes.add(new NoteEvent.PitchChange(
                                readVarLongBounded(in, 0, Long.MAX_VALUE / 4, "pitch tick"),
                                in.readByte(), in.readByte()));
                    }
                }
                pb.addEvent(new NoteEvent(tick, type, noteId, midi, vel, micro, instrumentId, changes));
            }
            result.add(pb.build());
        }
        return result;
    }

    // ---- ARRG ----

    private static byte[] encodeArrangement(ModuleData m, Map<String, Integer> patternIndex) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream(512);
        DataOutputStream out = new DataOutputStream(baos);
        List<ArrangementEntry> entries = m.arrangement();
        writeVarLong(out, entries.size());
        for (ArrangementEntry e : entries) {
            writeVarLong(out, e.trackIndex());
            writeVarLong(out, patternIndex.get(e.patternId()));
            writeVarLong(out, e.startTick());
            writeVarLong(out, e.repeatCount());
        }
        return baos.toByteArray();
    }

    private static List<ArrangementEntry> decodeArrangement(
            byte[] data, List<Pattern> patterns, int trackCount) throws IOException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(data));
        int count = (int) readVarLongBounded(in, 0, MAX_ARRANGEMENT_ENTRIES, "arrangementCount");
        List<ArrangementEntry> result = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            int trackIdx = (int) readVarLongBounded(in, 0, trackCount - 1, "arrangementTrackIndex");
            int patIdx = (int) readVarLongBounded(in, 0, patterns.size() - 1, "arrangementPatternIndex");
            long startTick = readVarLongBounded(in, 0, Long.MAX_VALUE / 4, "arrangementStartTick");
            int repeats = (int) readVarLongBounded(in, 1, 10_000, "arrangementRepeatCount");
            result.add(new ArrangementEntry(trackIdx, patterns.get(patIdx).id(), startTick, repeats));
        }
        return result;
    }

    // ---- AUTO ----

    private static byte[] encodeAutomations(ModuleData m) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream(256);
        DataOutputStream out = new DataOutputStream(baos);
        List<AutomationCurve> lanes = m.automations();
        writeVarLong(out, lanes.size());
        for (AutomationCurve lane : lanes) {
            out.writeByte(lane.targetType().ordinal());
            writeVarLong(out, lane.targetIndex());
            List<AutomationCurve.Point> pts = lane.points();
            writeVarLong(out, pts.size());
            long prevTick = 0L;
            for (AutomationCurve.Point pt : pts) {
                writeVarLong(out, pt.tick() - prevTick);
                prevTick = pt.tick();
                out.writeFloat(pt.value());
                out.writeByte(pt.interpolation().ordinal());
            }
        }
        return baos.toByteArray();
    }

    private static List<AutomationCurve> decodeAutomations(byte[] data) throws IOException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(data));
        int count = (int) readVarLongBounded(in, 0, MAX_AUTOMATIONS, "automationCount");
        AutomationCurve.TargetType[] targets = AutomationCurve.TargetType.values();
        AutomationCurve.Interpolation[] modes = AutomationCurve.Interpolation.values();

        List<AutomationCurve> result = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            int ttOrd = in.readUnsignedByte();
            if (ttOrd >= targets.length) throw new IllegalArgumentException("Invalid automation target: " + ttOrd);
            AutomationCurve.TargetType tt = targets[ttOrd];
            int tIdx = (int) readVarLongBounded(in, 0, 255, "automationTargetIndex");
            int ptCount = (int) readVarLongBounded(in, 1, MAX_POINTS_PER_AUTOMATION, "automationPoints");

            AutomationCurve.Builder cb = switch(tt) {
                case TRACK_FILTER_CUTOFF_HZ -> AutomationCurve.trackFilterCutoff(tIdx);
                case TRACK_GAIN -> AutomationCurve.trackGain(tIdx);
                case BUS_GAIN -> AutomationCurve.busGain(tIdx);
                case BUS_WIDTH -> AutomationCurve.busWidth(tIdx);
            };
            long tick = 0L;
            for (int p = 0; p < ptCount; p++) {
                tick += readVarLongBounded(in, 0, Long.MAX_VALUE / 4, "autoDeltaTick");
                float val = in.readFloat();
                int mOrd = in.readUnsignedByte();
                if (mOrd >= modes.length) throw new IllegalArgumentException("Invalid interpolation ordinal: " + mOrd);
                cb.point(tick, val, modes[mOrd]);
            }
            result.add(cb.build());
        }
        return result;
    }

    // ---- Low-level primitive helpers ----

    private static void writeAdsr(DataOutputStream out, AdsrParams a) throws IOException {
        out.writeFloat(a.attackMs());
        out.writeFloat(a.decayMs());
        out.writeFloat(a.sustainLevel());
        out.writeFloat(a.releaseMs());
    }

    private static AdsrParams readAdsr(DataInputStream in) throws IOException {
        return new AdsrParams(in.readFloat(), in.readFloat(), in.readFloat(), in.readFloat());
    }

    private static void writeMultiEnv(DataOutputStream out, MultiStageEnvelopeParams env) throws IOException {
        out.writeFloat(env.initialLevel());
        int expMask = 0;
        for (int i = 0; i < 4; i++) {
            out.writeFloat(env.timeMs(i));
            out.writeFloat(env.level(i));
            if (env.isExponential(i)) expMask |= (1 << i);
        }
        out.writeByte(expMask);
    }

    private static MultiStageEnvelopeParams readMultiEnv(DataInputStream in) throws IOException {
        float init = in.readFloat();
        float[] times = new float[4];
        float[] levels = new float[4];
        for (int i = 0; i < 4; i++) {
            times[i] = in.readFloat();
            levels[i] = in.readFloat();
        }
        int mask = in.readUnsignedByte();
        boolean[] exp = new boolean[4];
        for (int i = 0; i < 4; i++) {
            exp[i] = (mask & (1 << i)) != 0;
        }
        return new MultiStageEnvelopeParams(init, times, levels, exp);
    }

    private static void writeLfo(DataOutputStream out, LfoParams lfo) throws IOException {
        out.writeFloat(lfo.rateHz());
        out.writeFloat(lfo.depthCents());
        out.writeFloat(lfo.delayMs());
        out.writeFloat(lfo.fadeInMs());
    }

    private static LfoParams readLfo(DataInputStream in) throws IOException {
        return new LfoParams(in.readFloat(), in.readFloat(), in.readFloat(), in.readFloat());
    }

    private static void writeFilter(DataOutputStream out, FilterDef f) throws IOException {
        out.writeByte(f.mode().ordinal());
        out.writeFloat(f.cutoffHz());
        out.writeFloat(f.resonanceQ());
        writeAdsr(out, f.envelope());
        out.writeFloat(f.envAmountOctaves());
        out.writeFloat(f.keyTracking());
    }

    private static FilterDef readFilter(DataInputStream in) throws IOException {
        int mOrd = in.readUnsignedByte();
        TptSvfFilter.Mode[] modes = TptSvfFilter.Mode.values();
        if (mOrd >= modes.length) throw new IllegalArgumentException("Invalid filter mode ordinal: " + mOrd);
        return new FilterDef(
                modes[mOrd], in.readFloat(), in.readFloat(), readAdsr(in), in.readFloat(), in.readFloat());
    }

    private static void writeString(DataOutputStream out, String s) throws IOException {
        byte[] utf8 = s.getBytes(StandardCharsets.UTF_8);
        if (utf8.length > MAX_STRING_BYTES) {
            throw new IllegalArgumentException("String exceeds max byte length: " + utf8.length);
        }
        writeVarLong(out, utf8.length);
        out.write(utf8);
    }

    private static String readString(DataInputStream in) throws IOException {
        int len = (int) readVarLongBounded(in, 0, MAX_STRING_BYTES, "stringLen");
        byte[] buf = new byte[len];
        in.readFully(buf);
        return new String(buf, StandardCharsets.UTF_8);
    }

    private static void writeVarLong(DataOutputStream out, long value) throws IOException {
        if (value < 0) {
            throw new IllegalArgumentException("VarLong requires non-negative value: " + value);
        }
        long v = value;
        while ((v & ~0x7FL) != 0L) {
            out.writeByte((int) ((v & 0x7FL) | 0x80L));
            v >>>= 7;
        }
        out.writeByte((int) v);
    }

    private static long readVarLongBounded(DataInputStream in, long min, long max, String field) throws IOException {
        long result = 0L;
        int shift = 0;
        while (shift <= 63) {
            int b = in.read();
            if (b < 0) {
                throw new EOFException("Unexpected EOF while reading varint " + field);
            }
            result |= ((long) (b & 0x7F)) << shift;
            if ((b & 0x80) == 0) {
                if (result < min || result > max) {
                    throw new IllegalArgumentException(
                            field + " out of allowed bounds [" + min + ", " + max + "]: " + result);
                }
                return result;
            }
            shift += 7;
        }
        throw new IllegalArgumentException("Malformed varint for " + field);
    }

    private static byte[] deflate(byte[] input) {
        Deflater deflater = new Deflater(Deflater.BEST_COMPRESSION);
        try {
            deflater.setInput(input);
            deflater.finish();
            ByteArrayOutputStream out = new ByteArrayOutputStream(input.length / 2 + 32);
            byte[] buf = new byte[4096];
            while (!deflater.finished()) {
                int n = deflater.deflate(buf);
                if (n > 0) {
                    out.write(buf, 0, n);
                }
            }
            return out.toByteArray();
        } finally {
            deflater.end();
        }
    }

    private static byte[] inflateSafe(byte[] compressed, int offset, int length, int declaredSize) throws IOException {
        Inflater inflater = new Inflater();
        try {
            inflater.setInput(compressed, offset, length);
            ByteArrayOutputStream out = new ByteArrayOutputStream(Math.min(declaredSize, 65_536));
            byte[] buf = new byte[4096];
            int total = 0;
            while (!inflater.finished()) {
                int n = inflater.inflate(buf);
                if (n == 0) {
                    if (inflater.needsInput() || inflater.needsDictionary()) {
                        throw new IllegalArgumentException("Truncated or corrupt Deflate stream");
                    }
                } else {
                    total += n;
                    if (total > MAX_DECOMPRESSED_BYTES || total > declaredSize) {
                        throw new IllegalArgumentException(
                                "Decompression bomb detected: output exceeded limit (" + total + " > " + declaredSize + ")");
                    }
                    out.write(buf, 0, n);
                }
            }
            if (total != declaredSize) {
                throw new IllegalArgumentException(
                        "Decompressed size mismatch: expected " + declaredSize + " got " + total);
            }
            return out.toByteArray();
        } catch (DataFormatException e) {
            throw new IllegalArgumentException("Corrupt Deflate stream in WTK container", e);
        } finally {
            inflater.end();
        }
    }
}
