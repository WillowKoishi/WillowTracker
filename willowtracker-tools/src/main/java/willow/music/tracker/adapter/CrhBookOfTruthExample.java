package willow.music.tracker.adapter;

import willow.music.tracker.api.BusHandle;
import willow.music.tracker.api.CompiledModule;
import willow.music.tracker.api.RuntimeConfig;
import willow.music.tracker.api.TrackerCompiler;
import willow.music.tracker.api.TrackerEngine;
import willow.music.tracker.api.TrackerPlayer;
import willow.music.tracker.core.sequencer.ModuleData;
import willow.music.tracker.examples.OriginalDemoSong;

import java.util.EnumMap;
import java.util.Map;

/**
 * Host integration example demonstrating the "Book of Truth" five-law interactive mixing protocol
 * (Taskbook §7.3): host-side law toggles smoothly fade each corresponding isolated Bus over 500 ms
 * via stable {@link BusHandle} IDs without restarting playback or leaking DSP tails, achieving
 * strict 0.0f output when all 5 are muted.
 *
 * <p>Note: Domain-specific law semantics live exclusively in the host adapter — never inside Core.
 */
public final class CrhBookOfTruthExample {

    /** Example host-side physical law groups mapped to stable bus IDs. */
    public enum PhysicalLawGroup {
        LAW_GROUP_1("melody"),
        LAW_GROUP_2("harmony"),
        LAW_GROUP_3("bass"),
        LAW_GROUP_4("modulation"),
        LAW_GROUP_5("rhythm");

        private final String busId;

        PhysicalLawGroup(String busId) {
            this.busId = busId;
        }

        public String busName() {
            return busId;
        }
    }

    public static final float DEFAULT_FADE_MS = 500.0f;

    private final TrackerPlayer player;
    private final Map<PhysicalLawGroup, BusHandle> busHandles = new EnumMap<>(PhysicalLawGroup.class);
    private final Map<PhysicalLawGroup, Boolean> modifiedFlags = new EnumMap<>(PhysicalLawGroup.class);

    public CrhBookOfTruthExample(TrackerPlayer player) {
        this.player = player;
        for (PhysicalLawGroup g : PhysicalLawGroup.values()) {
            modifiedFlags.put(g, false);
            busHandles.put(g, player.bus(g.busName()));
        }
    }

    /**
     * Called by host game logic whenever a physical law group is modified or restored to default.
     * Safe to invoke from the game/UI thread (lock-free SPSC command queue).
     */
    public void onLawGroupModified(PhysicalLawGroup group, boolean isModified) {
        modifiedFlags.put(group, isModified);
        float targetGain = isModified ? 0.0f : 1.0f;
        busHandles.get(group).setHostGain(targetGain, DEFAULT_FADE_MS);
    }

    public boolean areAllLawsModified() {
        for (boolean modified : modifiedFlags.values()) {
            if (!modified) return false;
        }
        return true;
    }

    public static void main(String[] args) {
        RuntimeConfig cfg = RuntimeConfig.defaults();
        ModuleData module = OriginalDemoSong.create(true);
        CompiledModule compiled = TrackerCompiler.compile(module, cfg);
        TrackerPlayer player = TrackerEngine.create(compiled, cfg);
        CrhBookOfTruthExample controller = new CrhBookOfTruthExample(player);

        int sr = cfg.sampleRate();
        float[] l = new float[256];
        float[] r = new float[256];

        // 1. Play 1s with all 5 laws default
        renderSeconds(player, l, r, sr, 1.0);
        System.out.println("Initial frame: " + player.getCurrentSampleFrame());

        // 2. Modify all 5 law groups -> 500 ms smooth fade out
        for (PhysicalLawGroup g : PhysicalLawGroup.values()) {
            controller.onLawGroupModified(g, true);
        }
        renderSeconds(player, l, r, sr, 0.6);

        // 3. Verify strict 0.0f silence while sequencer keeps advancing
        float maxDuringSilence = renderSeconds(player, l, r, sr, 0.5);
        System.out.printf("All 5 laws modified -> max sample amplitude = %.8f (strict zero expected)%n", maxDuringSilence);

        // 4. Restore Law 1 & Law 2 -> smooth fade back in without restarting song
        controller.onLawGroupModified(PhysicalLawGroup.LAW_GROUP_1, false);
        controller.onLawGroupModified(PhysicalLawGroup.LAW_GROUP_2, false);
        float resumedPeak = renderSeconds(player, l, r, sr, 0.6);
        System.out.printf("Restored melody+harmony -> peak = %.4f at frame %d (no restart)%n",
                resumedPeak, player.getCurrentSampleFrame());
    }

    private static float renderSeconds(TrackerPlayer player, float[] l, float[] r, int sr, double sec) {
        int blocks = (int) Math.ceil((sr * sec) / l.length);
        float peak = 0.0f;
        for (int b = 0; b < blocks; b++) {
            player.render(l, r, 0, l.length);
            for (int i = 0; i < l.length; i++) {
                peak = Math.max(peak, Math.max(Math.abs(l[i]), Math.abs(r[i])));
            }
        }
        return peak;
    }
}
