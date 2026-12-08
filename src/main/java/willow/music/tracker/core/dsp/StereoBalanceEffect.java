package willow.music.tracker.core.dsp;

import willow.music.tracker.core.instrument.ParamValidation;

/** Gentle channel-energy balance, independent of stereo width and reverb. */
public final class StereoBalanceEffect implements AudioEffect {
    private final float leftGain,rightGain;
    public StereoBalanceEffect(float balance) {
        ParamValidation.requireFiniteInRange("balance",balance,-.95f,.95f);
        leftGain=1-balance;rightGain=1+balance;
    }
    public void prepare(int sampleRate,int maxBlockSize) { }
    public void reset() { }
    public void process(float[] left,float[] right,int offset,int frames) {
        for(int i=offset;i<offset+frames;i++) { left[i]*=leftGain;right[i]*=rightGain; }
    }
}
