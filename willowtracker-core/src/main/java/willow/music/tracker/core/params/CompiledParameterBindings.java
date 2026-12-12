package willow.music.tracker.core.params;

import willow.music.tracker.core.dsp.EffectSpec;
import willow.music.tracker.core.sequencer.BusDef;
import willow.music.tracker.core.sequencer.ModuleData;
import willow.music.tracker.core.sequencer.TrackDef;
import willow.music.tracker.model.ParameterRegistry;
import willow.music.tracker.model.ParameterSpec;
import willow.music.tracker.model.ParameterTarget;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Load/compile-time resolved parameter slot table (M3 §5.2).
 *
 * <p>Resolves stable string IDs ({@link ParameterTarget}) once during compilation into dense integer slot IDs.
 * The real-time audio thread operates exclusively on primitive arrays and slot indices — zero string parsing,
 * zero {@code Map} lookups, zero heap allocation.
 */
public final class CompiledParameterBindings {

    public static final byte KIND_TRACK_GAIN = 1;
    public static final byte KIND_TRACK_PAN = 2;
    public static final byte KIND_TRACK_CUTOFF = 3;
    public static final byte KIND_BUS_GAIN = 4;
    public static final byte KIND_BUS_WIDTH = 5;
    public static final byte KIND_EFFECT_WET = 6;

    private final byte[] kinds;
    private final int[] primaryIndices;
    private final int[] secondaryIndices;
    private final float[] defaultValues;
    private final ParameterSpec[] specs;
    private final ParameterTarget[] targets;
    private final Map<String, Integer> canonicalToSlot;

    private CompiledParameterBindings(
            byte[] kinds,
            int[] primaryIndices,
            int[] secondaryIndices,
            float[] defaultValues,
            ParameterSpec[] specs,
            ParameterTarget[] targets,
            Map<String, Integer> canonicalToSlot) {
        this.kinds = kinds;
        this.primaryIndices = primaryIndices;
        this.secondaryIndices = secondaryIndices;
        this.defaultValues = defaultValues;
        this.specs = specs;
        this.targets = targets;
        this.canonicalToSlot = canonicalToSlot;
    }

    public static CompiledParameterBindings compile(ModuleData module) {
        List<Byte> kindList = new ArrayList<>();
        List<Integer> primaryList = new ArrayList<>();
        List<Integer> secondaryList = new ArrayList<>();
        List<Float> defaultList = new ArrayList<>();
        List<ParameterSpec> specList = new ArrayList<>();
        List<ParameterTarget> targetList = new ArrayList<>();
        Map<String, Integer> lookup = new HashMap<>();

        // Track parameters
        List<TrackDef> tracks = module.tracks();
        for (int i = 0; i < tracks.size(); i++) {
            TrackDef t = tracks.get(i);
            add(kindList, primaryList, secondaryList, defaultList, specList, targetList, lookup,
                    KIND_TRACK_GAIN, i, -1, t.gain(),
                    ParameterRegistry.require(ParameterRegistry.TRACK_GAIN),
                    ParameterTarget.track(t.id(), ParameterRegistry.TRACK_GAIN));
            add(kindList, primaryList, secondaryList, defaultList, specList, targetList, lookup,
                    KIND_TRACK_PAN, i, -1, t.pan(),
                    ParameterRegistry.require(ParameterRegistry.TRACK_PAN),
                    ParameterTarget.track(t.id(), ParameterRegistry.TRACK_PAN));
            add(kindList, primaryList, secondaryList, defaultList, specList, targetList, lookup,
                    KIND_TRACK_CUTOFF, i, -1, 2000.0f,
                    ParameterRegistry.require(ParameterRegistry.TRACK_FILTER_CUTOFF),
                    ParameterTarget.track(t.id(), ParameterRegistry.TRACK_FILTER_CUTOFF));
        }

        // Bus and Effect parameters
        List<BusDef> buses = module.buses();
        for (int b = 0; b < buses.size(); b++) {
            BusDef bus = buses.get(b);
            add(kindList, primaryList, secondaryList, defaultList, specList, targetList, lookup,
                    KIND_BUS_GAIN, b, -1, bus.initialGain(),
                    ParameterRegistry.require(ParameterRegistry.BUS_GAIN),
                    ParameterTarget.bus(bus.id(), ParameterRegistry.BUS_GAIN));
            add(kindList, primaryList, secondaryList, defaultList, specList, targetList, lookup,
                    KIND_BUS_WIDTH, b, -1, 1.0f,
                    ParameterRegistry.require(ParameterRegistry.BUS_WIDTH),
                    ParameterTarget.bus(bus.id(), ParameterRegistry.BUS_WIDTH));

            List<EffectSpec> fxList = bus.effectSpecs();
            for (int e = 0; e < fxList.size(); e++) {
                EffectSpec fx = fxList.get(e);
                if (fx.kind().supportsWetModulation()) {
                    String fxId = fx.id().isEmpty() ? ("fx_" + e) : fx.id();
                    float defWet = (float) fx.parameter(fx.kind().wetParameterIndex());
                    add(kindList, primaryList, secondaryList, defaultList, specList, targetList, lookup,
                            KIND_EFFECT_WET, b, e, defWet,
                            ParameterRegistry.require(ParameterRegistry.EFFECT_WET),
                            ParameterTarget.effect(bus.id(), fxId, ParameterRegistry.EFFECT_WET));
                }
            }
        }

        int n = kindList.size();
        byte[] kinds = new byte[n];
        int[] prim = new int[n];
        int[] sec = new int[n];
        float[] defs = new float[n];
        for (int i = 0; i < n; i++) {
            kinds[i] = kindList.get(i);
            prim[i] = primaryList.get(i);
            sec[i] = secondaryList.get(i);
            defs[i] = defaultList.get(i);
        }
        return new CompiledParameterBindings(
                kinds, prim, sec, defs,
                specList.toArray(ParameterSpec[]::new),
                targetList.toArray(ParameterTarget[]::new),
                Map.copyOf(lookup));
    }

    private static void add(
            List<Byte> kindList, List<Integer> primaryList, List<Integer> secondaryList,
            List<Float> defaultList, List<ParameterSpec> specList, List<ParameterTarget> targetList,
            Map<String, Integer> lookup,
            byte kind, int primary, int secondary, float defVal,
            ParameterSpec spec, ParameterTarget target) {
        int slot = kindList.size();
        kindList.add(kind);
        primaryList.add(primary);
        secondaryList.add(secondary);
        defaultList.add(defVal);
        specList.add(spec);
        targetList.add(target);
        lookup.put(target.canonicalKey(), slot);
    }

    public int slotCount() { return kinds.length; }
    public byte kind(int slot) { return kinds[slot]; }
    public int primaryIndex(int slot) { return primaryIndices[slot]; }
    public int secondaryIndex(int slot) { return secondaryIndices[slot]; }
    public float defaultValue(int slot) { return defaultValues[slot]; }
    public ParameterSpec spec(int slot) { return specs[slot]; }
    public ParameterTarget target(int slot) { return targets[slot]; }

    /** Off-audio-thread resolution of stable {@link ParameterTarget} to integer slot (-1 if unknown). */
    public int resolveSlot(ParameterTarget target) {
        if (target == null) return -1;
        Integer slot = canonicalToSlot.get(target.canonicalKey());
        return slot != null ? slot : -1;
    }

    public int requireSlot(ParameterTarget target) {
        int slot = resolveSlot(target);
        if (slot < 0) {
            throw new IllegalArgumentException("Unbound parameter target: " + target);
        }
        return slot;
    }
}
