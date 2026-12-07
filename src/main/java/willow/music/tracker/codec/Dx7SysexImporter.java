package willow.music.tracker.codec;

import willow.music.tracker.core.instrument.FmOperatorDef;
import willow.music.tracker.core.instrument.FmPatchDef;
import willow.music.tracker.core.instrument.InstrumentDef;
import willow.music.tracker.core.instrument.LfoParams;
import willow.music.tracker.core.instrument.MultiStageEnvelopeParams;
import willow.music.tracker.core.instrument.VoiceMode;
import willow.music.tracker.core.synth.Dx7Algorithms;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Yamaha DX7 SysEx (.syx) importer supporting both 1-voice VCED (163 bytes)
 * and 32-voice packed VMEM cartridge banks (4104 bytes).
 *
 * <p>Validates SysEx framing, Yamaha manufacturer ID (0x43), format/length headers,
 * 7-bit data bounds, and two's-complement checksum. Maps DX7 4-stage Rate/Level envelopes
 * directly to {@link MultiStageEnvelopeParams} (never collapsing them into ADSR).
 *
 * <p>Note: Imported presets provide a musical approximation on WillowTracker's floating-point
 * 6-OP PM engine and are not claimed as bit-exact Yamaha YM21280/DAC hardware emulation.
 */
public final class Dx7SysexImporter {

    public static final int VCED_TOTAL_BYTES = 163;
    public static final int VCED_DATA_BYTES = 155;
    public static final int VMEM_TOTAL_BYTES = 4104;
    public static final int VMEM_DATA_BYTES = 4096;
    public static final int VMEM_VOICE_COUNT = 32;
    public static final int VMEM_PACKED_VOICE_BYTES = 128;

    private Dx7SysexImporter() {
    }

    /**
     * Imports either a single VCED (163 bytes) or a 32-voice VMEM bank (4104 bytes).
     */
    public static List<InstrumentDef> importSysex(byte[] sysex, String idPrefix) {
        if (sysex == null) {
            throw new IllegalArgumentException("SysEx byte array must not be null");
        }
        String prefix = (idPrefix == null || idPrefix.isBlank()) ? "dx7" : idPrefix.trim();
        if (sysex.length == VCED_TOTAL_BYTES) {
            return List.of(importSingleVoiceVced(sysex, prefix + "_01"));
        }
        if (sysex.length == VMEM_TOTAL_BYTES) {
            return importBankVmem(sysex, prefix);
        }
        throw new IllegalArgumentException(
                "Unsupported DX7 SysEx length: " + sysex.length
                        + " (expected " + VCED_TOTAL_BYTES + " for VCED or " + VMEM_TOTAL_BYTES + " for VMEM)");
    }

    public static InstrumentDef importSingleVoiceVced(byte[] sysex, String instrumentId) {
        if (sysex == null || sysex.length != VCED_TOTAL_BYTES) {
            throw new IllegalArgumentException("Expected " + VCED_TOTAL_BYTES + " bytes for DX7 VCED");
        }
        validateHeaderAndChecksum(sysex, 0x00, 0x01, 0x1B, VCED_DATA_BYTES);
        int[] vced = new int[VCED_DATA_BYTES];
        for (int i = 0; i < VCED_DATA_BYTES; i++) {
            vced[i] = sysex[6 + i] & 0x7F;
        }
        return buildInstrumentFromVced(vced, instrumentId);
    }

    public static List<InstrumentDef> importBankVmem(byte[] sysex, String idPrefix) {
        if (sysex == null || sysex.length != VMEM_TOTAL_BYTES) {
            throw new IllegalArgumentException("Expected " + VMEM_TOTAL_BYTES + " bytes for DX7 VMEM bank");
        }
        validateHeaderAndChecksum(sysex, 0x09, 0x20, 0x00, VMEM_DATA_BYTES);

        List<InstrumentDef> result = new ArrayList<>(VMEM_VOICE_COUNT);
        for (int v = 0; v < VMEM_VOICE_COUNT; v++) {
            int offset = 6 + v * VMEM_PACKED_VOICE_BYTES;
            int[] vced = unpackVmemVoiceToVced(sysex, offset);
            String id = String.format("%s_%02d", idPrefix, v + 1);
            result.add(buildInstrumentFromVced(vced, id));
        }
        return List.copyOf(result);
    }

    /**
     * Computes standard Yamaha DX7 7-bit two's-complement checksum over {@code data[offset..offset+length)}.
     */
    public static byte computeChecksum(byte[] data, int offset, int length) {
        int sum = 0;
        for (int i = 0; i < length; i++) {
            sum += (data[offset + i] & 0x7F);
        }
        return (byte) ((-sum) & 0x7F);
    }

    private static void validateHeaderAndChecksum(
            byte[] sysex, int expectedFormat, int expectedLenMsb, int expectedLenLsb, int payloadBytes) {
        if ((sysex[0] & 0xFF) != 0xF0) {
            throw new IllegalArgumentException("Missing SysEx start byte 0xF0");
        }
        if ((sysex[sysex.length - 1] & 0xFF) != 0xF7) {
            throw new IllegalArgumentException("Missing SysEx end byte 0xF7");
        }
        if ((sysex[1] & 0xFF) != 0x43) {
            throw new IllegalArgumentException("Not a Yamaha SysEx message (expected 0x43, got 0x"
                    + Integer.toHexString(sysex[1] & 0xFF) + ")");
        }
        if ((sysex[2] & 0xF0) != 0x00) {
            throw new IllegalArgumentException("Unsupported Yamaha SysEx sub-status byte: 0x"
                    + Integer.toHexString(sysex[2] & 0xFF));
        }
        if ((sysex[3] & 0xFF) != expectedFormat) {
            throw new IllegalArgumentException("Unexpected DX7 SysEx format byte: 0x"
                    + Integer.toHexString(sysex[3] & 0xFF));
        }
        if ((sysex[4] & 0xFF) != expectedLenMsb || (sysex[5] & 0xFF) != expectedLenLsb) {
            throw new IllegalArgumentException("Unexpected DX7 byte count header");
        }
        for (int i = 6; i < 6 + payloadBytes; i++) {
            if ((sysex[i] & 0x80) != 0) {
                throw new IllegalArgumentException("Invalid 8-bit payload byte at offset " + i);
            }
        }
        byte expectedChecksum = computeChecksum(sysex, 6, payloadBytes);
        byte actualChecksum = sysex[6 + payloadBytes];
        if (actualChecksum != expectedChecksum) {
            throw new IllegalArgumentException(
                    "DX7 SysEx checksum mismatch: expected 0x" + Integer.toHexString(expectedChecksum & 0xFF)
                            + " got 0x" + Integer.toHexString(actualChecksum & 0xFF));
        }
    }

    private static int[] unpackVmemVoiceToVced(byte[] sysex, int base) {
        int[] vced = new int[VCED_DATA_BYTES];
        // Unpack 6 operators (stored OP6..OP1, 17 packed bytes -> 21 VCED bytes each)
        for (int op = 0; op < 6; op++) {
            int p = base + op * 17;
            int d = op * 21;
            for (int i = 0; i < 11; i++) {
                vced[d + i] = sysex[p + i] & 0x7F; // R1..R4, L1..L4, BP, LD, RD
            }
            int curves = sysex[p + 11] & 0x7F;
            vced[d + 11] = curves & 0x03;        // LC
            vced[d + 12] = (curves >>> 2) & 0x03; // RC

            int rsDet = sysex[p + 12] & 0x7F;
            vced[d + 13] = rsDet & 0x07;          // RS
            vced[d + 20] = (rsDet >>> 3) & 0x0F;  // DET (0..14)

            int amsKvs = sysex[p + 13] & 0x7F;
            vced[d + 14] = amsKvs & 0x03;         // AMS
            vced[d + 15] = (amsKvs >>> 2) & 0x07; // KVS

            vced[d + 16] = sysex[p + 14] & 0x7F;  // OL

            int modeFc = sysex[p + 15] & 0x7F;
            vced[d + 17] = modeFc & 0x01;         // OSC MODE
            vced[d + 18] = (modeFc >>> 1) & 0x1F; // FREQ COARSE

            vced[d + 19] = sysex[p + 16] & 0x7F;  // FREQ FINE
        }

        // Unpack global parameters (packed bytes 102..127 -> VCED bytes 126..154)
        for (int i = 0; i < 8; i++) {
            vced[126 + i] = sysex[base + 102 + i] & 0x7F; // Pitch EG
        }
        vced[134] = sysex[base + 110] & 0x1F;             // Algorithm (0..31)
        int fbOks = sysex[base + 111] & 0x7F;
        vced[135] = fbOks & 0x07;                         // Feedback (0..7)
        vced[136] = (fbOks >>> 3) & 0x01;                 // OSC Key Sync
        vced[137] = sysex[base + 112] & 0x7F;             // LFO Speed
        vced[138] = sysex[base + 113] & 0x7F;             // LFO Delay
        vced[139] = sysex[base + 114] & 0x7F;             // LFO PMD
        vced[140] = sysex[base + 115] & 0x7F;             // LFO AMD
        int lfoFlags = sysex[base + 116] & 0x7F;
        vced[141] = lfoFlags & 0x01;                      // LFO Sync
        vced[142] = (lfoFlags >>> 1) & 0x07;              // LFO Wave
        vced[143] = (lfoFlags >>> 4) & 0x07;              // Pitch Mod Sensitivity
        vced[144] = sysex[base + 117] & 0x7F;             // Transpose
        for (int i = 0; i < 10; i++) {
            vced[145 + i] = sysex[base + 118 + i] & 0x7F; // Voice Name ASCII
        }
        return vced;
    }

    private static InstrumentDef buildInstrumentFromVced(int[] vced, String instrumentId) {
        int algorithm1Based = clamp(vced[134], 0, 31) + 1;
        int feedback = clamp(vced[135], 0, 7);
        int lfoSpeed = clamp(vced[137], 0, 99);
        int lfoDelay = clamp(vced[138], 0, 99);
        int lfoPmd = clamp(vced[139], 0, 99);
        int pms = clamp(vced[143], 0, 7);
        int transpose = clamp(vced[144], 0, 48);

        byte[] nameBytes = new byte[10];
        for (int i = 0; i < 10; i++) {
            int ch = vced[145 + i];
            nameBytes[i] = (byte) ((ch >= 32 && ch <= 126) ? ch : ' ');
        }
        String rawName = new String(nameBytes, StandardCharsets.US_ASCII).trim();
        String name = rawName.isEmpty() ? instrumentId : rawName;

        Dx7Algorithms.Routing routing = Dx7Algorithms.get(algorithm1Based);
        boolean[] isCarrier = new boolean[6];
        for (int c : routing.carriers()) {
            isCarrier[c] = true;
        }

        FmOperatorDef[] ops = new FmOperatorDef[6];
        // DX7 stores OP6 at block 0 down to OP1 at block 5.
        for (int memSlot = 0; memSlot < 6; memSlot++) {
            int opIdx = 5 - memSlot; // 5=OP6 .. 0=OP1
            int d = memSlot * 21;

            int r1 = clamp(vced[d], 0, 99);
            int r2 = clamp(vced[d + 1], 0, 99);
            int r3 = clamp(vced[d + 2], 0, 99);
            int r4 = clamp(vced[d + 3], 0, 99);

            float l1 = dx7LevelToLinear(clamp(vced[d + 4], 0, 99));
            float l2 = dx7LevelToLinear(clamp(vced[d + 5], 0, 99));
            float l3 = dx7LevelToLinear(clamp(vced[d + 6], 0, 99));
            float l4 = dx7LevelToLinear(clamp(vced[d + 7], 0, 99));

            float t1 = dx7RateToTimeMs(r1, Math.abs(l1 - l4));
            float t2 = dx7RateToTimeMs(r2, Math.abs(l2 - l1));
            float t3 = dx7RateToTimeMs(r3, Math.abs(l3 - l2));
            float t4 = dx7RateToTimeMs(r4, Math.max(0.25f, Math.abs(l4 - l3)));

            MultiStageEnvelopeParams eg = MultiStageEnvelopeParams.dx7Stages(
                    t1, l1, t2, l2, t3, l3, t4, l4);

            int bp = clamp(vced[d + 8], 0, 99);
            int ld = clamp(vced[d + 9], 0, 99);
            int rd = clamp(vced[d + 10], 0, 99);
            int lc = clamp(vced[d + 11], 0, 3);
            int rc = clamp(vced[d + 12], 0, 3);
            int rs = clamp(vced[d + 13], 0, 7);
            int kvs = clamp(vced[d + 15], 0, 7);
            int ol = clamp(vced[d + 16], 0, 99);
            int oscMode = clamp(vced[d + 17], 0, 1);
            int fc = clamp(vced[d + 18], 0, 31);
            int ff = clamp(vced[d + 19], 0, 99);
            int det = clamp(vced[d + 20], 0, 14) - 7; // -7..+7

            float outLevel = dx7OutputLevel(ol, isCarrier[opIdx]);
            int breakMidi = clamp(21 + bp, 0, 127);
            float leftSlope = ((lc == 0 || lc == 1) ? -1.0f : 1.0f) * (ld / 99.0f) * 12.0f;
            float rightSlope = ((rc == 0 || rc == 1) ? -1.0f : 1.0f) * (rd / 99.0f) * 12.0f;

            FmOperatorDef.Builder ob = FmOperatorDef.builder()
                    .enabled(ol > 0)
                    .outputLevel(outLevel)
                    .envelope(eg)
                    .detuneCents(det * 2.0f)
                    .velocitySensitivity(kvs / 7.0f)
                    .keyRateScaling(rs / 7.0f)
                    .keyLevelScaling(breakMidi, leftSlope, rightSlope);

            if (oscMode == 0) {
                double coarse = (fc == 0) ? 0.5 : (double) fc;
                double ratio = coarse * (1.0 + ff / 100.0);
                ob.ratio(Math.max(0.01, Math.min(64.0, ratio)));
            } else {
                double baseHz = Math.pow(10.0, fc & 0x03);
                double fixedHz = baseHz * Math.pow(10.0, ff / 100.0);
                ob.fixedHz(Math.max(0.5, Math.min(20_000.0, fixedHz)));
            }
            ops[opIdx] = ob.build();
        }

        float fbRad = dx7FeedbackToRad(feedback);
        LfoParams vibrato = LfoParams.OFF;
        if (lfoPmd > 0 && pms > 0) {
            float rateHz = (float) (0.2 + (lfoSpeed / 99.0) * 12.0);
            float depthCents = (float) ((lfoPmd / 99.0) * (pms / 7.0) * 45.0);
            float delayMs = lfoDelay * 12.0f;
            vibrato = LfoParams.vibrato(rateHz, depthCents, delayMs, 100.0f);
        }

        FmPatchDef patch = Dx7Algorithms.buildPatch(algorithm1Based, ops, fbRad, vibrato);
        int semitoneTranspose = transpose - 24;
        int octaveShift = clamp(Math.round(semitoneTranspose / 12.0f), -4, 4);

        return InstrumentDef.builder(instrumentId)
                .name(name)
                .fmPatch(patch)
                .gain(0.85f)
                .octaveShift(octaveShift)
                .voiceMode(VoiceMode.POLY)
                .build();
    }

    private static float dx7LevelToLinear(int level) {
        if (level <= 0) {
            return 0.0f;
        }
        return (float) Math.pow(10.0, ((level - 99) * 0.75) / 20.0);
    }

    private static float dx7RateToTimeMs(int rate, float deltaLevel) {
        double baseMs = 2.0 * Math.pow(12_000.0, (99 - rate) / 99.0);
        double scaled = baseMs * Math.max(0.15, deltaLevel);
        return (float) Math.max(1.0, Math.min(30_000.0, scaled));
    }

    private static float dx7OutputLevel(int ol, boolean carrier) {
        if (ol <= 0) {
            return 0.0f;
        }
        double norm = Math.pow(10.0, ((ol - 99) * 0.75) / 20.0);
        return carrier ? (float) norm : (float) (norm * 5.5);
    }

    private static float dx7FeedbackToRad(int fb) {
        if (fb <= 0) {
            return 0.0f;
        }
        return Math.min(2.2f, 0.05f * (1 << (fb - 1)));
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }
}
