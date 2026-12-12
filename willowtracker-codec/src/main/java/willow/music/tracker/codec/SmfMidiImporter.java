package willow.music.tracker.codec;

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
import willow.music.tracker.core.instrument.SamplerPatchDef;
import willow.music.tracker.core.instrument.SubtractivePatchDef;
import willow.music.tracker.core.instrument.VoiceMode;
import willow.music.tracker.core.instrument.Waveform;
import willow.music.tracker.core.sequencer.ArrangementEntry;
import willow.music.tracker.core.sequencer.BusDef;
import willow.music.tracker.core.sequencer.ModuleData;
import willow.music.tracker.core.sequencer.NoteEvent;
import willow.music.tracker.core.sequencer.Pattern;
import willow.music.tracker.core.sequencer.TempoMap;
import willow.music.tracker.core.sequencer.TrackDef;
import willow.music.tracker.model.ModelDefaults;
import willow.music.tracker.model.ProceduralAssetSpec;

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
 * automatic bar-aligned Pattern deduplication and neutral built-in 5-bus starter instruments.
 * Independent of any song-specific presets or runtime DSP classes.
 */
public final class SmfMidiImporter {

    public static final String BUS_MELODY = "melody";
    public static final String BUS_HARMONY = "harmony";
    public static final String BUS_BASS = "bass";
    public static final String BUS_MODULATION = "modulation";
    public static final String BUS_RHYTHM = "rhythm";

    private static final int TARGET_PPQ = ModelDefaults.DEFAULT_PPQ; // 960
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

        // Build WillowTracker module with neutral 5-bus mixer and original starter instruments
        ModuleData.Builder mb = ModuleData.builder(title.isBlank() ? "Imported MIDI" : title)
                .ppq(TARGET_PPQ)
                .tempoMap(tempoMap);

        for (BusDef bus : neutralFiveBuses(initialBpm)) {
            mb.addBus(bus);
        }

        ProceduralAssetSpec kickSpec = ProceduralAssetSpec.kick("gm_kick_pcm", seed, 140.0, 50.0, 20.0, 210.0);
        ProceduralAssetSpec snareSpec = ProceduralAssetSpec.snare("gm_snare_pcm", seed);
        ProceduralAssetSpec chSpec = ProceduralAssetSpec.closedHat("gm_ch_pcm", seed);
        ProceduralAssetSpec ohSpec = ProceduralAssetSpec.openHat("gm_oh_pcm", seed);
        mb.addProceduralAsset(kickSpec).addProceduralAsset(snareSpec)
                .addProceduralAsset(chSpec).addProceduralAsset(ohSpec);

        InstrumentDef fluteInst = defaultLeadInstrument();
        InstrumentDef pipesInst = defaultHarmonyInstrument();
        InstrumentDef bassInst = defaultBassInstrument();
        InstrumentDef arpInst = defaultArpInstrument();
        InstrumentDef padInst = defaultPadInstrument();
        InstrumentDef kickInst = InstrumentDef.builder("gm_kick").name("Kick")
                .samplerPatch(SamplerPatchDef.proceduralOneShot(kickSpec.id(), AdsrParams.of(0.0f, 420.0f, 1.0f, 20.0f)))
                .gain(1.1f).voiceMode(VoiceMode.MONO).build();
        InstrumentDef snareInst = InstrumentDef.builder("gm_snare").name("Snare")
                .samplerPatch(SamplerPatchDef.proceduralOneShot(snareSpec.id(), AdsrParams.of(0.0f, 300.0f, 1.0f, 20.0f)))
                .gain(0.82f).voiceMode(VoiceMode.POLY).build();
        InstrumentDef chInst = InstrumentDef.builder("gm_closed_hat").name("Closed Hat")
                .samplerPatch(SamplerPatchDef.proceduralOneShot(chSpec.id(), AdsrParams.of(0.0f, 120.0f, 1.0f, 10.0f)))
                .gain(0.45f).chokeGroup(1).voiceMode(VoiceMode.POLY).build();
        InstrumentDef ohInst = InstrumentDef.builder("gm_open_hat").name("Open Hat")
                .samplerPatch(SamplerPatchDef.proceduralOneShot(ohSpec.id(), AdsrParams.of(0.0f, 460.0f, 1.0f, 20.0f)))
                .gain(0.58f).chokeGroup(1).voiceMode(VoiceMode.POLY).build();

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
            case FM_FLUTE -> new TrackDef(index, "Lead", BUS_MELODY, flute.id(), 0.90f, 0.05f, 4);
            case FM_PIPES -> new TrackDef(index, "Harmony", BUS_HARMONY, pipes.id(), 0.84f, -0.08f, 8);
            case ANALOG_BASS -> new TrackDef(index, "Bass", BUS_BASS, bass.id(), 0.88f, 0.0f, 2);
            case RESONANT_ARP -> new TrackDef(index, "Arp", BUS_MODULATION, arp.id(), 0.72f, 0.16f, 4);
            case PHASER_PAD -> new TrackDef(index, "Pad", BUS_MODULATION, pad.id(), 0.60f, -0.14f, 8);
            case KICK -> new TrackDef(index, "Kick", BUS_RHYTHM, kick.id(), 0.95f, 0.0f, 2);
            case SNARE -> new TrackDef(index, "Snare", BUS_RHYTHM, snare.id(), 0.80f, 0.0f, 2);
            case CLOSED_HAT -> new TrackDef(index, "Closed Hat", BUS_RHYTHM, ch.id(), 0.62f, -0.18f, 2);
            case OPEN_HAT -> new TrackDef(index, "Open Hat", BUS_RHYTHM, oh.id(), 0.64f, -0.18f, 2);
        };
    }

    private static List<BusDef> neutralFiveBuses(double bpm) {
        return List.of(
                BusDef.withEffects(0, BUS_MELODY, 1.0f, List.of(
                        new EffectSpec(EffectSpec.Kind.HPF, 120.0),
                        new EffectSpec(EffectSpec.Kind.CHORUS, 0.25, 15.0, 2.0, 0.20, 0.25),
                        new EffectSpec(EffectSpec.Kind.REVERB, 2.2, 0.30, 0.22))),
                BusDef.withEffects(1, BUS_HARMONY, 1.0f, List.of(
                        new EffectSpec(EffectSpec.Kind.HPF, 60.0),
                        new EffectSpec(EffectSpec.Kind.REVERB, 2.6, 0.32, 0.26))),
                BusDef.withEffects(2, BUS_BASS, 1.0f, List.of(
                        new EffectSpec(EffectSpec.Kind.SATURATION, 1.25, 0.20, 1),
                        new EffectSpec(EffectSpec.Kind.LPF, 1600.0))),
                BusDef.withEffects(3, BUS_MODULATION, 1.0f, List.of(
                        new EffectSpec(EffectSpec.Kind.PHASER, 6, 0.20, 260.0, 3000.0, 0.35, 0.35, 0.16),
                        new EffectSpec(EffectSpec.Kind.BPM_DELAY, bpm, 0.5, 0.75, 0.25, 5500.0, 0.15, 1))),
                BusDef.withEffects(4, BUS_RHYTHM, 1.0f, List.of(
                        new EffectSpec(EffectSpec.Kind.LPF, 10000.0)))
        );
    }

    private static InstrumentDef defaultLeadInstrument() {
        MultiStageEnvelopeParams env = new MultiStageEnvelopeParams(
                0.0f, new float[]{12, 160, 100, 180}, new float[]{1.0f, 0.78f, 0.72f, 0.0f},
                new boolean[]{false, true, true, true});
        FmPatchDef fm = FmPatchDef.builder()
                .algorithmHint(5)
                .operator(0, FmOperatorDef.builder().enabled(true).ratio(1.0).outputLevel(0.88f).envelope(env).build())
                .operator(1, FmOperatorDef.builder().enabled(true).ratio(2.0).outputLevel(0.45f).envelope(env).build())
                .connect(1, 0, 1.1f).carrier(0, 1.0f)
                .vibrato(new LfoParams(4.8f, 0.05f, 0.0f, 180.0f))
                .build();
        return InstrumentDef.builder("gm_lead").name("FM Lead").fmPatch(fm).gain(0.76f).voiceMode(VoiceMode.POLY).build();
    }

    private static InstrumentDef defaultHarmonyInstrument() {
        MultiStageEnvelopeParams env = new MultiStageEnvelopeParams(
                0.0f, new float[]{20, 220, 120, 260}, new float[]{1.0f, 0.80f, 0.75f, 0.0f},
                new boolean[]{false, true, true, true});
        FmPatchDef fm = FmPatchDef.builder()
                .algorithmHint(5)
                .operator(0, FmOperatorDef.builder().enabled(true).ratio(1.0).outputLevel(0.82f).envelope(env).build())
                .operator(1, FmOperatorDef.builder().enabled(true).ratio(3.0).outputLevel(0.35f).envelope(env).build())
                .connect(1, 0, 0.85f).carrier(0, 1.0f)
                .build();
        return InstrumentDef.builder("gm_harmony").name("FM Chords").fmPatch(fm).gain(0.66f).voiceMode(VoiceMode.POLY).build();
    }

    private static InstrumentDef defaultBassInstrument() {
        SubtractivePatchDef sub = SubtractivePatchDef.builder()
                .osc(0, SubtractivePatchDef.OscSlot.of(Waveform.SAW, 0.65f, 0.5f, 0, 0.0f))
                .osc(1, SubtractivePatchDef.OscSlot.of(Waveform.PULSE, 0.45f, 0.4f, -1, 4.0f))
                .ampEnvelope(AdsrParams.of(4, 150, 0.70f, 90))
                .filter(FilterDef.of(FilterMode.LPF24, 900.0f, 1.4f, AdsrParams.of(5, 180, 0.25f, 90), 1.6f, 0.25f))
                .drive(1.2f)
                .build();
        return InstrumentDef.builder("gm_bass").name("Analog Bass").subtractivePatch(sub).gain(0.74f).voiceMode(VoiceMode.MONO).portamentoMs(20.0f).build();
    }

    private static InstrumentDef defaultArpInstrument() {
        SubtractivePatchDef sub = SubtractivePatchDef.builder()
                .osc(0, SubtractivePatchDef.OscSlot.of(Waveform.SAW, 0.60f, 0.5f, 0, -4.0f))
                .osc(1, SubtractivePatchDef.OscSlot.of(Waveform.PULSE, 0.50f, 0.35f, 0, 4.0f))
                .ampEnvelope(AdsrParams.of(3, 95, 0.15f, 60))
                .filter(FilterDef.of(FilterMode.LPF12, 1200.0f, 1.8f, AdsrParams.of(2, 120, 0.15f, 60), 1.5f, 0.3f))
                .build();
        return InstrumentDef.builder("gm_arp").name("Resonant Arp").subtractivePatch(sub).gain(0.68f).voiceMode(VoiceMode.POLY).build();
    }

    private static InstrumentDef defaultPadInstrument() {
        SubtractivePatchDef sub = SubtractivePatchDef.builder()
                .osc(0, SubtractivePatchDef.OscSlot.of(Waveform.SAW, 0.50f, 0.5f, 0, -7.0f))
                .osc(1, SubtractivePatchDef.OscSlot.of(Waveform.SAW, 0.50f, 0.5f, 0, 7.0f))
                .ampEnvelope(AdsrParams.of(120, 300, 0.82f, 380))
                .filter(FilterDef.of(FilterMode.LPF12, 1800.0f, 1.1f))
                .build();
        return InstrumentDef.builder("gm_pad").name("Warm Pad").subtractivePatch(sub).gain(0.60f).voiceMode(VoiceMode.POLY).build();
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
