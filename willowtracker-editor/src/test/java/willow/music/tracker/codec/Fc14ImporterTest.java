package willow.music.tracker.codec;

import org.junit.jupiter.api.Test;
import willow.music.tracker.api.EngineConfig;
import willow.music.tracker.core.WillowTrackerPlayer;
import willow.music.tracker.core.sequencer.NoteEvent;
import willow.music.tracker.editor.EditorProjectModel;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class Fc14ImporterTest {
    @Test
    void keepsFourVoicesAndRestoresTheScriptAndHeldPitchWhenSeeking() throws Exception {
        var imported = Fc14Importer.importModule(fc14Module(), "FC14 test");
        byte[] encoded = BinaryModuleCodec.encode(imported, true);
        assertEquals(BinaryModuleCodec.FORMAT_VERSION, ByteBuffer.wrap(encoded).getShort(4));
        var module = BinaryModuleCodec.decode(encoded);
        assertEquals(4, module.tracks().size());
        assertEquals(4, module.arrangement().size());
        var notes = module.patterns().get("fc14_voice_1").events();
        assertEquals(2, notes.size(), "A transposition must keep the original note held");
        assertEquals(List.of(new NoteEvent.PitchChange(7680, 5, 0)), notes.getFirst().pitchChanges());
        assertSame(module.instruments().get("fc14_0").fc14Patch().bank(),
                module.instruments().get("fc14_1").fc14Patch().bank());

        var model = new EditorProjectModel();
        model.loadModule(module);
        var editable = model.extractNotes("fc14_voice_1");
        model.updatePatternNotes("fc14_voice_1", module.lengthTicks(), editable);
        assertEquals(notes.getFirst().pitchChanges(), model.extractNotes("fc14_voice_1").getFirst().pitchChanges());

        var config = EngineConfig.defaults();
        long target = 7920;
        int frame = (int) module.tempoMap().compile(config.sampleRate(), module.ppq()).tickToFrame(target);
        var linear = new WillowTrackerPlayer(module, config);
        float[] left = new float[frame + 256], right = new float[left.length];
        linear.render(left, right, 0, left.length);
        var seeking = new WillowTrackerPlayer(module, config);
        seeking.seekToTick(target);
        float[] resumedLeft = new float[256], resumedRight = new float[256];
        seeking.render(resumedLeft, resumedRight, 0, 256);
        float peak = 0f;
        for (float sample : resumedLeft) peak = Math.max(peak, Math.abs(sample));
        assertTrue(peak > 0.005f, "The volume script must emit sound after the seek");
        assertArrayEquals(Arrays.copyOfRange(left, frame, frame + 256), resumedLeft, 2.0e-5f);
        assertArrayEquals(Arrays.copyOfRange(right, frame, frame + 256), resumedRight, 2.0e-5f);
    }

    private static byte[] fc14Module() {
        int sequence = 180, patterns = sequence + 26, frequency = patterns + 128;
        int volume = frequency + 128, waves = volume + 128;
        byte[] data = new byte[waves + 8];
        ByteBuffer.wrap(data).put(new byte[]{'F', 'C', '1', '4'}).putInt(26)
                .putInt(patterns).putInt(128).putInt(frequency).putInt(128)
                .putInt(volume).putInt(128).putInt(waves).putInt(waves);
        data[100] = data[101] = 2;
        // Voice 1 starts a note; the other voices use a blank pattern.
        data[sequence + 3] = data[sequence + 6] = data[sequence + 9] = 1;
        data[sequence + 12] = 4;
        for (int c = 0; c < 4; c++) data[sequence + 13 + c * 3] = 1;
        data[sequence + 14] = 5;
        data[patterns] = 12;
        byte[] script = {(byte) 0xe2, 10, 0, (byte) 0xe4, 11, 0, (byte) 0xe1};
        System.arraycopy(script, 0, data, frequency, script.length);
        data[volume] = 1;
        data[volume + 5] = 32;
        data[volume + 6] = (byte) 0xea;
        data[volume + 7] = 4;
        data[volume + 8] = 4;
        data[volume + 9] = (byte) 0xe1;
        data[volume + 64] = 1;
        data[volume + 69] = (byte) 0xe1;
        byte[] pcm = {0, 64, 0, -64, 0, -64, 0, 64};
        System.arraycopy(pcm, 0, data, waves, pcm.length);
        return data;
    }
}
