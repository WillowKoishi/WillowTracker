package willow.music.tracker.codec;

import willow.music.tracker.core.sequencer.BusDef;
import willow.music.tracker.core.sequencer.ModuleData;

import java.io.IOException;
import java.util.List;

/**
 * Unified public facade for WillowTracker binary ({@code .wtk}) and text ({@code .wtk.txt}) codecs (M2 §4.4).
 */
public final class WtkCodec {

    private WtkCodec() {
    }

    public static ModuleData decode(byte[] bytes) throws IOException {
        return BinaryModuleCodec.decode(bytes);
    }

    public static byte[] encode(ModuleData module, boolean compress) throws IOException {
        return BinaryModuleCodec.encode(module, compress);
    }

    public static boolean hasBusEffectsChunk(byte[] bytes) throws IOException {
        return BinaryModuleCodec.hasBusEffectsChunk(bytes);
    }

    /**
     * Explicit opt-in migration helper for legacy v1/v2/v3 WTK files that lack a {@code BFX1} chunk.
     * Never overrides files that already contain {@code BFX1} (including explicitly empty effect chains).
     */
    public static ModuleData decodeWithLegacyBusTemplate(byte[] bytes, List<BusDef> legacyTemplate) throws IOException {
        return BinaryModuleCodec.decodeWithLegacyBusTemplate(bytes, legacyTemplate);
    }

    public static String encodeText(ModuleData module) {
        return TextModuleCodec.encode(module);
    }

    public static ModuleData decodeText(String text) {
        return TextModuleCodec.decode(text);
    }
}
