package willow.music.tracker.examples;

import willow.music.tracker.api.EngineConfig;
import willow.music.tracker.core.WillowTrackerPlayer;
import willow.music.tracker.core.sequencer.ModuleData;
import willow.music.tracker.io.WavWriter;

import java.nio.file.Path;

/**
 * CLI example rendering the M1 original multi-track polyphonic demo song offline to Stereo 48 kHz WAV.
 */
public final class M1OriginalDemoMain {

    public static void main(String[] args) throws Exception {
        Path outputPath = args.length > 0
                ? Path.of(args[0])
                : Path.of("build/demos/m1_original_demo.wav");

        EngineConfig config = EngineConfig.defaults();
        ModuleData song = OriginalDemoSong.create(false);
        WillowTrackerPlayer player = new WillowTrackerPlayer(song, config);

        // Render full song + 1.0s release tail
        double seconds = (song.lengthTicks() / (double) song.ppq()) * (60.0 / 112.0) + 1.0;
        int totalFrames = (int) Math.ceil(seconds * config.sampleRate());
        float[] left = new float[totalFrames];
        float[] right = new float[totalFrames];

        int block = config.internalBlockSize();
        for (int pos = 0; pos < totalFrames; pos += block) {
            int frames = Math.min(block, totalFrames - pos);
            player.render(left, right, pos, frames);
        }

        float peak = 0.0f;
        for (int i = 0; i < totalFrames; i++) {
            peak = Math.max(peak, Math.max(Math.abs(left[i]), Math.abs(right[i])));
        }

        WavWriter.writePcm16(outputPath, left, right, totalFrames, config.sampleRate());
        System.out.printf("Rendered %s (%d frames, %.2fs @ %d Hz, peak=%.4f)%n",
                outputPath.toAbsolutePath(), totalFrames, seconds, config.sampleRate(), peak);
    }
}
