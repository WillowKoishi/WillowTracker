package willow.music.tracker.codec;

import willow.music.tracker.api.EngineConfig;
import willow.music.tracker.core.automation.AutomationCurve;
import willow.music.tracker.core.instrument.InstrumentDef;
import willow.music.tracker.core.sequencer.ArrangementEntry;
import willow.music.tracker.core.sequencer.BusDef;
import willow.music.tracker.core.sequencer.ModuleData;
import willow.music.tracker.core.sequencer.NoteEvent;
import willow.music.tracker.core.sequencer.Pattern;
import willow.music.tracker.core.sequencer.TempoMap;
import willow.music.tracker.core.sequencer.TrackDef;
import willow.music.tracker.presets.ProceduralPercussion;
import willow.music.tracker.presets.VeridisQuoBusConfig;
import willow.music.tracker.presets.VeridisQuoPresets;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Zero-dependency Standard MIDI File (SMF Format 0 / Format 1) importer with
 * automatic bar-aligned Pattern deduplication and Veridis Quo 5-bus preset mapping.
 */
public final class SmfMidiImporter {

    private static final int TARGET_PPQ = EngineConfig.DEFAULT_PPQ; // 960
    private static final long BAR_TICKS = TARGET_PPQ * 4L;

    public record ImportStats(
            int sourceMidiBytes,
            int sourcePpq,
            double initialBpm,
            int rawNoteOnCount,
            int uniquePatternCount,
            int deduplicatedEventCount,
            int arrangementEntryCount,
            long totalLengthTicks) {
    }

    public record ImportResult(ModuleData module, ImportStats stats) {
    }

    private record RawNote(long startTick, long endTick, int midiNote, float velocity) {
    }

    private static final class ParsedTrack {
        String name = "";
        int channel = -1;
        int program = -1;
        final List<RawNote> notes = new ArrayList<>();
    }

    private enum Role {
        FM_FLUTE,
        FM_PIPES,
        ANALOG_BASS,
        RESONANT_ARP,
        PHASER_PAD,
        KICK,
        SNARE,
        CLOSED_HAT,
        OPEN_HAT
    }

    private SmfMidiImporter() {
    }

    public static ImportResult importFile(Path midiPath, int sampleRate, long seed) throws IOException {
        byte[] data = Files.readAllBytes(midiPath);
        String title = midiPath.getFileName().toString().replaceFirst("\\.[^.]+$", "");
        return importBytes(data, title, sampleRate, seed);
    }

    public static ImportResult importBytes(byte[] data, String title, int sampleRate, long seed) {
        return importBytes(data, title, sampleRate, seed, 0);
    }

    /** Preserve source MIDI by default; any Arp transposition is an explicit caller choice. */
    public static ImportResult importBytes(byte[] data, String title, int sampleRate, long seed, int arpTransposeSemitones) {
        if (arpTransposeSemitones < -24 || arpTransposeSemitones > 24) throw new IllegalArgumentException("Arp transpose outside +/-24 semitones");
        if (data == null || data.length < 14) {
            throw new IllegalArgumentException("Invalid SMF MIDI file: too short");
        }
        if (data[0] != 'M' || data[1] != 'T' || data[2] != 'h' || data[3] != 'd') {
            throw new IllegalArgumentException("Missing MThd header");
        }
        int headerLen = readInt32(data, 4);
        int format = readUInt16(data, 8);
        int numTracks = readUInt16(data, 10);
        int division = readUInt16(data, 12);
        if (format > 1 || (division & 0x8000) != 0 || division <= 0) {
            throw new IllegalArgumentException("Unsupported SMF format=" + format + " or SMPTE division=" + division);
        }

        List<TempoMap.TempoChange> rawTempos = new ArrayList<>();
        List<ParsedTrack> parsedTracks = new ArrayList<>();
        int pos = 8 + headerLen;

        for (int t = 0; t < numTracks && pos + 8 <= data.length; t++) {
            if (data[pos] != 'M' || data[pos + 1] != 'T' || data[pos + 2] != 'r' || data[pos + 3] != 'k') {
                throw new IllegalArgumentException("Expected MTrk at offset " + pos);
            }
            int trkLen = readInt32(data, pos + 4);
            pos += 8;
            if (trkLen < 0 || pos + trkLen > data.length) {
                throw new IllegalArgumentException("Truncated MTrk chunk at offset " + pos);
            }
            parseSingleTrack(data, pos, pos + trkLen, division, rawTempos, parsedTracks);
            pos += trkLen;
        }

        if (rawTempos.isEmpty()) {
            rawTempos.add(new TempoMap.TempoChange(0L, 107.0));
        } else {
            rawTempos.sort(Comparator.comparingLong(TempoMap.TempoChange::tick));
            if (rawTempos.get(0).tick() > 0L) {
                rawTempos.add(0, new TempoMap.TempoChange(0L, rawTempos.get(0).bpm()));
            }
        }
        TempoMap tempoMap = TempoMap.of(rawTempos);
        double initialBpm = tempoMap.getBpmAtTick(0L);

        // Classify tracks and split drum tracks into Kick / Snare / Closed Hat / Open Hat
        Map<Role, List<RawNote>> roleNotes = new LinkedHashMap<>();
        int rawNoteOnCount = 0;
        boolean hasPipes = false;
        boolean hasFlute = false;

        for (ParsedTrack pt : parsedTracks) {
            if (pt.notes.isEmpty()) continue;
            rawNoteOnCount += pt.notes.size();

            if (pt.channel == 9) {
                for (RawNote n : pt.notes) {
                    Role dr = classifyDrumNote(n.midiNote);
                    roleNotes.computeIfAbsent(dr, k -> new ArrayList<>()).add(n);
                }
                continue;
            }

            Role role = classifyMelodicTrack(pt, hasFlute, hasPipes);
            if (role == Role.FM_FLUTE) hasFlute = true;
            if (role == Role.FM_PIPES) hasPipes = true;

            List<RawNote> notesToAdd = pt.notes;
            // Never infer octave changes from pitch range: MIDI numbers are the source of truth.
            if (role == Role.RESONANT_ARP && arpTransposeSemitones != 0) {
                List<RawNote> shifted = new ArrayList<>(pt.notes.size());
                for (RawNote n : pt.notes) {
                    shifted.add(new RawNote(n.startTick, n.endTick, Math.max(0, Math.min(127, n.midiNote + arpTransposeSemitones)), n.velocity));
                }
                notesToAdd = shifted;
            }
            roleNotes.computeIfAbsent(role, k -> new ArrayList<>()).addAll(notesToAdd);
        }

        if (roleNotes.isEmpty()) {
            throw new IllegalArgumentException("MIDI file contains no note events");
        }

        // Build WillowTracker module with all 5 isolated Veridis Quo buses & presets
        ModuleData.Builder mb = ModuleData.builder(title.isBlank() ? "Imported MIDI" : title)
                .ppq(TARGET_PPQ)
                .tempoMap(tempoMap);

        for (BusDef bus : VeridisQuoBusConfig.fiveIsolatedBuses(initialBpm)) {
            mb.addBus(bus);
        }

        InstrumentDef fluteInst = VeridisQuoPresets.fmFlute();
        InstrumentDef pipesInst = VeridisQuoPresets.fmPipes();
        InstrumentDef bassInst = VeridisQuoPresets.analogBass();
        InstrumentDef arpInst = VeridisQuoPresets.resonantArp();
        InstrumentDef padInst = VeridisQuoPresets.phaserPad();
        InstrumentDef kickInst = ProceduralPercussion.kick(sampleRate, seed);
        InstrumentDef snareInst = ProceduralPercussion.snare(sampleRate, seed);
        InstrumentDef chInst = ProceduralPercussion.closedHat(sampleRate, seed);
        InstrumentDef ohInst = ProceduralPercussion.openHat(sampleRate, seed);

        mb.addInstrument(fluteInst).addInstrument(pipesInst).addInstrument(bassInst)
                .addInstrument(arpInst).addInstrument(padInst)
                .addInstrument(kickInst).addInstrument(snareInst).addInstrument(chInst).addInstrument(ohInst);

        // Deduplicate patterns per track (bar-aligned) and build compact arrangement
        Map<String, Pattern> uniquePatterns = new LinkedHashMap<>();
        Map<String, String> fingerprintToPatternId = new HashMap<>();
        List<ArrangementEntry> arrangement = new ArrayList<>();

        long maxTick = BAR_TICKS;
        int trackIdx = 0;
        int arpTrackIndex = -1;
        long arpFirstTick = Long.MAX_VALUE;
        long arpLastTick = 0L;

        for (Map.Entry<Role, List<RawNote>> entry : roleNotes.entrySet()) {
            Role role = entry.getKey();
            List<RawNote> notes = entry.getValue();
            notes.sort(Comparator.comparingLong(RawNote::startTick).thenComparingInt(RawNote::midiNote));

            for (RawNote n : notes) {
                if (n.endTick > maxTick) maxTick = n.endTick;
            }

            TrackDef trackDef = createTrackDef(trackIdx, role, fluteInst, pipesInst, bassInst,
                    arpInst, padInst, kickInst, snareInst, chInst, ohInst);
            mb.addTrack(trackDef);

            if (role == Role.RESONANT_ARP) {
                arpTrackIndex = trackIdx;
                for (RawNote n : notes) {
                    arpFirstTick = Math.min(arpFirstTick, n.startTick);
                    arpLastTick = Math.max(arpLastTick, n.endTick);
                }
            }

            // Slice track into 1-bar blocks for maximum pattern deduplication!
            long sliceLen = BAR_TICKS;
            int totalBars = (int) ((maxTick + sliceLen - 1) / sliceLen);
            Map<Integer, List<NoteEvent>> barEvents = new HashMap<>();

            for (RawNote n : notes) {
                int startBar = (int) (n.startTick / sliceLen);
                long relStart = n.startTick - startBar * sliceLen;
                // Clip duration cleanly at slice end if note doesn't cross far, or emit explicit NOTE_OFF in endBar
                int endBar = (int) (n.endTick / sliceLen);
                long relEnd = n.endTick - endBar * sliceLen;
                if (endBar > startBar && relEnd == 0L) {
                    endBar--;
                    relEnd = sliceLen;
                }
                barEvents.computeIfAbsent(startBar, k -> new ArrayList<>())
                        .add(NoteEvent.noteOn(relStart, n.midiNote, n.velocity));
                barEvents.computeIfAbsent(endBar, k -> new ArrayList<>())
                        .add(NoteEvent.noteOff(relEnd, n.midiNote));
            }

            // Deduplicate bar patterns & coalesce consecutive identical bars into repeatCount
            String pendingPatId = null;
            long pendingStartTick = 0L;
            int pendingRepeats = 0;

            for (int bar = 0; bar <= totalBars; bar++) {
                List<NoteEvent> evs = barEvents.get(bar);
                if (evs == null || evs.isEmpty()) {
                    if (pendingPatId != null) {
                        arrangement.add(new ArrangementEntry(trackIdx, pendingPatId, pendingStartTick, pendingRepeats));
                        pendingPatId = null;
                    }
                    continue;
                }
                String fp = fingerprint(sliceLen, evs);
                String patId = fingerprintToPatternId.get(fp);
                if (patId == null) {
                    patId = "p_" + uniquePatterns.size();
                    Pattern.Builder pb = Pattern.builder(patId, sliceLen);
                    for (NoteEvent ne : evs) {
                        pb.addEvent(ne);
                    }
                    Pattern built = pb.build();
                    uniquePatterns.put(patId, built);
                    fingerprintToPatternId.put(fp, patId);
                }
                long barStartTick = bar * sliceLen;
                if (patId.equals(pendingPatId)
                        && barStartTick == pendingStartTick + pendingRepeats * sliceLen) {
                    pendingRepeats++;
                } else {
                    if (pendingPatId != null) {
                        arrangement.add(new ArrangementEntry(trackIdx, pendingPatId, pendingStartTick, pendingRepeats));
                    }
                    pendingPatId = patId;
                    pendingStartTick = barStartTick;
                    pendingRepeats = 1;
                }
            }
            if (pendingPatId != null) {
                arrangement.add(new ArrangementEntry(trackIdx, pendingPatId, pendingStartTick, pendingRepeats));
            }
            trackIdx++;
        }

        // Round song length up to whole bar boundary
        long alignedLen = ((maxTick + BAR_TICKS - 1) / BAR_TICKS) * BAR_TICKS;
        for (Pattern p : uniquePatterns.values()) {
            mb.addPattern(p);
        }
        for (ArrangementEntry ae : arrangement) {
            mb.addArrangement(ae);
        }

        // Add subtle musical cross-pattern logarithmic cutoff sweep on Resonant Arp if present
        if (arpTrackIndex >= 0 && arpLastTick > arpFirstTick) {
            long mid = arpFirstTick + (arpLastTick - arpFirstTick) / 2;
            mb.addAutomation(AutomationCurve.trackFilterCutoff(arpTrackIndex)
                    .log(arpFirstTick, 550.0f)
                    .log(mid, 2400.0f)
                    .log(arpLastTick, 950.0f)
                    .build());
        }

        mb.lengthTicks(alignedLen);
        ModuleData module = mb.build();

        int dedupEvents = 0;
        for (Pattern p : uniquePatterns.values()) {
            dedupEvents += p.events().size();
        }
        ImportStats stats = new ImportStats(
                data.length,
                division,
                initialBpm,
                rawNoteOnCount,
                uniquePatterns.size(),
                dedupEvents,
                arrangement.size(),
                alignedLen);

        return new ImportResult(module, stats);
    }

    private static void parseSingleTrack(
            byte[] data,
            int start,
            int end,
            int sourcePpq,
            List<TempoMap.TempoChange> tempos,
            List<ParsedTrack> tracks) {

        int pos = start;
        long srcTick = 0L;
        int runningStatus = 0;
        String trackName = "";
        int[] channelPrograms = new int[16];
        for (int c = 0; c < 16; c++) channelPrograms[c] = -1;

        // Per-channel tracks so Format 0 or multi-channel tracks split cleanly
        Map<Integer, ParsedTrack> chTracks = new LinkedHashMap<>();
        // Open notes: key = (ch << 8) | midiNote -> list of (startTick, velocity)
        Map<Integer, List<long[]>> openNotes = new HashMap<>();

        while (pos < end) {
            long delta = 0L;
            while (pos < end) {
                int b = data[pos++] & 0xFF;
                delta = (delta << 7) | (b & 0x7F);
                if ((b & 0x80) == 0) break;
            }
            srcTick += delta;
            if (pos >= end) break;

            int status = data[pos] & 0xFF;
            if ((status & 0x80) != 0) {
                pos++;
                if (status < 0xF0) {
                    runningStatus = status;
                }
            } else {
                status = runningStatus;
            }

            if (status == 0xFF) {
                if (pos >= end) break;
                int metaType = data[pos++] & 0xFF;
                int mlen = 0;
                while (pos < end) {
                    int b = data[pos++] & 0xFF;
                    mlen = (mlen << 7) | (b & 0x7F);
                    if ((b & 0x80) == 0) break;
                }
                if (pos + mlen > end) break;
                if (metaType == 0x03) {
                    trackName = new String(data, pos, mlen, StandardCharsets.UTF_8).trim();
                } else if (metaType == 0x51 && mlen == 3) {
                    int usPerQuarter = ((data[pos] & 0xFF) << 16)
                            | ((data[pos + 1] & 0xFF) << 8)
                            | (data[pos + 2] & 0xFF);
                    if (usPerQuarter > 0) {
                        double bpm = Math.max(TempoMap.MIN_BPM, Math.min(TempoMap.MAX_BPM, 60_000_000.0 / usPerQuarter));
                        long scaledTick = rescaleTick(srcTick, sourcePpq);
                        tempos.add(new TempoMap.TempoChange(scaledTick, bpm));
                    }
                }
                pos += mlen;
            } else if (status == 0xF0 || status == 0xF7) {
                int slen = 0;
                while (pos < end) {
                    int b = data[pos++] & 0xFF;
                    slen = (slen << 7) | (b & 0x7F);
                    if ((b & 0x80) == 0) break;
                }
                pos += slen;
            } else {
                int cmd = status & 0xF0;
                int ch = status & 0x0F;
                if (cmd == 0xC0 || cmd == 0xD0) {
                    if (pos >= end) break;
                    int d1 = data[pos++] & 0x7F;
                    if (cmd == 0xC0) {
                        channelPrograms[ch] = d1;
                    }
                } else {
                    if (pos + 1 >= end) break;
                    int d1 = data[pos++] & 0x7F;
                    int d2 = data[pos++] & 0x7F;
                    long scaledTick = rescaleTick(srcTick, sourcePpq);
                    int key = (ch << 8) | d1;

                    if (cmd == 0x90 && d2 > 0) {
                        openNotes.computeIfAbsent(key, k -> new ArrayList<>())
                                .add(new long[]{scaledTick, d2});
                    } else if (cmd == 0x80 || (cmd == 0x90 && d2 == 0)) {
                        List<long[]> stack = openNotes.get(key);
                        if (stack != null && !stack.isEmpty()) {
                            long[] started = stack.remove(0);
                            long startT = started[0];
                            long endT = Math.max(startT + 20L, scaledTick);
                            float vel = Math.max(0.05f, Math.min(1.0f, started[1] / 127.0f));
                            ParsedTrack pt = chTracks.computeIfAbsent(ch, c -> {
                                ParsedTrack nt = new ParsedTrack();
                                nt.channel = c;
                                return nt;
                            });
                            pt.notes.add(new RawNote(startT, endT, d1, vel));
                        }
                    }
                }
            }
        }

        // Close any lingering open notes cleanly
        long finalTick = rescaleTick(srcTick, sourcePpq);
        for (Map.Entry<Integer, List<long[]>> e : openNotes.entrySet()) {
            int ch = e.getKey() >>> 8;
            int midi = e.getKey() & 0xFF;
            for (long[] started : e.getValue()) {
                long endT = Math.max(started[0] + 120L, finalTick);
                float vel = Math.max(0.05f, Math.min(1.0f, started[1] / 127.0f));
                ParsedTrack pt = chTracks.computeIfAbsent(ch, c -> {
                    ParsedTrack nt = new ParsedTrack();
                    nt.channel = c;
                    return nt;
                });
                pt.notes.add(new RawNote(started[0], endT, midi, vel));
            }
        }

        for (ParsedTrack pt : chTracks.values()) {
            pt.name = trackName;
            pt.program = channelPrograms[pt.channel];
            tracks.add(pt);
        }
    }

    private static Role classifyDrumNote(int midiNote) {
        return switch (midiNote) {
            case 35, 36, 41 -> Role.KICK;
            case 38, 39, 40 -> Role.SNARE;
            case 46 -> Role.OPEN_HAT;
            case 44 -> Role.OPEN_HAT;
            default -> Role.CLOSED_HAT;
        };
    }

    private static Role classifyMelodicTrack(ParsedTrack pt, boolean hasFlute, boolean hasPipes) {
        String lower = pt.name.toLowerCase();
        int medPitch = medianPitch(pt.notes);
        boolean polyphonic = isPolyphonic(pt.notes);

        if (lower.contains("flute") || pt.program == 73) {
            return Role.FM_FLUTE;
        }
        if (lower.contains("pluck") || pt.program == 39 || pt.program == 84) {
            return Role.RESONANT_ARP;
        }
        if (lower.contains("bass") || (pt.program >= 32 && pt.program <= 38)) {
            return Role.ANALOG_BASS;
        }
        if (lower.contains("saw") || lower.contains("pad") || pt.program == 54 || pt.program == 81 || pt.program == 90) {
            return hasPipes ? Role.PHASER_PAD : Role.FM_PIPES;
        }
        if (lower.contains("piano") || lower.contains("organ") || pt.program == 16 || pt.program == 0) {
            if (!polyphonic && medPitch >= 66 && !hasFlute) {
                return Role.FM_FLUTE;
            }
            return hasPipes ? Role.PHASER_PAD : Role.FM_PIPES;
        }
        // Fallback heuristics by pitch register & polyphony
        if (!polyphonic && medPitch >= 65 && !hasFlute) return Role.FM_FLUTE;
        if (medPitch <= 48 && !polyphonic) return Role.ANALOG_BASS;
        return hasPipes ? Role.PHASER_PAD : Role.FM_PIPES;
    }

    private static TrackDef createTrackDef(
            int index,
            Role role,
            InstrumentDef flute,
            InstrumentDef pipes,
            InstrumentDef bass,
            InstrumentDef arp,
            InstrumentDef pad,
            InstrumentDef kick,
            InstrumentDef snare,
            InstrumentDef ch,
            InstrumentDef oh) {
        return switch (role) {
            case FM_FLUTE -> new TrackDef(index, "FM Flute", VeridisQuoBusConfig.BUS_MELODY, flute.id(), 0.92f, 0.06f, 4);
            case FM_PIPES -> new TrackDef(index, "FM Pipes", VeridisQuoBusConfig.BUS_HARMONY, pipes.id(), 0.85f, -0.08f, 8);
            case ANALOG_BASS -> new TrackDef(index, "Analog Bass", VeridisQuoBusConfig.BUS_BASS, bass.id(), 0.90f, 0.0f, 2);
            case RESONANT_ARP -> new TrackDef(index, "Resonant Arp", VeridisQuoBusConfig.BUS_MODULATION, arp.id(), 0.72f, 0.16f, 4);
            case PHASER_PAD -> new TrackDef(index, "Phaser Pad", VeridisQuoBusConfig.BUS_MODULATION, pad.id(), 0.58f, -0.14f, 8);
            case KICK -> new TrackDef(index, "Kick", VeridisQuoBusConfig.BUS_RHYTHM, kick.id(), 0.95f, 0.0f, 2);
            case SNARE -> new TrackDef(index, "Snare/Clap", VeridisQuoBusConfig.BUS_RHYTHM, snare.id(), 0.80f, 0.0f, 2);
            case CLOSED_HAT -> new TrackDef(index, "Closed Hat", VeridisQuoBusConfig.BUS_RHYTHM, ch.id(), 0.62f, -0.18f, 2);
            case OPEN_HAT -> new TrackDef(index, "Open Hat", VeridisQuoBusConfig.BUS_RHYTHM, oh.id(), 0.64f, -0.18f, 2);
        };
    }

    private static boolean isPolyphonic(List<RawNote> notes) {
        int simultaneous = 0;
        for (int i = 1; i < Math.min(notes.size(), 200); i++) {
            if (Math.abs(notes.get(i).startTick - notes.get(i - 1).startTick) < 30L) {
                simultaneous++;
            }
        }
        return simultaneous >= 3;
    }

    private static int medianPitch(List<RawNote> notes) {
        int[] pitches = new int[notes.size()];
        for (int i = 0; i < notes.size(); i++) pitches[i] = notes.get(i).midiNote;
        java.util.Arrays.sort(pitches);
        return pitches[pitches.length / 2];
    }

    private static String fingerprint(long lengthTicks, List<NoteEvent> events) {
        List<NoteEvent> sorted = new ArrayList<>(events);
        sorted.sort(Comparator.comparingLong(NoteEvent::tickOffset)
                .thenComparingInt(e -> e.type().sortOrder())
                .thenComparingInt(NoteEvent::midiNote));
        StringBuilder sb = new StringBuilder(sorted.size() * 14);
        sb.append(lengthTicks).append(':');
        for (NoteEvent e : sorted) {
            sb.append(e.tickOffset()).append(',')
                    .append(e.type() == NoteEvent.Type.NOTE_ON ? '1' : '0').append(',')
                    .append(e.midiNote()).append(',')
                    .append(Math.round(e.velocity() * 127.0f)).append(';');
        }
        return sb.toString();
    }

    private static long rescaleTick(long srcTick, int srcPpq) {
        return Math.round((srcTick * (double) TARGET_PPQ) / srcPpq);
    }

    private static int readInt32(byte[] d, int off) {
        return ((d[off] & 0xFF) << 24)
                | ((d[off + 1] & 0xFF) << 16)
                | ((d[off + 2] & 0xFF) << 8)
                | (d[off + 3] & 0xFF);
    }

    private static int readUInt16(byte[] d, int off) {
        return ((d[off] & 0xFF) << 8) | (d[off + 1] & 0xFF);
    }
}
