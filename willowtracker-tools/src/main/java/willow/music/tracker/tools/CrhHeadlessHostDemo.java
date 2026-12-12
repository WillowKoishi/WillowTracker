package willow.music.tracker.tools;

import willow.music.tracker.api.BusHandle;
import willow.music.tracker.api.CompiledModule;
import willow.music.tracker.api.RuntimeConfig;
import willow.music.tracker.api.TrackerCompiler;
import willow.music.tracker.api.TrackerEngine;
import willow.music.tracker.api.TrackerPlayer;
import willow.music.tracker.codec.WtkCodec;
import willow.music.tracker.core.sequencer.ModuleData;
import willow.music.tracker.examples.OriginalDemoSong;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Standalone headless host demonstration (Taskbook §7.3 & §7.4).
 *
 * <p>Requires ONLY {@code willowtracker-core} + {@code willowtracker-codec} (+ {@code willowtracker-model}):
 * zero Swing, zero JavaSound, zero JNI, zero song-specific Java code.
 * Loads self-contained {@code .wtk} bytes, compiles once, renders stereo Float32 PCM,
 * and exercises stable {@link BusHandle} smooth fades to strict {@code 0.0f} silence and recovery.
 */
public final class CrhHeadlessHostDemo {

    private CrhHeadlessHostDemo() {
    }

    public record DemoSummary(
            long framesRendered,
            float initialPeak,
            float allMutedPeak,
            long frameAfterMutedSpan,
            float restoredPeak) {
    }

    public static DemoSummary runFromWtkBytes(byte[] wtkBytes, RuntimeConfig runtimeConfig) throws IOException {
        ModuleData module = WtkCodec.decode(wtkBytes);
        CompiledModule compiled = TrackerCompiler.compile(module, runtimeConfig);
        TrackerPlayer player = TrackerEngine.create(compiled, runtimeConfig);
        player.play();

        int sr = runtimeConfig.sampleRate();
        int block = runtimeConfig.internalBlockSize();
        float[] left = new float[block];
        float[] right = new float[block];

        // 1. Render 1.0s with all buses active
        float initialPeak = renderSeconds(player, left, right, sr, 1.0);

        // 2. Smoothly fade out all buses by stable bus ID over 500ms (Book of Truth protocol)
        List<BusHandle> handles = module.buses().stream()
                .map(b -> player.bus(b.id()))
                .toList();
        for (BusHandle h : handles) {
            h.setHostGain(0.0f, 500.0f);
        }
        renderSeconds(player, left, right, sr, 0.55);

        // 3. Verify strict 0.0f output while sequencer timeline continues advancing
        long beforeSilence = player.getCurrentSampleFrame();
        float mutedPeak = renderSeconds(player, left, right, sr, 0.35);
        long afterSilence = player.getCurrentSampleFrame();
        if (afterSilence <= beforeSilence) {
            throw new IllegalStateException("Sequencer timeline failed to advance while all buses were muted");
        }

        // 4. Smoothly fade first two buses back in without restarting song
        for (int i = 0; i < Math.min(2, handles.size()); i++) {
            handles.get(i).setHostGain(1.0f, 500.0f);
        }
        float restoredPeak = renderSeconds(player, left, right, sr, 0.60);

        return new DemoSummary(player.getCurrentSampleFrame(), initialPeak, mutedPeak, afterSilence, restoredPeak);
    }

    private static float renderSeconds(TrackerPlayer player, float[] l, float[] r, int sr, double sec) {
        int remaining = (int) Math.ceil(sr * sec);
        float peak = 0.0f;
        while (remaining > 0) {
            int n = Math.min(l.length, remaining);
            player.render(l, r, 0, n);
            for (int i = 0; i < n; i++) {
                peak = Math.max(peak, Math.max(Math.abs(l[i]), Math.abs(r[i])));
            }
            remaining -= n;
        }
        return peak;
    }

    public static void main(String[] args) throws Exception {
        byte[] wtkBytes;
        if (args.length > 0) {
            wtkBytes = Files.readAllBytes(Path.of(args[0]));
        } else {
            wtkBytes = WtkCodec.encode(OriginalDemoSong.create(true), true);
        }
        DemoSummary summary = runFromWtkBytes(wtkBytes, RuntimeConfig.defaults());
        System.out.printf("HeadlessHostDemo: frames=%d initialPeak=%.4f allMutedPeak=%.8f restoredPeak=%.4f%n",
                summary.framesRendered(), summary.initialPeak(), summary.allMutedPeak(), summary.restoredPeak());
    }
}
