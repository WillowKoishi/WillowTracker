package willow.music.tracker.examples;

import willow.music.tracker.core.automation.AutomationCurve;
import willow.music.tracker.core.sequencer.ArrangementEntry;
import willow.music.tracker.core.sequencer.BusDef;
import willow.music.tracker.core.sequencer.ModuleData;
import willow.music.tracker.core.sequencer.Pattern;
import willow.music.tracker.core.sequencer.TrackDef;
import willow.music.tracker.presets.ProceduralPercussion;
import willow.music.tracker.presets.VeridisQuoBusConfig;
import willow.music.tracker.presets.VeridisQuoPresets;

/**
 * Full 152-bar (107 BPM, D minor, ~5:42) faithful procedural arrangement of Veridis Quo,
 * transcribed bar-by-bar from the reference audio and MIDI analysis and rendered 100% via
 * WillowTracker's pure-Java synthesis & 5-bus DSP engine.
 *
 * <p>Section timeline:
 * <ul>
 *   <li>Bars 0–8   (00:00–00:18): Intro A — Solo DX7 FM Flute + Baroque FM Pipes organ</li>
 *   <li>Bars 8–16  (00:18–00:36): Intro B — Harmonized baroque third/octave organ registration</li>
 *   <li>Bars 16–24 (00:36–00:54): Groove Fade-In — Minimoog Bass & French House Drums swell in</li>
 *   <li>Bars 24–48 (00:54–01:48): Core Groove — Full Bass + 4x4 Kick/Snare + Soft Hats + Baroque Theme</li>
 *   <li>Bars 48–56 (01:48–02:06): Juno-60 Arp Entry — 3-step polyrhythmic 16th-note arp opens warmly</li>
 *   <li>Bars 56–80 (02:06–03:00): Prophet-5 Phaser Pad — Sweeping 8-stage stereo phased string chords</li>
 *   <li>Bars 80–88 (03:00–03:18): Deep Pocket — Lead steps back to spotlight Bass + Arp + Pad groove</li>
 *   <li>Bars 88–112 (03:18–04:11): Climax I — Off-beat Open Hi-Hats (choked) + Wide-Open Arp & Full Theme</li>
 *   <li>Bars 112–120 (04:11–04:29): Airy Breakdown — Kick/Bass drop out, sweeping Pad/Arp tension + Riser</li>
 *   <li>Bars 120–144 (04:29–05:23): Climax II — Euphoric full-arrangement return</li>
 *   <li>Bars 144–152 (05:23–05:42): Smooth Fade-Out across all 5 buses</li>
 * </ul>
 */
public final class VeridisQuoArrangementBuilder {

    public static final int PPQ = 960;
    public static final double BPM = 107.0;
    public static final long BAR_TICKS = PPQ * 4L;      // 3840
    public static final long CYCLE_TICKS = BAR_TICKS * 4L; // 15360 (4-bar harmonic cycle)
    public static final long STEP_16 = PPQ / 4L;        // 240
    public static final int TOTAL_BARS = 152;

    private VeridisQuoArrangementBuilder() {
    }

    public static ModuleData buildFullArrangement(int sampleRate, long seed, boolean loopEnabled) {
        long totalTicks = TOTAL_BARS * BAR_TICKS;

        ModuleData.Builder mb = ModuleData.builder("Veridis Quo (WillowTracker 完整还原版)")
                .ppq(PPQ)
                .bpm(BPM)
                .lengthTicks(totalTicks);
        if (loopEnabled) {
            mb.loop(0L, totalTicks);
        }

        for (BusDef bus : VeridisQuoBusConfig.fiveIsolatedBuses(BPM)) {
            mb.addBus(bus);
        }

        // Instruments (all 100% procedurally synthesized)
        mb.addInstrument(VeridisQuoPresets.fmFlute())
                .addInstrument(VeridisQuoPresets.fmPipes())
                .addInstrument(VeridisQuoPresets.analogBass())
                .addInstrument(VeridisQuoPresets.resonantArp())
                .addInstrument(VeridisQuoPresets.phaserPad())
                .addInstrument(ProceduralPercussion.kick(sampleRate, seed))
                .addInstrument(ProceduralPercussion.snare(sampleRate, seed))
                .addInstrument(ProceduralPercussion.closedHat(sampleRate, seed))
                .addInstrument(ProceduralPercussion.openHat(sampleRate, seed))
                .addInstrument(ProceduralPercussion.auxTransition(sampleRate, seed));

        // 10 Tracks mapped cleanly across the 5 isolated buses (balanced analog headroom, no limiter pumping)
        mb.addTrack(new TrackDef(0, "FM 长笛主奏", VeridisQuoBusConfig.BUS_MELODY, "vq_fm_flute", 0.74f, -0.06f, 6))
                .addTrack(new TrackDef(1, "FM 管风琴和弦", VeridisQuoBusConfig.BUS_HARMONY, "vq_fm_pipes", 0.70f, 0.06f, 8))
                .addTrack(new TrackDef(2, "Minimoog 低音", VeridisQuoBusConfig.BUS_BASS, "vq_analog_bass", 0.84f, 0.0f, 2))
                .addTrack(new TrackDef(3, "Juno-60 共振琶音", VeridisQuoBusConfig.BUS_MODULATION, "vq_resonant_arp", 0.92f, -0.14f, 4))
                .addTrack(new TrackDef(4, "Prophet-5 相位铺底", VeridisQuoBusConfig.BUS_MODULATION, "vq_phaser_pad", 0.96f, 0.14f, 8))
                .addTrack(new TrackDef(5, "复古底鼓 Kick", VeridisQuoBusConfig.BUS_RHYTHM, "vq_kick", 0.84f, 0.0f, 2))
                .addTrack(new TrackDef(6, "温暖军鼓 Snare", VeridisQuoBusConfig.BUS_RHYTHM, "vq_snare", 0.76f, 0.04f, 4))
                .addTrack(new TrackDef(7, "闭合踩镲 Closed Hat", VeridisQuoBusConfig.BUS_RHYTHM, "vq_closed_hat", 0.62f, -0.18f, 4))
                .addTrack(new TrackDef(8, "开放踩镲 Open Hat", VeridisQuoBusConfig.BUS_RHYTHM, "vq_open_hat", 0.82f, 0.20f, 4))
                .addTrack(new TrackDef(9, "滤波扫频过渡 Aux", VeridisQuoBusConfig.BUS_MODULATION, "vq_aux_transition", 0.68f, 0.0f, 2));

        // Patterns
        mb.addPattern(buildFluteLeadA())
                .addPattern(buildFluteLeadB())
                .addPattern(buildPipesChords(false))
                .addPattern(buildPipesChords(true))
                .addPattern(buildMoogBass())
                .addPattern(buildJunoArp())
                .addPattern(buildProphetPad())
                .addPattern(buildKick4x4())
                .addPattern(buildSnare24())
                .addPattern(buildClosedHatSoft())
                .addPattern(buildClosedHatGroove())
                .addPattern(buildOpenHatOffbeat())
                .addPattern(buildAuxRiser());

        // ---- Full 152-bar Arrangement ----

        // Track 0: FM Flute Lead (Bars 0..80, drops out 80..88 pocket, returns 88..152)
        mb.addArrangement(new ArrangementEntry(0, "flute_lead_a", 0 * BAR_TICKS, 2));   // 0..8   Intro A
        mb.addArrangement(new ArrangementEntry(0, "flute_lead_b", 8 * BAR_TICKS, 2));   // 8..16  Intro B (harmonized)
        mb.addArrangement(new ArrangementEntry(0, "flute_lead_a", 16 * BAR_TICKS, 2));  // 16..24 Groove fade-in
        mb.addArrangement(new ArrangementEntry(0, "flute_lead_b", 24 * BAR_TICKS, 2));  // 24..32 Core Groove
        mb.addArrangement(new ArrangementEntry(0, "flute_lead_a", 32 * BAR_TICKS, 2));  // 32..40
        mb.addArrangement(new ArrangementEntry(0, "flute_lead_b", 40 * BAR_TICKS, 2));  // 40..48
        mb.addArrangement(new ArrangementEntry(0, "flute_lead_a", 48 * BAR_TICKS, 2));  // 48..56 Arp enters
        mb.addArrangement(new ArrangementEntry(0, "flute_lead_b", 56 * BAR_TICKS, 6));  // 56..80 Pad blooms
        // Bars 80..88: Lead drops out for hypnotic Bass + Arp + Pad pocket!
        mb.addArrangement(new ArrangementEntry(0, "flute_lead_b", 88 * BAR_TICKS, 6));  // 88..112 Climax I
        mb.addArrangement(new ArrangementEntry(0, "flute_lead_a", 112 * BAR_TICKS, 2)); // 112..120 Breakdown (intimate)
        mb.addArrangement(new ArrangementEntry(0, "flute_lead_b", 120 * BAR_TICKS, 8)); // 120..152 Climax II & Outro

        // Track 1: FM Pipes Chords (continuous baroque harmonic bedrock across all 152 bars)
        mb.addArrangement(new ArrangementEntry(1, "pipes_chords_a", 0 * BAR_TICKS, 2));   // 0..8
        mb.addArrangement(new ArrangementEntry(1, "pipes_chords_b", 8 * BAR_TICKS, 18));  // 8..80
        mb.addArrangement(new ArrangementEntry(1, "pipes_chords_a", 80 * BAR_TICKS, 2));  // 80..88 softer in pocket
        mb.addArrangement(new ArrangementEntry(1, "pipes_chords_b", 88 * BAR_TICKS, 6));  // 88..112
        mb.addArrangement(new ArrangementEntry(1, "pipes_chords_a", 112 * BAR_TICKS, 2)); // 112..120 breakdown
        mb.addArrangement(new ArrangementEntry(1, "pipes_chords_b", 120 * BAR_TICKS, 8)); // 120..152

        // Track 2: Minimoog Analog Bass (fades in 16..24, solid 24..112, drops out 112..120 breakdown, returns 120..152)
        mb.addArrangement(new ArrangementEntry(2, "moog_bass", 16 * BAR_TICKS, 24));   // 16..112
        mb.addArrangement(new ArrangementEntry(2, "moog_bass", 120 * BAR_TICKS, 8));   // 120..152

        // Track 3: Juno-60 Resonant Arp (enters Bar 48 through end, including sweeping through breakdown!)
        mb.addArrangement(new ArrangementEntry(3, "juno_arp", 48 * BAR_TICKS, 26));    // 48..152

        // Track 4: Prophet-5 Sweeping Phaser Pad (swells in Bar 56 through end!)
        mb.addArrangement(new ArrangementEntry(4, "prophet_pad", 56 * BAR_TICKS, 24)); // 56..152

        // Track 5 & 6: Kick & Snare (fade in 16..24, full 24..112, drop out 112..120 breakdown, return 120..152)
        mb.addArrangement(new ArrangementEntry(5, "kick_4x4", 16 * BAR_TICKS, 96));    // 16..112 (1-bar pattern)
        mb.addArrangement(new ArrangementEntry(5, "kick_4x4", 120 * BAR_TICKS, 32));   // 120..152

        mb.addArrangement(new ArrangementEntry(6, "snare_2_4", 16 * BAR_TICKS, 96));   // 16..112
        mb.addArrangement(new ArrangementEntry(6, "snare_2_4", 120 * BAR_TICKS, 32));  // 120..152

        // Track 7: Closed Hi-Hat (soft pocket 24..88, tight choke groove 88..152 including airy breakdown!)
        mb.addArrangement(new ArrangementEntry(7, "hat_closed_soft", 24 * BAR_TICKS, 64));    // 24..88
        mb.addArrangement(new ArrangementEntry(7, "hat_closed_groove", 88 * BAR_TICKS, 64));  // 88..152

        // Track 8: Open Hi-Hat (signature French House off-beat lift entering at Bar 88 -> 03:18!)
        mb.addArrangement(new ArrangementEntry(8, "hat_open_offbeat", 88 * BAR_TICKS, 64));   // 88..152

        // Track 9: Aux Filtered Riser at key section arrivals
        mb.addArrangement(new ArrangementEntry(9, "aux_riser", 23 * BAR_TICKS, 1));    // leads into Bar 24
        mb.addArrangement(new ArrangementEntry(9, "aux_riser", 87 * BAR_TICKS, 1));    // leads into Bar 88
        mb.addArrangement(new ArrangementEntry(9, "aux_riser", 119 * BAR_TICKS, 1));   // leads into Bar 120 drop!

        // ---- Cross-Pattern Automation Curves ----

        // 1. Juno-60 Resonant Arp Filter Cutoff Sweep (Track 3, logarithmic Hz)
        mb.addAutomation(AutomationCurve.trackFilterCutoff(3)
                .log(48 * BAR_TICKS, 520.0f)
                .log(56 * BAR_TICKS, 980.0f)
                .log(80 * BAR_TICKS, 1850.0f)
                .log(88 * BAR_TICKS, 2500.0f)
                .log(112 * BAR_TICKS, 2900.0f)
                .log(116 * BAR_TICKS, 1050.0f)  // Breakdown tension dip
                .log(120 * BAR_TICKS, 3400.0f)  // Surge open into euphoric drop!
                .log(144 * BAR_TICKS, 2900.0f)
                .log(152 * BAR_TICKS, 1400.0f)
                .build());

        // 2. Minimoog Bass Cutoff Warm Opening (Track 2, Bars 16..24 fade-in)
        mb.addAutomation(AutomationCurve.trackFilterCutoff(2)
                .log(16 * BAR_TICKS, 150.0f)
                .log(24 * BAR_TICKS, 320.0f)
                .log(88 * BAR_TICKS, 360.0f)
                .log(152 * BAR_TICKS, 340.0f)
                .build());

        // 3. Prophet-5 Pad Filter Motion (Track 4)
        mb.addAutomation(AutomationCurve.trackFilterCutoff(4)
                .log(56 * BAR_TICKS, 1400.0f)
                .log(72 * BAR_TICKS, 2800.0f)
                .log(112 * BAR_TICKS, 3400.0f)
                .log(119 * BAR_TICKS, 4200.0f)
                .log(120 * BAR_TICKS, 3200.0f)
                .log(152 * BAR_TICKS, 2000.0f)
                .build());

        // 4. Bus 2 (Bass) & Bus 4 (Rhythm): Authentic Bar 16..24 gradual fade-in + Bar 144..152 outro fade
        mb.addAutomation(AutomationCurve.busGain(2)
                .linear(0L, 0.0f)
                .linear(16 * BAR_TICKS, 0.08f)
                .linear(24 * BAR_TICKS, 1.0f)
                .linear(144 * BAR_TICKS, 1.0f)
                .linear(152 * BAR_TICKS, 0.0f)
                .build());

        mb.addAutomation(AutomationCurve.busGain(4)
                .linear(0L, 0.0f)
                .linear(16 * BAR_TICKS, 0.06f)
                .linear(24 * BAR_TICKS, 1.0f)
                .linear(144 * BAR_TICKS, 1.0f)
                .linear(152 * BAR_TICKS, 0.0f)
                .build());

        // 5. Bus 0 (Melody), Bus 1 (Harmony), Bus 3 (Modulation): Smooth section balance & Bar 144..152 fade-out
        mb.addAutomation(AutomationCurve.busGain(0)
                .linear(0L, 0.92f)
                .linear(24 * BAR_TICKS, 0.96f)
                .linear(144 * BAR_TICKS, 0.96f)
                .linear(152 * BAR_TICKS, 0.0f)
                .build());

        mb.addAutomation(AutomationCurve.busGain(1)
                .linear(0L, 0.92f)
                .linear(24 * BAR_TICKS, 0.94f)
                .linear(144 * BAR_TICKS, 0.94f)
                .linear(152 * BAR_TICKS, 0.0f)
                .build());

        mb.addAutomation(AutomationCurve.busGain(3)
                .linear(0L, 0.85f)
                .linear(48 * BAR_TICKS, 0.72f)
                .linear(64 * BAR_TICKS, 1.00f)
                .linear(112 * BAR_TICKS, 1.08f) // Lush wide spotlight in breakdown
                .linear(120 * BAR_TICKS, 1.02f)
                .linear(144 * BAR_TICKS, 1.02f)
                .linear(152 * BAR_TICKS, 0.0f)
                .build());

        return mb.build();
    }

    /**
     * Signature baroque lead theme (single-voice singing legato):
     * Bar 0 (Dm): F5-E5-F5-D5(hold), F5-E5-F5-B4(ties into Bar 1 G)
     * Bar 1 (G):  B4 expressive baroque echo phrasing
     * Bar 2 (Am): E5-D5-E5-C5(hold), E5-D5-E5-A4(ties into Bar 3 F->Em)
     * Bar 3 (F->Em): A4 expressive baroque echo phrasing
     */
    private static Pattern buildFluteLeadA() {
        Pattern.Builder pb = Pattern.builder("flute_lead_a", CYCLE_TICKS);
        addLeadVoice(pb, 0, 0.82f);
        return pb.build();
    }

    /**
     * Bar 8+ harmonized baroque organ/flute registration:
     * Main melody + warm diatonic upper-3rd counter-voice + subtle lower octave body.
     */
    private static Pattern buildFluteLeadB() {
        Pattern.Builder pb = Pattern.builder("flute_lead_b", CYCLE_TICKS);
        addLeadVoice(pb, 0, 0.84f);
        addLeadVoice(pb, -12, 0.42f); // lower octave organ depth
        addDiatonicUpperThird(pb, 0.50f); // iconic Bar 8+ baroque third harmony
        return pb.build();
    }

    private static void addLeadVoice(Pattern.Builder pb, int transpose, float vel) {
        // Bar 0: Dm -> G pickup
        pb.addNote(3 * STEP_16, STEP_16 - 15, 77 + transpose, vel);         // F5
        pb.addNote(4 * STEP_16, STEP_16 - 15, 76 + transpose, vel * 0.94f); // E5
        pb.addNote(5 * STEP_16, STEP_16 - 15, 77 + transpose, vel * 0.98f); // F5
        pb.addNote(6 * STEP_16, 3 * STEP_16 - 20, 74 + transpose, vel);     // D5 (held 3/16)

        pb.addNote(9 * STEP_16, STEP_16 - 15, 77 + transpose, vel * 0.96f); // F5
        pb.addNote(10 * STEP_16, STEP_16 - 15, 76 + transpose, vel * 0.92f);// E5
        pb.addNote(11 * STEP_16, STEP_16 - 15, 77 + transpose, vel * 0.96f);// F5
        // B4 sustains smoothly and continuously across Bar 1 (singing legato, no stutter!)
        pb.addNote(12 * STEP_16, 19 * STEP_16, 71 + transpose, vel * 0.90f);

        // Bar 2: Am -> F/Em pickup
        long b2 = 2 * BAR_TICKS;
        pb.addNote(b2 + 3 * STEP_16, STEP_16 - 15, 76 + transpose, vel);         // E5
        pb.addNote(b2 + 4 * STEP_16, STEP_16 - 15, 74 + transpose, vel * 0.94f); // D5
        pb.addNote(b2 + 5 * STEP_16, STEP_16 - 15, 76 + transpose, vel * 0.98f); // E5
        pb.addNote(b2 + 6 * STEP_16, 3 * STEP_16 - 20, 72 + transpose, vel);     // C5 (held 3/16)

        pb.addNote(b2 + 9 * STEP_16, STEP_16 - 15, 76 + transpose, vel * 0.96f); // E5
        pb.addNote(b2 + 10 * STEP_16, STEP_16 - 15, 74 + transpose, vel * 0.92f);// D5
        pb.addNote(b2 + 11 * STEP_16, STEP_16 - 15, 76 + transpose, vel * 0.96f);// E5
        // A4 sustains smoothly across Bar 3 F->Em resolution!
        pb.addNote(b2 + 12 * STEP_16, 19 * STEP_16, 69 + transpose, vel * 0.90f);
    }

    private static void addDiatonicUpperThird(Pattern.Builder pb, float vel) {
        // D natural minor upper 3rds: F->A, E->G, D->F, B->D, C->E, A->C
        pb.addNote(3 * STEP_16, STEP_16 - 15, 81, vel);         // A5
        pb.addNote(4 * STEP_16, STEP_16 - 15, 79, vel * 0.94f); // G5
        pb.addNote(5 * STEP_16, STEP_16 - 15, 81, vel * 0.98f); // A5
        pb.addNote(6 * STEP_16, 3 * STEP_16 - 20, 77, vel);     // F5

        pb.addNote(9 * STEP_16, STEP_16 - 15, 81, vel * 0.96f); // A5
        pb.addNote(10 * STEP_16, STEP_16 - 15, 79, vel * 0.92f);// G5
        pb.addNote(11 * STEP_16, STEP_16 - 15, 81, vel * 0.96f);// A5
        pb.addNote(12 * STEP_16, 19 * STEP_16, 74, vel * 0.86f); // D5 sustained across Bar 1

        long b2 = 2 * BAR_TICKS;
        pb.addNote(b2 + 3 * STEP_16, STEP_16 - 15, 79, vel);         // G5
        pb.addNote(b2 + 4 * STEP_16, STEP_16 - 15, 77, vel * 0.94f); // F5
        pb.addNote(b2 + 5 * STEP_16, STEP_16 - 15, 79, vel * 0.98f); // G5
        pb.addNote(b2 + 6 * STEP_16, 3 * STEP_16 - 20, 76, vel);     // E5

        pb.addNote(b2 + 9 * STEP_16, STEP_16 - 15, 79, vel * 0.96f); // G5
        pb.addNote(b2 + 10 * STEP_16, STEP_16 - 15, 77, vel * 0.92f);// F5
        pb.addNote(b2 + 11 * STEP_16, STEP_16 - 15, 79, vel * 0.96f);// G5
        pb.addNote(b2 + 12 * STEP_16, 19 * STEP_16, 72, vel * 0.86f); // C5 sustained across Bar 3
    }

    /**
     * Baroque DX7 Pipes organ chords: Dm -> G/B -> Am/C -> F/A -> Am (F->E suspension).
     */
    private static Pattern buildPipesChords(boolean richUpperOctave) {
        String id = richUpperOctave ? "pipes_chords_b" : "pipes_chords_a";
        Pattern.Builder pb = Pattern.builder(id, CYCLE_TICKS);
        float v = richUpperOctave ? 0.78f : 0.72f;

        // Bar 0: Dm (A2, D3, F3, A3, D4)
        addChord(pb, 0L, BAR_TICKS - 30, new int[]{45, 50, 53, 57, 62}, v);
        if (richUpperOctave) pb.addNote(0L, BAR_TICKS - 30, 69, v * 0.65f);

        // Bar 1: G/B (B2, D3, G3, B3, D4)
        addChord(pb, BAR_TICKS, BAR_TICKS - 30, new int[]{47, 50, 55, 59, 62}, v);
        if (richUpperOctave) pb.addNote(BAR_TICKS, BAR_TICKS - 30, 67, v * 0.65f);

        // Bar 2: Am/C (C3, E3, A3, C4, E4)
        addChord(pb, 2 * BAR_TICKS, BAR_TICKS - 30, new int[]{48, 52, 57, 60, 64}, v);
        if (richUpperOctave) pb.addNote(2 * BAR_TICKS, BAR_TICKS - 30, 69, v * 0.65f);

        // Bar 3a (beats 1-2): F/A (A2, C3, F3, A3, C4, F4)
        addChord(pb, 3 * BAR_TICKS, BAR_TICKS / 2 - 20, new int[]{45, 48, 53, 57, 60}, v);
        if (richUpperOctave) pb.addNote(3 * BAR_TICKS, BAR_TICKS / 2 - 20, 65, v * 0.68f);

        // Bar 3b (beats 3-4): Am (A2, C3, E3, A3, C4, E4) — signature F->E suspension resolution!
        addChord(pb, 3 * BAR_TICKS + BAR_TICKS / 2, BAR_TICKS / 2 - 30, new int[]{45, 48, 52, 57, 60}, v);
        if (richUpperOctave) pb.addNote(3 * BAR_TICKS + BAR_TICKS / 2, BAR_TICKS / 2 - 30, 64, v * 0.68f);

        return pb.build();
    }

    /**
     * Deep Minimoog Analog Bass: sustained bar-long roots D2 -> G2 -> A2 -> F2 -> E2.
     */
    private static Pattern buildMoogBass() {
        Pattern.Builder pb = Pattern.builder("moog_bass", CYCLE_TICKS);
        pb.addNote(0L, BAR_TICKS - 20, 38, 0.92f);                          // D2 (+ sub D1)
        pb.addNote(BAR_TICKS, BAR_TICKS - 20, 43, 0.92f);                   // G2 (+ sub G1)
        pb.addNote(2 * BAR_TICKS, BAR_TICKS - 20, 45, 0.90f);               // A2 (+ sub A1)
        pb.addNote(3 * BAR_TICKS, BAR_TICKS / 2 - 15, 41, 0.92f);           // F2 (+ sub F1)
        pb.addNote(3 * BAR_TICKS + BAR_TICKS / 2, BAR_TICKS / 2 - 20, 40, 0.90f); // E2 (+ sub E1)
        return pb.build();
    }

    /**
     * Iconic Juno-60 3-step polyrhythmic 16th-note arpeggiator (Root - Fifth - Octave cycling over 4/4).
     */
    private static Pattern buildJunoArp() {
        Pattern.Builder pb = Pattern.builder("juno_arp", CYCLE_TICKS);
        int[][] chordTriples = {
                {38, 45, 50}, // Bar 0 Dm: D2, A2, D3
                {43, 50, 55}, // Bar 1 G:  G2, D3, G3
                {45, 52, 57}, // Bar 2 Am: A2, E3, A3
                {41, 45, 53}, // Bar 3a F: F2, A2, F3
                {40, 45, 52}  // Bar 3b E: E2, A2, E3
        };
        for (int bar = 0; bar < 4; bar++) {
            for (int step = 0; step < 16; step++) {
                int tripleIdx = (bar < 3) ? bar : (step < 8 ? 3 : 4);
                int[] notes = chordTriples[tripleIdx];
                int pitch = notes[step % 3];
                float vel = (step % 3 == 2) ? 0.88f : ((step % 4 == 0) ? 0.82f : 0.72f);
                long tick = bar * BAR_TICKS + step * STEP_16;
                pb.addNote(tick, STEP_16 - 50, pitch, vel);
            }
        }
        return pb.build();
    }

    /**
     * Lush Prophet-5 sustained string pad chords feeding the deep 8-stage stereo Phaser.
     */
    private static Pattern buildProphetPad() {
        Pattern.Builder pb = Pattern.builder("prophet_pad", CYCLE_TICKS);
        addChord(pb, 0L, BAR_TICKS - 10, new int[]{62, 65, 69, 76}, 0.78f);                          // Dm9
        addChord(pb, BAR_TICKS, BAR_TICKS - 10, new int[]{62, 67, 71, 76}, 0.78f);                   // G6
        addChord(pb, 2 * BAR_TICKS, BAR_TICKS - 10, new int[]{60, 64, 67, 69}, 0.78f);               // Am7
        addChord(pb, 3 * BAR_TICKS, BAR_TICKS / 2 - 10, new int[]{60, 65, 69, 76}, 0.78f);           // Fmaj7
        addChord(pb, 3 * BAR_TICKS + BAR_TICKS / 2, BAR_TICKS / 2 - 10, new int[]{60, 64, 69, 74}, 0.76f); // Am(add11)
        return pb.build();
    }

    private static Pattern buildKick4x4() {
        Pattern.Builder pb = Pattern.builder("kick_4x4", BAR_TICKS);
        for (int beat = 0; beat < 4; beat++) {
            pb.addNote(beat * (long) PPQ, STEP_16, 36, beat == 0 ? 0.96f : 0.92f);
        }
        return pb.build();
    }

    private static Pattern buildSnare24() {
        Pattern.Builder pb = Pattern.builder("snare_2_4", BAR_TICKS);
        pb.addNote(1L * PPQ, STEP_16, 38, 0.84f);
        pb.addNote(3L * PPQ, STEP_16, 38, 0.86f);
        return pb.build();
    }

    private static Pattern buildClosedHatSoft() {
        Pattern.Builder pb = Pattern.builder("hat_closed_soft", BAR_TICKS);
        for (int step = 0; step < 16; step += 2) {
            float v = (step % 4 == 2) ? 0.52f : 0.36f;
            pb.addNote(step * STEP_16, STEP_16 / 2, 42, v);
        }
        return pb.build();
    }

    private static Pattern buildClosedHatGroove() {
        Pattern.Builder pb = Pattern.builder("hat_closed_groove", BAR_TICKS);
        // Tight downbeat ticks choke the off-beat Open Hat cleanly (Choke Group 1)!
        for (int beat = 0; beat < 4; beat++) {
            pb.addNote(beat * (long) PPQ, STEP_16 / 2, 42, 0.58f);
            // Subtle 16th ghost tick before beat
            pb.addNote(beat * (long) PPQ + 3 * STEP_16, STEP_16 / 2, 42, 0.30f);
        }
        return pb.build();
    }

    private static Pattern buildOpenHatOffbeat() {
        Pattern.Builder pb = Pattern.builder("hat_open_offbeat", BAR_TICKS);
        for (int beat = 0; beat < 4; beat++) {
            pb.addNote(beat * (long) PPQ + 2 * STEP_16, 2 * STEP_16 - 20, 46, 0.78f);
        }
        return pb.build();
    }

    private static Pattern buildAuxRiser() {
        Pattern.Builder pb = Pattern.builder("aux_riser", BAR_TICKS);
        pb.addNote(0L, BAR_TICKS - 60, 60, 0.80f);
        return pb.build();
    }

    private static void addChord(Pattern.Builder pb, long start, long dur, int[] notes, float vel) {
        for (int n : notes) {
            pb.addNote(start, dur, n, vel);
        }
    }
}
