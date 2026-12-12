package willow.music.tracker.tools;

import willow.music.tracker.api.CompiledModule;
import willow.music.tracker.api.RuntimeConfig;
import willow.music.tracker.api.TrackerCompiler;
import willow.music.tracker.api.TrackerEngine;
import willow.music.tracker.api.TrackerPlayer;
import willow.music.tracker.codec.WtkCodec;
import willow.music.tracker.core.sequencer.ModuleData;
import willow.music.tracker.examples.OriginalDemoSong;
import willow.music.tracker.io.WavWriter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Headless WillowTracker CLI for rendering self-contained WTK modules, converting between
 * {@code .wtk} and {@code .wtk.txt}, and exporting original example modules (M2 §4.1).
 */
public final class WillowTrackerCliMain {

    private WillowTrackerCliMain() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length == 0) {
            printUsage();
            return;
        }
        switch (args[0]) {
            case "render" -> {
                if (args.length < 3) { printUsage(); return; }
                renderWtkToWav(Path.of(args[1]), Path.of(args[2]), RuntimeConfig.defaults());
            }
            case "text-to-wtk" -> {
                if (args.length < 3) { printUsage(); return; }
                ModuleData mod = WtkCodec.decodeText(Files.readString(Path.of(args[1]), StandardCharsets.UTF_8));
                Files.write(Path.of(args[2]), WtkCodec.encode(mod, true));
            }
            case "wtk-to-text" -> {
                if (args.length < 3) { printUsage(); return; }
                ModuleData mod = WtkCodec.decode(Files.readAllBytes(Path.of(args[1])));
                Files.writeString(Path.of(args[2]), WtkCodec.encodeText(mod), StandardCharsets.UTF_8);
            }
            case "export-original" -> {
                if (args.length < 2) { printUsage(); return; }
                ModuleData orig = OriginalDemoSong.create(true);
                Path out = Path.of(args[1]);
                if (out.getParent() != null) Files.createDirectories(out.getParent());
                Files.write(out, WtkCodec.encode(orig, true));
            }
            default -> printUsage();
        }
    }

    public static float[][] renderWtkBytes(byte[] wtkBytes, RuntimeConfig config, double tailSeconds) throws IOException {
        ModuleData module = WtkCodec.decode(wtkBytes);
        CompiledModule compiled = TrackerCompiler.compile(module, config);
        TrackerPlayer player = TrackerEngine.create(compiled, config);
        long endFrame = compiled.timeline().tempoMap().tickToFrame(module.lengthTicks());
        int totalFrames = Math.toIntExact(endFrame + Math.round(tailSeconds * config.sampleRate()));
        float[] left = new float[totalFrames];
        float[] right = new float[totalFrames];
        int block = config.internalBlockSize();
        for (int pos = 0; pos < totalFrames; pos += block) {
            player.render(left, right, pos, Math.min(block, totalFrames - pos));
        }
        return new float[][]{left, right};
    }

    public static void renderWtkToWav(Path inputWtk, Path outputWav, RuntimeConfig config) throws IOException {
        float[][] pcm = renderWtkBytes(Files.readAllBytes(inputWtk), config, 2.0);
        if (outputWav.getParent() != null) Files.createDirectories(outputWav.getParent());
        WavWriter.writePcm16(outputWav, pcm[0], pcm[1], pcm[0].length, config.sampleRate());
    }

    private static void printUsage() {
        System.out.println("Usage:");
        System.out.println("  render <input.wtk> <output.wav>");
        System.out.println("  text-to-wtk <input.wtk.txt> <output.wtk>");
        System.out.println("  wtk-to-text <input.wtk> <output.wtk.txt>");
        System.out.println("  export-original <output.wtk>");
    }
}
