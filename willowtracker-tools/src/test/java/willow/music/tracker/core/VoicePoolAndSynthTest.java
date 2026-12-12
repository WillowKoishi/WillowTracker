package willow.music.tracker.core;

import org.junit.jupiter.api.Test;
import willow.music.tracker.api.EngineConfig;
import willow.music.tracker.core.instrument.AdsrParams;
import willow.music.tracker.core.instrument.InstrumentDef;
import willow.music.tracker.core.instrument.VoiceMode;
import willow.music.tracker.core.instrument.Waveform;
import willow.music.tracker.core.sequencer.ArrangementEntry;
import willow.music.tracker.core.sequencer.BusDef;
import willow.music.tracker.core.sequencer.ModuleData;
import willow.music.tracker.core.sequencer.Pattern;
import willow.music.tracker.core.sequencer.TrackDef;
import willow.music.tracker.core.synth.Oscillators;
import willow.music.tracker.examples.OriginalDemoSong;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VoicePoolAndSynthTest {

    @Test
    void deterministicRenderingWithSameSeedIsBitIdentical() {
        ModuleData song = OriginalDemoSong.create(false);
        EngineConfig cfg = EngineConfig.builder().masterSeed(123456789L).build();
        int frames = 48_000 * 3;

        float[] l1 = new float[frames];
        float[] r1 = new float[frames];
        new WillowTrackerPlayer(song, cfg).render(l1, r1, 0, frames);

        float[] l2 = new float[frames];
        float[] r2 = new float[frames];
        new WillowTrackerPlayer(song, cfg).render(l2, r2, 0, frames);

        assertArrayEquals(l1, l2, 0.0f);
        assertArrayEquals(r1, r2, 0.0f);
    }

    @Test
    void sineOscillatorProducesAccurate440HzPitch() {
        InstrumentDef sine = InstrumentDef.builder("a4")
                .waveform(Waveform.SINE)
                .gain(1.0f)
                .ampEnvelope(AdsrParams.of(0.0f, 10.0f, 1.0f, 10.0f))
                .build();
        Pattern pat = Pattern.builder("p", 1920)
                .addNote(0, 1920, 69, 1.0f) // MIDI 69 = A4 = 440 Hz
                .build();
        ModuleData mod = ModuleData.builder("Pitch Test")
                .ppq(960)
                .bpm(120.0)
                .addBus(BusDef.of(0, "main"))
                .addInstrument(sine)
                .addTrack(TrackDef.of(0, "t0", "main", "a4", 1))
                .addPattern(pat)
                .addArrangement(ArrangementEntry.of(0, "p", 0))
                .build();

        int sr = 48_000;
        WillowTrackerPlayer player = new WillowTrackerPlayer(mod, EngineConfig.builder().sampleRate(sr).build());
        float[] l = new float[sr];
        float[] r = new float[sr];
        player.render(l, r, 0, sr);

        // Count rising zero crossings in steady state [0.1s .. 0.9s]
        int start = sr / 10;
        int end = (sr * 9) / 10;
        int crossings = 0;
        for (int i = start + 1; i < end; i++) {
            if (l[i - 1] <= 0.0f && l[i] > 0.0f) {
                crossings++;
            }
        }
        double measuredHz = crossings / 0.8;
        assertEquals(440.0, measuredHz, 1.5, "Measured A4 frequency should be ~440 Hz");
    }

    @Test
    void polyBlepSawHasLowerHighFrequencyAliasingThanNaiveSaw() {
        int sr = 48_000;
        double freq = 3137.0; // Non-integer divisor of 48kHz to expose aliasing strongly
        double dt = freq / sr;
        int n = 4096;

        double[] blep = new double[n];
        double[] naive = new double[n];
        double phase = 0.0;
        for (int i = 0; i < n; i++) {
            blep[i] = Oscillators.polyBlepSaw(phase, dt);
            naive[i] = 2.0 * phase - 1.0;
            phase += dt;
            if (phase >= 1.0) {
                phase -= 1.0;
            }
        }

        // Measure inharmonic aliasing energy between harmonics (e.g. around 4700 Hz, halfway between 3137 & 6274 Hz)
        double blepAlias = dftMagnitude(blep, 4700.0, sr);
        double naiveAlias = dftMagnitude(naive, 4700.0, sr);
        assertTrue(blepAlias < naiveAlias * 0.35,
                "Expected PolyBLEP saw aliasing (" + blepAlias + ") << naive saw (" + naiveAlias + ")");
    }

    @Test
    void chokeGroupSilencesOpenHatWhenClosedHatTriggers() {
        InstrumentDef openHat = InstrumentDef.builder("oh")
                .waveform(Waveform.SINE)
                .gain(1.0f)
                .ampEnvelope(AdsrParams.percussive(1.0f, 600.0f))
                .chokeGroup(1)
                .build();
        InstrumentDef closedHat = InstrumentDef.builder("ch")
                .waveform(Waveform.SINE)
                .gain(1.0f)
                .ampEnvelope(AdsrParams.percussive(1.0f, 15.0f))
                .chokeGroup(1)
                .build();

        // Trigger OH at tick 0, CH at tick 240 (125 ms @ 120 BPM)
        Pattern ohPat = Pattern.builder("p_oh", 1920).addNote(0, 1920, 72, 1.0f).build();
        Pattern chPat = Pattern.builder("p_ch", 1920).addNote(240, 100, 84, 1.0f).build();

        ModuleData mod = ModuleData.builder("Choke Test")
                .ppq(960)
                .bpm(120.0)
                .addBus(BusDef.of(0, "rhythm"))
                .addInstrument(openHat)
                .addInstrument(closedHat)
                .addTrack(TrackDef.of(0, "oh", "rhythm", "oh", 2))
                .addTrack(TrackDef.of(1, "ch", "rhythm", "ch", 2))
                .addPattern(ohPat)
                .addPattern(chPat)
                .addArrangement(ArrangementEntry.of(0, "p_oh", 0))
                .addArrangement(ArrangementEntry.of(1, "p_ch", 0))
                .build();

        int sr = 48_000;
        WillowTrackerPlayer player = new WillowTrackerPlayer(mod, EngineConfig.builder().sampleRate(sr).build());
        // Render 250 ms (12000 frames): OH starts at 0ms, CH chokes at 125ms and finishes by ~145ms
        float[] l = new float[12_000];
        float[] r = new float[12_000];
        player.render(l, r, 0, l.length);

        // At 200ms..250ms (frames 9600..12000), both OH (choked) and CH (15ms decay) must be silent!
        float tailPeak = 0.0f;
        for (int i = 9600; i < 12_000; i++) {
            tailPeak = Math.max(tailPeak, Math.abs(l[i]));
        }
        assertTrue(tailPeak < 1.0e-3f, "Open hat should be choked before 200ms, got peak=" + tailPeak);
    }

    @Test
    void monoLegatoTrackKeepsSingleVoice() {
        InstrumentDef mono = InstrumentDef.builder("mono")
                .waveform(Waveform.SAW)
                .ampEnvelope(AdsrParams.of(5.0f, 100.0f, 0.8f, 100.0f))
                .voiceMode(VoiceMode.LEGATO)
                .portamentoMs(50.0f)
                .build();
        Pattern pat = Pattern.builder("p", 1920)
                .addNote(0, 960, 48, 0.9f)
                .addNote(480, 960, 60, 0.9f) // overlapping second note
                .build();
        ModuleData mod = ModuleData.builder("Mono Test")
                .ppq(960)
                .bpm(120.0)
                .addBus(BusDef.of(0, "bass"))
                .addInstrument(mono)
                .addTrack(TrackDef.of(0, "bass", "bass", "mono", 4))
                .addPattern(pat)
                .addArrangement(ArrangementEntry.of(0, "p", 0))
                .build();

        WillowTrackerPlayer player = new WillowTrackerPlayer(mod, EngineConfig.defaults());
        float[] l = new float[20_000];
        float[] r = new float[20_000];
        player.render(l, r, 0, l.length);

        assertEquals(1, player.getActiveVoiceCount(), "Mono/Legato track must never exceed 1 active voice");
    }

    @Test
    void voiceStealingRespectsCapAndAvoidsClickDiscontinuities() {
        InstrumentDef pad = InstrumentDef.builder("pad")
                .waveform(Waveform.SINE)
                .gain(0.6f)
                .ampEnvelope(AdsrParams.of(5.0f, 50.0f, 0.9f, 400.0f))
                .build();

        Pattern.Builder pb = Pattern.builder("flood", 1920);
        for (int i = 0; i < 12; i++) {
            pb.addNote(i * 60L, 1200, 48 + i * 2, 0.85f);
        }
        ModuleData mod = ModuleData.builder("Steal Test")
                .ppq(960)
                .bpm(120.0)
                .addBus(BusDef.of(0, "main"))
                .addInstrument(pad)
                .addTrack(TrackDef.of(0, "t0", "main", "pad", 4))
                .addPattern(pb.build())
                .addArrangement(ArrangementEntry.of(0, "flood", 0))
                .build();

        EngineConfig cfg = EngineConfig.builder().maxVoices(4).build();
        WillowTrackerPlayer player = new WillowTrackerPlayer(mod, cfg);
        float[] l = new float[48_000];
        float[] r = new float[48_000];
        player.render(l, r, 0, l.length);

        assertTrue(player.getActiveVoiceCount() <= 4);

        // Verify no NaN/Inf and bounded max sample-to-sample discontinuity (de-click protection)
        float maxDelta = 0.0f;
        for (int i = 1; i < l.length; i++) {
            assertTrue(Float.isFinite(l[i]) && Float.isFinite(r[i]));
            maxDelta = Math.max(maxDelta, Math.abs(l[i] - l[i - 1]));
        }
        assertTrue(maxDelta < 0.20f, "Voice stealing produced excessive click discontinuity: " + maxDelta);
    }

    private static double dftMagnitude(double[] signal, double freqHz, int sr) {
        double re = 0.0;
        double im = 0.0;
        double w = 2.0 * Math.PI * freqHz / sr;
        for (int i = 0; i < signal.length; i++) {
            // Hann window to avoid spectral leakage
            double win = 0.5 * (1.0 - Math.cos(2.0 * Math.PI * i / (signal.length - 1)));
            double s = signal[i] * win;
            re += s * Math.cos(w * i);
            im -= s * Math.sin(w * i);
        }
        return Math.hypot(re, im) / signal.length;
    }
}
