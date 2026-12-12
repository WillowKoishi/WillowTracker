package willow.music.tracker.core.mixer;

import willow.music.tracker.api.EngineConfig;
import willow.music.tracker.core.dsp.EffectRegistry;
import willow.music.tracker.core.dsp.PeakLimiterEffect;
import willow.music.tracker.core.instrument.ParamValidation;
import willow.music.tracker.core.sequencer.BusDef;
import willow.music.tracker.core.sequencer.TrackDef;
import willow.music.tracker.model.RenderIntent;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Pre-allocated track-to-bus-to-master mixer implementing equal-power stereo panning,
 * isolated per-bus DSP chains, post-FX bus gain ramping, live track gain/pan updates,
 * master headroom, and safety ceiling protection.
 */
public final class MasterMixer {

    private final BusChannel[] buses;
    private final Map<String, Integer> busNameToIndex;
    private final int[] trackBusIndices;
    private final float[] trackBaseGains;
    private final float[] trackBasePans;
    private final float[] trackLeftGains;
    private final float[] trackRightGains;

    private final float[] masterLeft;
    private final float[] masterRight;
    private final float headroomGain;
    private final PeakLimiterEffect masterLimiter;

    public MasterMixer(EngineConfig config, List<BusDef> busDefs, List<TrackDef> trackDefs) {
        this(config, busDefs, trackDefs, EffectRegistry.EMPTY, RenderIntent.DEFAULT);
    }

    public MasterMixer(
            EngineConfig config,
            List<BusDef> busDefs,
            List<TrackDef> trackDefs,
            EffectRegistry effectRegistry,
            RenderIntent intent) {
        if (busDefs.size() > config.maxBuses()) {
            throw new IllegalArgumentException(
                    "Module defines " + busDefs.size() + " buses, exceeding maxBuses=" + config.maxBuses());
        }
        if (trackDefs.size() > config.maxTracks()) {
            throw new IllegalArgumentException(
                    "Module defines " + trackDefs.size() + " tracks, exceeding maxTracks=" + config.maxTracks());
        }

        this.buses = new BusChannel[busDefs.size()];
        this.busNameToIndex = new HashMap<>(busDefs.size() * 4);
        for (int i = 0; i < busDefs.size(); i++) {
            BusDef def = busDefs.get(i);
            this.buses[i] = new BusChannel(def, config.sampleRate(), config.internalBlockSize(), effectRegistry);
            this.busNameToIndex.put(def.name(), i);
            this.busNameToIndex.put(def.id(), i);
        }

        this.trackBusIndices = new int[trackDefs.size()];
        this.trackBaseGains = new float[trackDefs.size()];
        this.trackBasePans = new float[trackDefs.size()];
        this.trackLeftGains = new float[trackDefs.size()];
        this.trackRightGains = new float[trackDefs.size()];
        for (int i = 0; i < trackDefs.size(); i++) {
            TrackDef track = trackDefs.get(i);
            Integer busIdx = busNameToIndex.get(track.busName());
            if (busIdx == null) {
                throw new IllegalArgumentException("Unknown bus: " + track.busName());
            }
            this.trackBusIndices[i] = busIdx;
            this.trackBaseGains[i] = track.gain();
            this.trackBasePans[i] = track.pan();
            recomputeTrackStereoGains(i);
        }

        this.masterLeft = new float[config.internalBlockSize()];
        this.masterRight = new float[config.internalBlockSize()];
        this.headroomGain = config.masterHeadroomGain();
        float attackMs = intent != null ? intent.limiterAttackMs() : RenderIntent.DEFAULT.limiterAttackMs();
        float releaseMs = intent != null ? intent.limiterReleaseMs() : RenderIntent.DEFAULT.limiterReleaseMs();
        this.masterLimiter = new PeakLimiterEffect(config.masterLimiterCeiling(), attackMs, releaseMs);
        this.masterLimiter.prepare(config.sampleRate(), config.internalBlockSize());
    }

    private void recomputeTrackStereoGains(int i) {
        // Constant-power pan law: pan in [-1, 1] -> angle in [0, pi/2]
        double angle = (trackBasePans[i] + 1.0) * (Math.PI * 0.25);
        this.trackLeftGains[i] = (float) (Math.cos(angle) * trackBaseGains[i]);
        this.trackRightGains[i] = (float) (Math.sin(angle) * trackBaseGains[i]);
    }

    public void setTrackGain(int trackIndex, float gain) {
        if (trackIndex >= 0 && trackIndex < trackBaseGains.length && Float.isFinite(gain)) {
            trackBaseGains[trackIndex] = Math.max(0.0f, Math.min(2.0f, gain));
            recomputeTrackStereoGains(trackIndex);
        }
    }

    public void setTrackPan(int trackIndex, float pan) {
        if (trackIndex >= 0 && trackIndex < trackBasePans.length && Float.isFinite(pan)) {
            trackBasePans[trackIndex] = Math.max(-1.0f, Math.min(1.0f, pan));
            recomputeTrackStereoGains(trackIndex);
        }
    }

    public int busCount() { return buses.length; }
    public void setStemCapture(boolean enabled) { for (BusChannel bus : buses) bus.setStemCapture(enabled); }
    public void copyBusStem(int bus, float[] left, float[] right, int offset, int frames) {
        buses[bus].copyStem(left, right, offset, frames, headroomGain);
    }

    public int busIndexByName(String busIdOrName) {
        Integer idx = busNameToIndex.get(busIdOrName);
        return idx != null ? idx : -1;
    }

    public BusChannel busAt(int index) { return buses[index]; }
    public int trackBusIndex(int trackIndex) { return trackBusIndices[trackIndex]; }
    public float trackLeftGain(int trackIndex) { return trackLeftGains[trackIndex]; }
    public float trackRightGain(int trackIndex) { return trackRightGains[trackIndex]; }

    public void resetEffects() {
        for (BusChannel bus : buses) {
            bus.resetEffects();
        }
        masterLimiter.reset();
    }

    public void clearBusBuffers(int frames) {
        for (int b = 0; b < buses.length; b++) {
            buses[b].clearBuffer(frames);
        }
        Arrays.fill(masterLeft, 0, frames, 0.0f);
        Arrays.fill(masterRight, 0, frames, 0.0f);
    }

    public void mixBusesToOutput(float[] outLeft, float[] outRight, int outOffset, int frames) {
        for (int b = 0; b < buses.length; b++) {
            buses[b].processEffectsAndMixInto(masterLeft, masterRight, frames);
        }

        final float headroom = this.headroomGain;
        for (int i = 0; i < frames; i++) {
            outLeft[outOffset + i] = ParamValidation.sanitizeSample(masterLeft[i] * headroom);
            outRight[outOffset + i] = ParamValidation.sanitizeSample(masterRight[i] * headroom);
        }
        masterLimiter.process(outLeft, outRight, outOffset, frames);
    }
}
