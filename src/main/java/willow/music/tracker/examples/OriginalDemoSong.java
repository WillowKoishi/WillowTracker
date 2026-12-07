package willow.music.tracker.examples;

import willow.music.tracker.core.instrument.AdsrParams;
import willow.music.tracker.core.instrument.InstrumentDef;
import willow.music.tracker.core.instrument.VoiceMode;
import willow.music.tracker.core.instrument.Waveform;
import willow.music.tracker.core.sequencer.ArrangementEntry;
import willow.music.tracker.core.sequencer.BusDef;
import willow.music.tracker.core.sequencer.ModuleData;
import willow.music.tracker.core.sequencer.Pattern;
import willow.music.tracker.core.sequencer.TempoMap;
import willow.music.tracker.core.sequencer.TrackDef;

/**
 * Original 8-bar multi-track polyphonic composition exercising M1 engine features:
 * 5 interactive buses, single-track polyphonic chords, mono portamento bass,
 * 16th-note arpeggio, procedural pitch-sweep kick, and choked hi-hats.
 */
public final class OriginalDemoSong {

    public static final int PPQ = 960;
    public static final long BEAT = PPQ;
    public static final long BAR = BEAT * 4;
    public static final long EIGHTH = BEAT / 2;
    public static final long SIXTEENTH = BEAT / 4;

    private OriginalDemoSong() {
    }

    public static ModuleData create(boolean loop) {
        // Instruments (original M1 foundation voices)
        InstrumentDef lead = InstrumentDef.builder("lead_pulse")
                .name("Soft Lead Pulse")
                .waveform(Waveform.PULSE)
                .pulseDuty(0.35f)
                .gain(0.42f)
                .ampEnvelope(AdsrParams.of(18.0f, 160.0f, 0.72f, 140.0f))
                .voiceMode(VoiceMode.POLY)
                .build();

        InstrumentDef chords = InstrumentDef.builder("warm_chords")
                .name("Warm Triangle Chords")
                .waveform(Waveform.TRIANGLE)
                .gain(0.30f)
                .ampEnvelope(AdsrParams.of(25.0f, 220.0f, 0.80f, 260.0f))
                .voiceMode(VoiceMode.POLY)
                .build();

        InstrumentDef bass = InstrumentDef.builder("mono_bass")
                .name("Mono Glide Bass")
                .waveform(Waveform.SAW)
                .gain(0.36f)
                .ampEnvelope(AdsrParams.of(6.0f, 150.0f, 0.70f, 90.0f))
                .voiceMode(VoiceMode.MONO)
                .portamentoMs(35.0f)
                .build();

        InstrumentDef arp = InstrumentDef.builder("pulse_arp")
                .name("Crisp Arp")
                .waveform(Waveform.PULSE)
                .pulseDuty(0.50f)
                .gain(0.24f)
                .ampEnvelope(AdsrParams.of(3.0f, 70.0f, 0.05f, 40.0f))
                .voiceMode(VoiceMode.POLY)
                .build();

        InstrumentDef kick = InstrumentDef.builder("proc_kick")
                .name("Procedural Kick")
                .waveform(Waveform.SINE)
                .gain(0.75f)
                .ampEnvelope(AdsrParams.percussive(1.5f, 180.0f))
                .pitchSweep(140.0f, 48.0f, 35.0f)
                .voiceMode(VoiceMode.MONO)
                .build();

        InstrumentDef closedHat = InstrumentDef.builder("closed_hat")
                .name("Closed Noise Hat")
                .waveform(Waveform.NOISE)
                .gain(0.20f)
                .ampEnvelope(AdsrParams.percussive(1.0f, 42.0f))
                .chokeGroup(1)
                .voiceMode(VoiceMode.POLY)
                .build();

        InstrumentDef openHat = InstrumentDef.builder("open_hat")
                .name("Open Noise Hat")
                .waveform(Waveform.NOISE)
                .gain(0.22f)
                .ampEnvelope(AdsrParams.percussive(1.5f, 280.0f))
                .chokeGroup(1)
                .voiceMode(VoiceMode.POLY)
                .build();

        // Reusable 4-bar chord progression pattern in D minor (Dm7 - Bbmaj7 - Gm7 - A7sus4/A7)
        Pattern chordPat = Pattern.builder("pat_chords", BAR * 4)
                // Bar 1: Dm7 (D4, F4, A4, C5)
                .addNote(0, BAR - 60, 62, 0.75f)
                .addNote(0, BAR - 60, 65, 0.72f)
                .addNote(0, BAR - 60, 69, 0.70f)
                .addNote(0, BAR - 60, 72, 0.68f)
                // Bar 2: Bbmaj7 (Bb3, D4, F4, A4)
                .addNote(BAR, BAR - 60, 58, 0.75f)
                .addNote(BAR, BAR - 60, 62, 0.72f)
                .addNote(BAR, BAR - 60, 65, 0.70f)
                .addNote(BAR, BAR - 60, 69, 0.68f)
                // Bar 3: Gm7 (G3, Bb3, D4, F4)
                .addNote(BAR * 2, BAR - 60, 55, 0.75f)
                .addNote(BAR * 2, BAR - 60, 58, 0.72f)
                .addNote(BAR * 2, BAR - 60, 62, 0.70f)
                .addNote(BAR * 2, BAR - 60, 65, 0.68f)
                // Bar 4: A7 (A3, C#4, E4, G4)
                .addNote(BAR * 3, BAR - 60, 57, 0.75f)
                .addNote(BAR * 3, BAR - 60, 61, 0.72f)
                .addNote(BAR * 3, BAR - 60, 64, 0.70f)
                .addNote(BAR * 3, BAR - 60, 67, 0.68f)
                .build();

        // 4-bar original melody
        Pattern melodyPat = Pattern.builder("pat_melody", BAR * 4)
                .addNote(0, BEAT + EIGHTH, 74, 0.85f)             // D5
                .addNote(BEAT + EIGHTH, EIGHTH, 77, 0.80f)       // F5
                .addNote(BEAT * 2, BEAT, 76, 0.82f)              // E5
                .addNote(BEAT * 3, BEAT - 40, 72, 0.78f)         // C5
                .addNote(BAR, BEAT + EIGHTH, 70, 0.85f)          // Bb4
                .addNote(BAR + BEAT + EIGHTH, EIGHTH, 74, 0.80f) // D5
                .addNote(BAR + BEAT * 2, BEAT * 2 - 40, 72, 0.78f)
                .addNote(BAR * 2, BEAT, 67, 0.82f)               // G4
                .addNote(BAR * 2 + BEAT, BEAT, 70, 0.85f)        // Bb4
                .addNote(BAR * 2 + BEAT * 2, BEAT, 74, 0.88f)    // D5
                .addNote(BAR * 2 + BEAT * 3, BEAT - 40, 72, 0.80f)
                .addNote(BAR * 3, BEAT + EIGHTH, 73, 0.86f)      // C#5
                .addNote(BAR * 3 + BEAT + EIGHTH, EIGHTH, 76, 0.84f)
                .addNote(BAR * 3 + BEAT * 2, BEAT * 2 - 60, 74, 0.82f)
                .build();

        // 4-bar mono bass with octave slides
        Pattern bassPat = Pattern.builder("pat_bass", BAR * 4)
                .addNote(0, BEAT * 2 - 40, 38, 0.90f)
                .addNote(BEAT * 2, BEAT, 50, 0.80f)
                .addNote(BEAT * 3, BEAT - 40, 38, 0.85f)
                .addNote(BAR, BEAT * 2 - 40, 34, 0.90f)
                .addNote(BAR + BEAT * 2, BEAT, 46, 0.80f)
                .addNote(BAR + BEAT * 3, BEAT - 40, 34, 0.85f)
                .addNote(BAR * 2, BEAT * 2 - 40, 31, 0.90f)
                .addNote(BAR * 2 + BEAT * 2, BEAT, 43, 0.80f)
                .addNote(BAR * 2 + BEAT * 3, BEAT - 40, 31, 0.85f)
                .addNote(BAR * 3, BEAT * 2 - 40, 33, 0.90f)
                .addNote(BAR * 3 + BEAT * 2, BEAT, 45, 0.80f)
                .addNote(BAR * 3 + BEAT * 3, BEAT - 40, 33, 0.85f)
                .build();

        // 1-bar reusable 16th-note arpeggio pattern
        int[] arpNotes = {62, 65, 69, 72, 69, 65, 62, 57};
        Pattern.Builder arpBuilder = Pattern.builder("pat_arp_1bar", BAR);
        for (int step = 0; step < 16; step++) {
            int note = arpNotes[step % arpNotes.length];
            float vel = (step % 4 == 0) ? 0.78f : 0.56f;
            arpBuilder.addNote(step * SIXTEENTH, SIXTEENTH - 30, note, vel);
        }
        Pattern arpPat = arpBuilder.build();

        // 1-bar reusable kick pattern (four-on-the-floor)
        Pattern.Builder kickBuilder = Pattern.builder("pat_kick_1bar", BAR);
        for (int beat = 0; beat < 4; beat++) {
            kickBuilder.addNote(beat * BEAT, EIGHTH, 36, 0.95f);
        }
        Pattern kickPat = kickBuilder.build();

        // 1-bar closed hat pattern (chokes open hat on beats 2 and 4)
        Pattern.Builder chBuilder = Pattern.builder("pat_ch_1bar", BAR);
        for (int i = 0; i < 8; i++) {
            if (i == 3 || i == 7) {
                continue; // leave space for open hat
            }
            chBuilder.addNote(i * EIGHTH, SIXTEENTH, 42, (i % 2 == 0) ? 0.65f : 0.45f);
        }
        Pattern chPat = chBuilder.build();

        // 1-bar open hat pattern (triggers on offbeat eighths 3 and 7, choked by next closed hat)
        Pattern ohPat = Pattern.builder("pat_oh_1bar", BAR)
                .addNote(3 * EIGHTH, BEAT, 46, 0.65f)
                .addNote(7 * EIGHTH, EIGHTH, 46, 0.65f)
                .build();

        long totalTicks = BAR * 8;
        ModuleData.Builder mod = ModuleData.builder("WillowTracker M1 Original Demo")
                .ppq(PPQ)
                .tempoMap(TempoMap.constant(112.0))
                .addBus(BusDef.of(0, "melody"))
                .addBus(BusDef.of(1, "harmony"))
                .addBus(BusDef.of(2, "bass"))
                .addBus(BusDef.of(3, "modulation"))
                .addBus(BusDef.of(4, "rhythm"))
                .addInstrument(lead)
                .addInstrument(chords)
                .addInstrument(bass)
                .addInstrument(arp)
                .addInstrument(kick)
                .addInstrument(closedHat)
                .addInstrument(openHat)
                .addTrack(new TrackDef(0, "Melody Lead", "melody", lead.id(), 0.90f, 0.08f, 4))
                .addTrack(new TrackDef(1, "Harmony Chords", "harmony", chords.id(), 0.85f, -0.15f, 8))
                .addTrack(new TrackDef(2, "Mono Bass", "bass", bass.id(), 0.95f, 0.0f, 1))
                .addTrack(new TrackDef(3, "Arp", "modulation", arp.id(), 0.75f, 0.25f, 4))
                .addTrack(new TrackDef(4, "Kick", "rhythm", kick.id(), 1.0f, 0.0f, 1))
                .addTrack(new TrackDef(5, "Closed Hat", "rhythm", closedHat.id(), 0.70f, -0.20f, 2))
                .addTrack(new TrackDef(6, "Open Hat", "rhythm", openHat.id(), 0.70f, -0.20f, 2))
                .addPattern(chordPat)
                .addPattern(melodyPat)
                .addPattern(bassPat)
                .addPattern(arpPat)
                .addPattern(kickPat)
                .addPattern(chPat)
                .addPattern(ohPat)
                // Arrangement: 8 bars, reusing patterns by reference
                .addArrangement(ArrangementEntry.repeat(1, chordPat.id(), 0, 2))
                .addArrangement(ArrangementEntry.repeat(2, bassPat.id(), 0, 2))
                .addArrangement(ArrangementEntry.repeat(3, arpPat.id(), 0, 8))
                .addArrangement(ArrangementEntry.repeat(4, kickPat.id(), 0, 8))
                .addArrangement(ArrangementEntry.repeat(5, chPat.id(), 0, 8))
                .addArrangement(ArrangementEntry.repeat(6, ohPat.id(), 0, 8))
                .addArrangement(ArrangementEntry.of(0, melodyPat.id(), BAR * 4))
                .lengthTicks(totalTicks);

        if (loop) {
            mod.loop(0L, totalTicks);
        }
        return mod.build();
    }
}
