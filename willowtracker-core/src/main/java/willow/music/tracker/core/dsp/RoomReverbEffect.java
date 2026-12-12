package willow.music.tracker.core.dsp;

import willow.music.tracker.core.instrument.ParamValidation;
import java.util.Arrays;

/** Parametric stereo room: predelay, asymmetric early reflections and an isolated diffuse FDN tail. */
public final class RoomReverbEffect implements AudioEffect {
    private static final double[] TAP_MS={7.1,13.7,23.3,35.9,49.1,67.7};
    private static final float[] TAP_GAIN={.36f,.29f,.23f,.18f,.13f,.09f};
    private final FdnReverbEffect tail;
    private float wet;
    private final float predelayMs,earlyLevel,roomSize,spread;
    private float[] historyL,historyR,feedL,feedR,tailL,tailR,earlyL,earlyR;
    private final int[] tapL=new int[6],tapR=new int[6];
    private int write,predelay;
    public RoomReverbEffect(float decay,float damping,float wet,float predelayMs,float earlyLevel,float roomSize,float spread) {
        this.wet=ParamValidation.requireFiniteInRange("wet",wet,0,1);
        this.predelayMs=ParamValidation.requireFiniteInRange("predelayMs",predelayMs,0,100);
        this.earlyLevel=ParamValidation.requireFiniteInRange("earlyLevel",earlyLevel,0,1);
        this.roomSize=ParamValidation.requireFiniteInRange("roomSize",roomSize,.3f,3);
        this.spread=ParamValidation.requireFiniteInRange("spread",spread,0,1);
        tail=new FdnReverbEffect(decay,damping,1);
    }
    @Override
    public void setWet(float wet) {
        if (Float.isFinite(wet)) this.wet = Math.max(0.0f, Math.min(1.0f, wet));
    }

    public void prepare(int sampleRate,int maxBlockSize) {
        predelay=Math.round(predelayMs*.001f*sampleRate);
        int length=predelay+(int)Math.ceil(230*.001*sampleRate)+2;
        historyL=new float[length];historyR=new float[length];
        feedL=new float[maxBlockSize];feedR=new float[maxBlockSize];tailL=new float[maxBlockSize];tailR=new float[maxBlockSize];
        earlyL=new float[maxBlockSize];earlyR=new float[maxBlockSize];
        for(int i=0;i<6;i++) {
            tapL[i]=predelay+Math.max(1,(int)Math.round(TAP_MS[i]*roomSize*.001*sampleRate));
            tapR[i]=predelay+Math.max(1,(int)Math.round((TAP_MS[i]+(i%2==0?2.7:-1.9)*spread)*roomSize*.001*sampleRate));
        }
        tail.prepare(sampleRate,maxBlockSize);reset();
    }
    private float read(float[] ring,int delay) {
        int p=write-delay;if(p<0)p+=ring.length;return ring[p];
    }
    public void process(float[] left,float[] right,int offset,int frames) {
        for(int i=0;i<frames;i++) {
            historyL[write]=left[offset+i];historyR[write]=right[offset+i];
            feedL[i]=read(historyL,predelay);feedR[i]=read(historyR,predelay);
            tailL[i]=feedL[i];tailR[i]=feedR[i];
            float l=0,r=0;
            for(int k=0;k<6;k++) {
                float cross=.12f*spread;
                l+=(read(historyL,tapL[k])*(1-cross)+read(historyR,tapL[k])*cross)*TAP_GAIN[k];
                r+=(read(historyR,tapR[k])*(1-cross)+read(historyL,tapR[k])*cross)*TAP_GAIN[k];
            }
            earlyL[i]=l;earlyR[i]=r;
            if(++write==historyL.length)write=0;
        }
        tail.process(tailL,tailR,0,frames);
        for(int i=0;i<frames;i++) {
            float diffuseL=tailL[i]-feedL[i]*.65f,diffuseR=tailR[i]-feedR[i]*.65f;
            left[offset+i]=ParamValidation.sanitizeSample(left[offset+i]*(1-.35f*wet)+wet*(earlyL[i]*earlyLevel+diffuseL));
            right[offset+i]=ParamValidation.sanitizeSample(right[offset+i]*(1-.35f*wet)+wet*(earlyR[i]*earlyLevel+diffuseR));
        }
    }
    public void reset() {
        if(historyL!=null) { Arrays.fill(historyL,0);Arrays.fill(historyR,0); }
        write=0;tail.reset();
    }
}
