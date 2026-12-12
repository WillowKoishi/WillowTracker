package willow.music.tracker.adapter;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

final class MacAudioQos {
    private static final boolean MAC = System.getProperty("os.name").startsWith("Mac");

    static {
        if (MAC) {
            try (InputStream input = MacAudioQos.class.getResourceAsStream("/native/libwillow_audio_qos.dylib")) {
                Path library = Files.createTempFile("willow-audio-qos-", ".dylib");
                Files.copy(input, library, StandardCopyOption.REPLACE_EXISTING);
                library.toFile().deleteOnExit();
                System.load(library.toString());
            } catch (IOException ex) {
                throw new UncheckedIOException(ex);
            }
        }
    }

    private MacAudioQos() { }

    static void raiseCurrentThread() {
        if (MAC && setInteractive() != 0) throw new IllegalStateException("Cannot set audio thread QoS");
    }

    private static native int setInteractive();
}
