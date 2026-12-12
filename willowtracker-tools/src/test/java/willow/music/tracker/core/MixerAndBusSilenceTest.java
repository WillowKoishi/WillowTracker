package willow.music.tracker.core;

import org.junit.jupiter.api.Test;
import willow.music.tracker.api.EngineConfig;
import willow.music.tracker.core.dsp.AudioEffect;
import willow.music.tracker.core.instrument.AdsrParams;
import willow.music.tracker.core.instrument.InstrumentDef;
import willow.music.tracker.core.instrument.Waveform;
import willow.music.tracker.core.sequencer.ArrangementEntry;
import willow.music.tracker.core.sequencer.BusDef;
import willow.music.tracker.core.sequencer.ModuleData;
import willow.music.tracker.core.sequencer.Pattern;
import willow.music.tracker.core.sequencer.TrackDef;
import willow.music.tracker.examples.OriginalDemoSong;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MixerAndBusSilenceTest {

    @Test
    void busWaveformsShowOnlyTheirOwnPostGainAudio() {
        InstrumentDef inst = InstrumentDef.builder("tone").waveform(Waveform.SINE).build();
        ModuleData mod = ModuleData.builder("Bus scope").ppq(960).bpm(120).lengthTicks(1920)
                .addBus(BusDef.of(0, "melody"))
                .addBus(BusDef.of(1, "harmony"))
                .addInstrument(inst)
                .addTrack(TrackDef.of(0, "tone", "melody", inst.id(), 2))
                .addPattern(Pattern.builder("p", 960).addNote(0, 960, 69, .9f).build())
                .addArrangement(ArrangementEntry.of(0, "p", 0))
                .build();
        WillowTrackerPlayer player = new WillowTrackerPlayer(mod, EngineConfig.defaults());
        player.setBusScopesEnabled(true);
        float[] left = new float[512];
        float[] right = new float[512];
        float[] melody = new float[128];
        float[] harmony = new float[128];

        player.render(left, right, 0, 512);
        player.copyBusWaveform(0, melody);
        player.copyBusWaveform(1, harmony);
        assertTrue(peak(melody, 0, melody.length) > 0.01f);
        assertEquals(0.0f, peak(harmony, 0, harmony.length));

        player.setBusGain(0, 0.0f, 0.0f);
        player.render(left, right, 0, 512);
        player.copyBusWaveform(0, melody);
        assertEquals(0.0f, peak(melody, 0, melody.length));
    }

    @Test
    void allFiveBusesMutedProduceStrictZeroSilenceAndResumeWithoutRestart() {
        ModuleData song = OriginalDemoSong.create(true);
        EngineConfig cfg = EngineConfig.defaults();
        WillowTrackerPlayer player = new WillowTrackerPlayer(song, cfg);
        int sr = cfg.sampleRate();

        // 1. Play 0.5s normally
        float[] l = new float[sr];
        float[] r = new float[sr];
        player.render(l, r, 0, sr / 2);
        assertTrue(peak(l, 0, sr / 2) > 0.05f, "Song must be audible initially");

        // 2. Ramp all 5 buses down to 0 over 500 ms (Book of Truth semantics)
        String[] buses = {"melody", "harmony", "bass", "modulation", "rhythm"};
        for (String b : buses) {
            player.setBusGain(b, 0.0f, 500.0f);
        }
        // Render 500 ms ramp
        player.render(l, r, 0, sr / 2);
        for (String b : buses) {
            assertEquals(0.0f, player.getBusGain(player.getBusIndex(b)), 1e-6f);
        }

        // 3. Render 1.0s while all buses are muted -> MUST be strictly 0.0f on every single sample
        long frameBeforeSilent = player.getCurrentSampleFrame();
        player.render(l, r, 0, sr);
        for (int i = 0; i < sr; i++) {
            assertEquals(0.0f, l[i], "Left sample " + i + " leaked non-zero audio while fully muted");
            assertEquals(0.0f, r[i], "Right sample " + i + " leaked non-zero audio while fully muted");
        }
        // Sequencer MUST continue advancing while muted!
        assertEquals(frameBeforeSilent + sr, player.getCurrentSampleFrame());

        // 4. Restore buses over 500 ms -> audio resumes without restarting song
        for (String b : buses) {
            player.setBusGain(b, 1.0f, 500.0f);
        }
        player.render(l, r, 0, sr / 2);
        assertTrue(peak(l, 0, sr / 2) > 0.05f, "Audio must resume smoothly after unmuting");
        assertEquals(frameBeforeSilent + sr + sr / 2, player.getCurrentSampleFrame(),
                "Unmuting must never restart the song");
    }

    @Test
    void postFxBusGainPreventsReverbOrDelayTailLeakageOnMutedBus() {
        // Simple per-bus constant-tail feedback echo effect to prove Post-FX Gain stops wet tails
        AudioEffect tailEffect = new AudioEffect() {
            private float tailL = 0.0f;
            private float tailR = 0.0f;

            @Override
            public void prepare(int sampleRate, int maxBlockSize) {
            }

            @Override
            public void process(float[] left, float[] right, int offset, int frames) {
                for (int i = 0; i < frames; i++) {
                    tailL = tailL * 0.9995f + left[offset + i] * 0.25f;
                    tailR = tailR * 0.9995f + right[offset + i] * 0.25f;
                    left[offset + i] = tailL;
                    right[offset + i] = tailR;
                }
            }

            @Override
            public void reset() {
                tailL = 0.0f;
                tailR = 0.0f;
            }
        };

        InstrumentDef inst = InstrumentDef.builder("ping")
                .waveform(Waveform.SINE)
                .ampEnvelope(AdsrParams.of(1.0f, 50.0f, 0.8f, 50.0f))
                .build();
        Pattern pat = Pattern.builder("p", 3840).addNote(0, 3840, 69, 0.9f).build();
        ModuleData mod = ModuleData.builder("Tail Isolation Test")
                .ppq(960)
                .bpm(120.0)
                .addBus(BusDef.of(0, "melody", 1.0f))
                .addInstrument(inst)
                .addTrack(TrackDef.of(0, "t0", "melody", "ping", 2))
                .addPattern(pat)
                .addArrangement(ArrangementEntry.of(0, "p", 0))
                .build();

        var reg = willow.music.tracker.core.dsp.EffectRegistry.builder()
                .addBusEffect("melody", () -> tailEffect)
                .build();
        var player = willow.music.tracker.api.TrackerEngine.create(
                mod, willow.music.tracker.api.RuntimeConfig.builder().effectRegistry(reg).build());
        float[] l = new float[24_000];
        float[] r = new float[24_000];

        // Build up loud wet tail
        player.render(l, r, 0, 12_000);
        assertTrue(peak(l, 0, 12_000) > 0.05f);

        // Mute bus over 100 ms (4800 frames)
        player.setBusGain("melody", 0.0f, 100.0f);
        player.render(l, r, 0, 4800);

        // Next block must be strictly 0.0f despite the Bus DSP still holding strong internal tail!
        player.render(l, r, 0, 4800);
        for (int i = 0; i < 4800; i++) {
            assertEquals(0.0f, l[i], "Post-FX bus gain must block local DSP tail leakage");
            assertEquals(0.0f, r[i], "Post-FX bus gain must block local DSP tail leakage");
        }
    }

    @Test
    void rejectsInvalidNanInfAndOutOfRangeParameters() {
        assertThrows(IllegalArgumentException.class, () ->
                InstrumentDef.builder("bad").gain(Float.NaN).build());
        assertThrows(IllegalArgumentException.class, () ->
                InstrumentDef.builder("bad").pulseDuty(Float.POSITIVE_INFINITY).build());
        assertThrows(IllegalArgumentException.class, () ->
                AdsrParams.of(-1.0f, 10.0f, 0.5f, 10.0f));
        assertThrows(IllegalArgumentException.class, () ->
                EngineConfig.builder().maxVoices(0).build());
        assertThrows(IllegalArgumentException.class, () ->
                EngineConfig.builder().sampleRate(999_999).build());
    }

    private static float peak(float[] buf, int offset, int len) {
        float p = 0.0f;
        for (int i = offset; i < offset + len; i++) {
            p = Math.max(p, Math.abs(buf[i]));
        }
        return p;
    }
}
