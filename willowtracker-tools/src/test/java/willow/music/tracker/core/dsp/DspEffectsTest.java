package willow.music.tracker.core.dsp;

import com.sun.management.ThreadMXBean;
import org.junit.jupiter.api.Test;
import willow.music.tracker.api.EngineConfig;
import willow.music.tracker.core.WillowTrackerPlayer;
import willow.music.tracker.core.sequencer.ArrangementEntry;
import willow.music.tracker.core.sequencer.BusDef;
import willow.music.tracker.core.sequencer.ModuleData;
import willow.music.tracker.core.sequencer.Pattern;
import willow.music.tracker.core.sequencer.TrackDef;
import willow.music.tracker.presets.VeridisQuoPresets;

import java.lang.management.ManagementFactory;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DspEffectsTest {

    @Test
    void roomPredelayStereoReflectionsAndResetWorkWithoutRenderAllocation() {
        RoomReverbEffect room=new RoomReverbEffect(1.9f,.38f,.32f,22,.75f,.9f,1);
        room.prepare(48000,256);
        float[] l=new float[256],r=new float[256];
        double wetEnergy=0,sideEnergy=0;
        for(int pos=0;pos<48000;pos+=256) {
            java.util.Arrays.fill(l,0);java.util.Arrays.fill(r,0);
            if(pos==0)l[0]=r[0]=1;
            room.process(l,r,0,256);
            for(int i=0;i<256;i++) {
                int frame=pos+i;
                assertTrue(Float.isFinite(l[i])&&Float.isFinite(r[i]));
                if(frame>0&&frame<1056) {
                    assertEquals(0,l[i],1e-7f,"Wet sound must respect the 22 ms predelay");
                    assertEquals(0,r[i],1e-7f);
                }
                if(frame>1056) {
                    wetEnergy+=l[i]*l[i]+r[i]*r[i];
                    sideEnergy+=(l[i]-r[i])*(l[i]-r[i]);
                }
            }
        }
        assertTrue(wetEnergy>.001);assertTrue(sideEnergy>wetEnergy*.01,"Reflections must have stereo structure");
        room.reset();java.util.Arrays.fill(l,0);java.util.Arrays.fill(r,0);
        for(int block=0;block<100;block++) {
            room.process(l,r,0,256);
            for(int i=0;i<256;i++){assertEquals(0,l[i],0);assertEquals(0,r[i],0);}
        }
        ThreadMXBean bean=(ThreadMXBean)ManagementFactory.getThreadMXBean();
        for(int i=0;i<300;i++)room.process(l,r,0,256);
        long before=bean.getCurrentThreadAllocatedBytes();
        for(int i=0;i<300;i++)room.process(l,r,0,256);
        assertEquals(0,bean.getCurrentThreadAllocatedBytes()-before);
    }

    @Test
    void biquadHpfAndPeakingMatchExpectedFrequencyResponse() {
        int sr = 48_000;
        BiquadEqEffect hpf = BiquadEqEffect.hpf(200.0f);
        hpf.prepare(sr, 256);

        double lowGain = measureEffectSineGain(hpf, 40.0, sr);
        hpf.reset();
        double highGain = measureEffectSineGain(hpf, 2000.0, sr);

        assertTrue(lowGain < 0.10, "HPF 200 Hz should attenuate 40 Hz strongly, got " + lowGain);
        assertTrue(highGain > 0.95, "HPF 200 Hz should pass 2000 Hz cleanly, got " + highGain);

        BiquadEqEffect boost = BiquadEqEffect.peaking(1000.0f, 1.5f, 6.0f);
        boost.prepare(sr, 256);
        double centerGain = measureEffectSineGain(boost, 1000.0, sr);
        assertEquals(2.0, centerGain, 0.08, "+6 dB peaking EQ at 1 kHz should have gain ~2.0");
    }

    @Test
    void bpmSyncedDelayProducesEchoAtExactBeatTiming() {
        int sr = 48_000;
        double bpm = 120.0; // 1 beat = 500 ms = 24000 frames; 0.25 beat = 125 ms = 6000 frames
        StereoDelayEffect delay = StereoDelayEffect.bpmSynced(bpm, 0.25, 0.5, 0.4f, 6000.0f, 0.5f, false);
        delay.prepare(sr, 256);

        int len = sr; // 1 second
        float[] l = new float[len];
        float[] r = new float[len];
        l[0] = 1.0f;
        r[0] = 1.0f;
        delay.process(l, r, 0, len);

        // Echo on left should appear right at frame 6000 (125 ms)
        int leftPeakIdx = findPeakIndex(l, 5950, 6050);
        int rightPeakIdx = findPeakIndex(r, 11950, 12050);
        assertEquals(6000, leftPeakIdx, 2, "Left quarter-beat delay tap should land at 6000 frames");
        assertEquals(12000, rightPeakIdx, 2, "Right half-beat delay tap should land at 12000 frames");
        assertTrue(Math.abs(l[leftPeakIdx]) > 0.2f);
        assertTrue(Math.abs(r[rightPeakIdx]) > 0.2f);
    }

    @Test
    void fdnReverbDecaysSmoothlyWithoutInstability() {
        int sr = 48_000;
        FdnReverbEffect reverb = FdnReverbEffect.defaultRoom(0.6f);
        reverb.prepare(sr, 256);

        int len = sr * 3; // 3 seconds
        float[] l = new float[len];
        float[] r = new float[len];
        l[0] = 1.0f;
        r[0] = 1.0f;
        reverb.process(l, r, 0, len);

        for (int i = 0; i < len; i++) {
            assertTrue(Float.isFinite(l[i]) && Float.isFinite(r[i]));
            assertTrue(Math.abs(l[i]) <= 2.0f && Math.abs(r[i]) <= 2.0f, "Reverb blew up at frame " + i);
        }

        double earlyRms = rms(l, sr / 10, sr / 5);       // 0.1s..0.3s
        double midRms = rms(l, sr, sr / 5);              // 1.0s..1.2s
        double lateRms = rms(l, sr * 2 + sr / 2, sr / 5); // 2.5s..2.7s

        // A single-sample Dirac impulse spreads its energy over ~72,000 samples (RT60=1.5s)
        assertTrue(earlyRms > 0.001, "Reverb must produce audible early reflections/tail, got " + earlyRms);
        assertTrue(midRms < earlyRms, "Reverb energy must decay from 0.1s to 1.0s");
        assertTrue(lateRms < midRms, "Reverb energy must decay further by 2.5s");
    }

    @Test
    void phaserPadWithPhaserAndChorusPassesMonoCompatibilityCheck() {
        // Sound Design Task §3.5: Phaser Pad + Phaser + Chorus + Reverb must not suffer severe mono cancellation
        var pad = VeridisQuoPresets.phaserPad();
        Pattern pat = Pattern.builder("pad", 3840)
                .addNote(0, 3600, 50, 0.8f)
                .addNote(0, 3600, 57, 0.8f)
                .addNote(0, 3600, 62, 0.8f)
                .addNote(0, 3600, 65, 0.8f)
                .build();

        BusDef modBus = BusDef.withEffects(0, "modulation", 1.0f, List.of(
                new EffectSpec(EffectSpec.Kind.PHASER, 6, 0.25, 250.0, 2000.0, 0.25, 0.50, 1.0 / 6.0),
                new EffectSpec(EffectSpec.Kind.CHORUS, 0.25, 18.0, 2.5, 0.22, 0.25),
                new EffectSpec(EffectSpec.Kind.REVERB, 1.5, 0.35, 0.25)
        ));

        ModuleData mod = ModuleData.builder("Phaser Mono Compat")
                .ppq(960).bpm(107.0)
                .addBus(modBus)
                .addInstrument(pad)
                .addTrack(TrackDef.of(0, "pad", "modulation", pad.id(), 8))
                .addPattern(pat)
                .addArrangement(ArrangementEntry.of(0, "pad", 0))
                .build();

        int sr = 48_000;
        WillowTrackerPlayer player = new WillowTrackerPlayer(mod, EngineConfig.defaults());
        int frames = sr * 3;
        float[] l = new float[frames];
        float[] r = new float[frames];
        player.render(l, r, 0, frames);

        // Compare mono downmix RMS against average stereo channel RMS over steady pad sustain [0.5s..2.5s]
        double stereoEnergy = 0.0;
        double monoEnergy = 0.0;
        int start = sr / 2;
        int end = (sr * 5) / 2;
        for (int i = start; i < end; i++) {
            assertTrue(Float.isFinite(l[i]) && Float.isFinite(r[i]));
            stereoEnergy += 0.5 * (l[i] * l[i] + r[i] * r[i]);
            float mono = 0.5f * (l[i] + r[i]);
            monoEnergy += mono * mono;
        }
        double monoRetention = Math.sqrt(monoEnergy / Math.max(1e-12, stereoEnergy));
        assertTrue(monoRetention > 0.65,
                "Phaser Pad mono compatibility too low (phase cancellation risk): retention=" + monoRetention);
    }

    @Test
    void peakLimiterSaturationAndCompressorBehaveWithinBounds() {
        int sr = 48_000;
        PeakLimiterEffect limiter = PeakLimiterEffect.masterDefault();
        limiter.prepare(sr, 256);

        // Silent input -> strict 0.0f
        float[] zeroL = new float[256];
        float[] zeroR = new float[256];
        limiter.process(zeroL, zeroR, 0, 256);
        for (int i = 0; i < 256; i++) {
            assertEquals(0.0f, zeroL[i]);
            assertEquals(0.0f, zeroR[i]);
        }

        // Loud 3.0f sine -> never exceeds ceiling (0.8912509f)
        float[] loudL = new float[4096];
        float[] loudR = new float[4096];
        for (int i = 0; i < 4096; i++) {
            loudL[i] = 3.0f * (float) Math.sin(2.0 * Math.PI * 220.0 * i / sr);
            loudR[i] = loudL[i];
        }
        limiter.process(loudL, loudR, 0, 4096);
        for (int i = 0; i < 4096; i++) {
            assertTrue(Math.abs(loudL[i]) <= 0.891251f, "Limiter exceeded ceiling: " + loudL[i]);
        }

        // Compressor reduces loud signal relative to quiet signal
        CompressorEffect comp = new CompressorEffect(-20.0f, 4.0f, 2.0f, 50.0f, 0.0f);
        comp.prepare(sr, 256);
        double loudGain = measureEffectSineGain(comp, 440.0, sr);
        assertTrue(loudGain < 0.45, "Compressor should reduce 0 dBFS sine above -20 dB threshold, got " + loudGain);

        // Saturation adds warm RMS density while strictly keeping sample peak <= 1.0
        SaturationEffect sat = SaturationEffect.subtleWarmth();
        sat.prepare(sr, 256);
        double satRmsGain = measureEffectSineGain(sat, 110.0, sr);
        assertTrue(satRmsGain > 0.5 && satRmsGain <= 1.25, "Unexpected saturation RMS gain: " + satRmsGain);
    }

    @Test
    void fullDspChainAllocatesZeroBytesInSteadyState() {
        ThreadMXBean bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        int sr = 48_000;
        int block = 256;
        AudioEffect[] chain = {
                new SvfFilterEffect(TptSvfFilter.Mode.LPF12, 2400.0f, 1.2f),
                new ChorusEffect(0.35f, 18.0f, 2.5f, 0.25f),
                PhaserEffect.veridisQuoPadDefault(),
                StereoDelayEffect.bpmSynced(107.0, 0.5, 0.75, 0.35f, 5000.0f, 0.25f, true),
                FdnReverbEffect.defaultRoom(0.25f),
                BiquadEqEffect.hpf(80.0f),
                SaturationEffect.subtleWarmth(),
                CompressorEffect.rhythmGlue(),
                new StereoWidthEffect(1.1f),
                PeakLimiterEffect.masterDefault()
        };
        for (AudioEffect fx : chain) {
            fx.prepare(sr, block);
        }

        float[] l = new float[block];
        float[] r = new float[block];
        for (int iter = 0; iter < 300; iter++) {
            for (int i = 0; i < block; i++) {
                l[i] = (float) Math.sin(2.0 * Math.PI * 220.0 * (iter * block + i) / sr) * 0.4f;
                r[i] = l[i];
            }
            for (AudioEffect fx : chain) {
                fx.process(l, r, 0, block);
            }
        }

        long before = bean.getCurrentThreadAllocatedBytes();
        for (int iter = 0; iter < 200; iter++) {
            for (int i = 0; i < block; i++) {
                l[i] = (float) Math.sin(2.0 * Math.PI * 220.0 * (iter * block + i) / sr) * 0.4f;
                r[i] = l[i];
            }
            for (AudioEffect fx : chain) {
                fx.process(l, r, 0, block);
            }
        }
        long after = bean.getCurrentThreadAllocatedBytes();
        assertEquals(0L, after - before, "DSP effect chain allocated bytes in steady state: " + (after - before));
    }

    private static double measureEffectSineGain(AudioEffect fx, double freqHz, int sr) {
        int total = 8192;
        float[] l = new float[total];
        float[] r = new float[total];
        for (int i = 0; i < total; i++) {
            l[i] = (float) Math.sin(2.0 * Math.PI * freqHz * i / sr);
            r[i] = l[i];
        }
        fx.process(l, r, 0, total);
        return rms(l, total / 2, total / 2) * Math.sqrt(2.0);
    }

    private static double rms(float[] buf, int offset, int len) {
        double sumSq = 0.0;
        for (int i = offset; i < offset + len; i++) {
            sumSq += buf[i] * buf[i];
        }
        return Math.sqrt(sumSq / len);
    }

    private static int findPeakIndex(float[] buf, int start, int end) {
        int best = start;
        float bestVal = -1.0f;
        for (int i = start; i < end; i++) {
            float v = Math.abs(buf[i]);
            if (v > bestVal) {
                bestVal = v;
                best = i;
            }
        }
        return best;
    }
}
