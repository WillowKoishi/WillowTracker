package willow.music.tracker.presets;

import willow.music.tracker.core.automation.AutomationCurve;
import willow.music.tracker.core.dsp.TptSvfFilter;
import willow.music.tracker.core.instrument.*;
import willow.music.tracker.core.sequencer.ModuleData;
import java.io.*;
import java.nio.charset.StandardCharsets;

/** Continuous resonant noise layer. Only editable control points are derived from the reference. */
public final class ContinuousSweepPreset {
    public static final String ID = "vq_continuous_sweep";
    public static final double START_SECONDS = 123.0;
    private ContinuousSweepPreset() { }
    public static InstrumentDef instrument() {
        return InstrumentDef.builder(ID).name("连续共振扫频")
                .subtractivePatch(SubtractivePatchDef.builder()
                        .osc(0,SubtractivePatchDef.OscSlot.of(Waveform.NOISE,1,.5f,0,0))
                        .ampEnvelope(AdsrParams.of(1200,0,1,700))
                        .filter(FilterDef.of(TptSvfFilter.Mode.BPF12,4800,1.6f))
                        .drive(1).build())
                .gain(.5f).voiceMode(VoiceMode.MONO).build();
    }
    public static void addAutomation(ModuleData.Builder module, int track, int ppq, double bpm) {
        addAutomation(module,track,ppq,bpm,0);
    }
    public static void addAutomation(ModuleData.Builder module, int track, int ppq, double bpm, int channel) {
        var cutoff = AutomationCurve.trackFilterCutoff(track);
        var gain = AutomationCurve.trackGain(track);
        try (InputStream input=ContinuousSweepPreset.class.getResourceAsStream("veridis_quo_sweep.tsv")) {
            if (input==null) throw new IllegalStateException("Missing continuous sweep controls");
            try (BufferedReader reader=new BufferedReader(new InputStreamReader(input,StandardCharsets.UTF_8))) {
                String line;
                while ((line=reader.readLine())!=null) {
                    String text=line.trim();if(text.isEmpty()||text.startsWith("#"))continue;
                    String[] values=text.split("\\s+");
                    if(values.length!=3 && values.length!=7)throw new IllegalArgumentException("Malformed sweep control point");
                    long tick=Math.round(Double.parseDouble(values[0])*bpm/60*ppq);
                    int column=values.length==7?1+channel*2:1;
                    cutoff.log(tick,Float.parseFloat(values[column]));gain.linear(tick,Float.parseFloat(values[column+1]));
                }
            }
        } catch(IOException ex) { throw new UncheckedIOException(ex); }
        module.addAutomation(cutoff.build()).addAutomation(gain.build());
    }
}
