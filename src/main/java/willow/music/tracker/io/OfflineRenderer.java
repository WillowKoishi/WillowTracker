package willow.music.tracker.io;

import willow.music.tracker.api.EngineConfig;
import willow.music.tracker.core.WillowTrackerPlayer;
import willow.music.tracker.core.sequencer.*;
import java.nio.file.*;
import java.io.*;
import java.util.*;

/** One deterministic render pass supplies all post-FX/post-fader, pre-master-limiter stems. */
public final class OfflineRenderer {
    private OfflineRenderer() { }
    public static void render(ModuleData module, EngineConfig config, Path directory, double seconds, boolean stems) throws IOException {
        Files.createDirectories(directory);
        int block = config.internalBlockSize();
        long frames = (long) Math.ceil(seconds * config.sampleRate());
        WillowTrackerPlayer player = new WillowTrackerPlayer(module,config);
        player.setStemCaptureEnabled(stems);
        float[] l = new float[block], r = new float[block];
        float[] sumL = new float[block], sumR = new float[block];
        float[][] sl = new float[module.buses().size()][block], sr = new float[module.buses().size()][block];
        List<WavStreamWriter> writers = new ArrayList<>();
        try {
            writers.add(new WavStreamWriter(directory.resolve("full_mix.wav"),config.sampleRate(),frames,block));
            if (stems) {
                writers.add(new WavStreamWriter(directory.resolve("pre_limiter_mix.wav"),config.sampleRate(),frames,block));
                for (BusDef bus : module.buses()) writers.add(new WavStreamWriter(directory.resolve("stem_" + bus.name().replaceAll("[^a-zA-Z0-9_-]","_") + ".wav"),config.sampleRate(),frames,block));
            }
            for (long pos=0;pos<frames;pos+=block) {
                int n = (int) Math.min(block,frames-pos);
                player.render(l,r,0,n);
                writers.get(0).write(l,r,n);
                if (stems) {
                    Arrays.fill(sumL,0); Arrays.fill(sumR,0);
                    for (int b=0;b<sl.length;b++) {
                        player.copyLastBusStem(b,sl[b],sr[b],0,n);
                        for (int i=0;i<n;i++) { sumL[i]+=sl[b][i]; sumR[i]+=sr[b][i]; }
                        writers.get(b+2).write(sl[b],sr[b],n);
                    }
                    writers.get(1).write(sumL,sumR,n);
                }
            }
        } finally {
            IOException failure = null;
            for (WavStreamWriter writer : writers) {
                try { writer.close(); } catch (IOException ex) { if (failure == null) failure=ex; else failure.addSuppressed(ex); }
            }
            if (failure != null) throw failure;
        }
    }
}
