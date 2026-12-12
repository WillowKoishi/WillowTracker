package willow.music.tracker.model;

import willow.music.tracker.core.dsp.EffectSpec;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static willow.music.tracker.model.ParameterSpec.ParameterScope.*;
import static willow.music.tracker.model.ParameterSpec.ScaleType.*;
import static willow.music.tracker.model.ParameterSpec.UpdatePolicy.*;

/**
 * Central catalog of standard parameter descriptors across Tracks, Buses, Effects, and Master (M3).
 */
public final class ParameterRegistry {

    public static final String TRACK_GAIN = "track.gain";
    public static final String TRACK_PAN = "track.pan";
    public static final String TRACK_FILTER_CUTOFF = "filter.cutoff";
    public static final String BUS_GAIN = "bus.gain";
    public static final String BUS_WIDTH = "bus.width";
    public static final String EFFECT_WET = "effect.wet";
    public static final String MASTER_HEADROOM = "master.headroom";
    public static final String MASTER_LIMITER_CEILING = "master.limiter.ceiling";

    private static final Map<String, ParameterSpec> SPECS;

    static {
        Map<String, ParameterSpec> m = new LinkedHashMap<>();
        register(m, ParameterSpec.continuous(
                TRACK_GAIN, "轨道增益", "", TRACK, 0.0, 2.0, 1.0, LINEAR, true, 6.0, REALTIME_SMOOTHED));
        register(m, ParameterSpec.continuous(
                TRACK_PAN, "轨道声像", "", TRACK, -1.0, 1.0, 0.0, LINEAR, true, 6.0, REALTIME_SMOOTHED));
        register(m, ParameterSpec.continuous(
                TRACK_FILTER_CUTOFF, "滤波器截止频率", "Hz", TRACK, 20.0, 20_000.0, 2000.0, LOGARITHMIC, true, 6.0, REALTIME_SMOOTHED));
        register(m, ParameterSpec.continuous(
                BUS_GAIN, "总线增益", "", BUS, 0.0, 2.0, 1.0, LINEAR, true, 6.0, REALTIME_SMOOTHED));
        register(m, ParameterSpec.continuous(
                BUS_WIDTH, "总线立体声宽度", "", BUS, 0.0, 2.0, 1.0, LINEAR, true, 6.0, REALTIME_SMOOTHED));
        register(m, ParameterSpec.continuous(
                EFFECT_WET, "效果器干湿比", "", EFFECT, 0.0, 1.0, 0.25, LINEAR, true, 6.0, REALTIME_SMOOTHED));
        register(m, ParameterSpec.continuous(
                MASTER_HEADROOM, "母带余量增益", "", MASTER, 0.0, 4.0, ModelDefaults.DEFAULT_MASTER_HEADROOM_GAIN,
                LINEAR, false, 0.0, RECOMPILE_REQUIRED));
        register(m, ParameterSpec.continuous(
                MASTER_LIMITER_CEILING, "母带限幅上限", "", MASTER, 0.05, 1.0, ModelDefaults.DEFAULT_MASTER_LIMITER_CEILING,
                LINEAR, false, 0.0, RECOMPILE_REQUIRED));
        SPECS = Collections.unmodifiableMap(m);
    }

    private static void register(Map<String, ParameterSpec> map, ParameterSpec spec) {
        map.put(spec.id(), spec);
    }

    private ParameterRegistry() {
    }

    public static Optional<ParameterSpec> find(String parameterId) {
        return Optional.ofNullable(SPECS.get(parameterId));
    }

    public static ParameterSpec require(String parameterId) {
        ParameterSpec spec = SPECS.get(parameterId);
        if (spec == null) {
            throw new IllegalArgumentException("Unknown parameterId: " + parameterId);
        }
        return spec;
    }

    public static Collection<ParameterSpec> all() {
        return SPECS.values();
    }

    public static List<ParameterSpec> byScope(ParameterSpec.ParameterScope scope) {
        return SPECS.values().stream().filter(p -> p.scope() == scope).toList();
    }

    /**
     * Returns ordered parameter metadata for an {@link EffectSpec.Kind} to drive generic UI editors.
     */
    public static List<ParameterSpec> forEffectKind(EffectSpec.Kind kind) {
        return switch (kind) {
            case HPF -> List.of(
                    ParameterSpec.continuous("hpf.freq", "高通截止", "Hz", EFFECT, 20, 20000, 120, LOGARITHMIC, false, 0, RECOMPILE_REQUIRED));
            case LPF -> List.of(
                    ParameterSpec.continuous("lpf.freq", "低通截止", "Hz", EFFECT, 20, 20000, 8000, LOGARITHMIC, false, 0, RECOMPILE_REQUIRED));
            case PEAK -> List.of(
                    ParameterSpec.continuous("peak.freq", "中心频率", "Hz", EFFECT, 20, 20000, 1000, LOGARITHMIC, false, 0, RECOMPILE_REQUIRED),
                    ParameterSpec.continuous("peak.q", "品质因数 Q", "", EFFECT, 0.1, 12.0, 1.0, LINEAR, false, 0, RECOMPILE_REQUIRED),
                    ParameterSpec.continuous("peak.gainDb", "增益", "dB", EFFECT, -24.0, 24.0, 0.0, LINEAR, false, 0, RECOMPILE_REQUIRED));
            case CHORUS -> List.of(
                    ParameterSpec.continuous("chorus.rateHz", "LFO 速率", "Hz", EFFECT, 0.05, 10.0, 0.25, LOGARITHMIC, false, 0, RECOMPILE_REQUIRED),
                    ParameterSpec.continuous("chorus.baseDelayMs", "基础延迟", "ms", EFFECT, 2.0, 50.0, 16.0, LINEAR, false, 0, RECOMPILE_REQUIRED),
                    ParameterSpec.continuous("chorus.depthMs", "调制深度", "ms", EFFECT, 0.0, 49.5, 2.0, LINEAR, false, 0, RECOMPILE_REQUIRED),
                    ParameterSpec.continuous(EFFECT_WET, "干湿比", "", EFFECT, 0.0, 1.0, 0.25, LINEAR, true, 6.0, REALTIME_SMOOTHED),
                    ParameterSpec.continuous("chorus.stereoPhase", "立体声相位差", "cyc", EFFECT, 0.0, 0.5, 0.25, LINEAR, false, 0, RECOMPILE_REQUIRED));
            case BPM_DELAY -> List.of(
                    ParameterSpec.continuous("delay.bpm", "同步 BPM", "BPM", EFFECT, 20.0, 400.0, 120.0, LINEAR, false, 0, RECOMPILE_REQUIRED),
                    ParameterSpec.continuous("delay.beatsLeft", "左声道拍长", "beats", EFFECT, 0.01, 4.0, 0.75, LINEAR, false, 0, RECOMPILE_REQUIRED),
                    ParameterSpec.continuous("delay.beatsRight", "右声道拍长", "beats", EFFECT, 0.01, 4.0, 0.50, LINEAR, false, 0, RECOMPILE_REQUIRED),
                    ParameterSpec.continuous("delay.feedback", "反馈", "", EFFECT, 0.0, 0.90, 0.30, LINEAR, false, 0, RECOMPILE_REQUIRED),
                    ParameterSpec.continuous("delay.dampingHz", "阻尼滤波", "Hz", EFFECT, 200.0, 20000.0, 6000.0, LOGARITHMIC, false, 0, RECOMPILE_REQUIRED),
                    ParameterSpec.continuous(EFFECT_WET, "干湿比", "", EFFECT, 0.0, 1.0, 0.20, LINEAR, true, 6.0, REALTIME_SMOOTHED),
                    new ParameterSpec("delay.pingPong", "乒乓模式", "", EFFECT, 0, 1, 1, 1, BOOLEAN, false, 0, RECOMPILE_REQUIRED, List.of("关", "开")));
            case REVERB -> List.of(
                    ParameterSpec.continuous("reverb.decaySec", "衰减时间", "s", EFFECT, 0.1, 10.0, 2.5, LOGARITHMIC, false, 0, RECOMPILE_REQUIRED),
                    ParameterSpec.continuous("reverb.damping", "高频阻尼", "", EFFECT, 0.05, 0.90, 0.30, LINEAR, false, 0, RECOMPILE_REQUIRED),
                    ParameterSpec.continuous(EFFECT_WET, "干湿比", "", EFFECT, 0.0, 1.0, 0.25, LINEAR, true, 6.0, REALTIME_SMOOTHED));
            case PHASER -> List.of(
                    new ParameterSpec("phaser.stages", "级数", "", EFFECT, 4, 8, 6, 2, DISCRETE, false, 0, RECOMPILE_REQUIRED, List.of("4", "6", "8")),
                    ParameterSpec.continuous("phaser.rateHz", "LFO 速率", "Hz", EFFECT, 0.02, 15.0, 0.25, LOGARITHMIC, false, 0, RECOMPILE_REQUIRED),
                    ParameterSpec.continuous("phaser.minHz", "最低频率", "Hz", EFFECT, 40.0, 10000.0, 250.0, LOGARITHMIC, false, 0, RECOMPILE_REQUIRED),
                    ParameterSpec.continuous("phaser.maxHz", "最高频率", "Hz", EFFECT, 50.0, 16000.0, 2400.0, LOGARITHMIC, false, 0, RECOMPILE_REQUIRED),
                    ParameterSpec.continuous("phaser.feedback", "反馈", "", EFFECT, -0.85, 0.85, 0.35, LINEAR, false, 0, RECOMPILE_REQUIRED),
                    ParameterSpec.continuous(EFFECT_WET, "干湿比", "", EFFECT, 0.0, 1.0, 0.45, LINEAR, true, 6.0, REALTIME_SMOOTHED),
                    ParameterSpec.continuous("phaser.stereoPhase", "立体声相位", "cyc", EFFECT, 0.0, 0.5, 0.16, LINEAR, false, 0, RECOMPILE_REQUIRED));
            case SATURATION -> List.of(
                    ParameterSpec.continuous("sat.drive", "驱动量", "", EFFECT, 1.0, 10.0, 1.4, LINEAR, false, 0, RECOMPILE_REQUIRED),
                    ParameterSpec.continuous(EFFECT_WET, "干湿比", "", EFFECT, 0.0, 1.0, 0.30, LINEAR, true, 6.0, REALTIME_SMOOTHED),
                    new ParameterSpec("sat.oversample2x", "2x 过采样", "", EFFECT, 0, 1, 1, 1, BOOLEAN, false, 0, RECOMPILE_REQUIRED, List.of("关", "开")));
            case BALANCE -> List.of(
                    ParameterSpec.continuous("balance.pan", "能量平衡", "", EFFECT, -0.95, 0.95, 0.0, LINEAR, false, 0, RECOMPILE_REQUIRED));
            case ROOM -> List.of(
                    ParameterSpec.continuous("room.decaySec", "衰减时间", "s", EFFECT, 0.1, 10.0, 1.8, LOGARITHMIC, false, 0, RECOMPILE_REQUIRED),
                    ParameterSpec.continuous("room.damping", "高频阻尼", "", EFFECT, 0.05, 0.90, 0.30, LINEAR, false, 0, RECOMPILE_REQUIRED),
                    ParameterSpec.continuous(EFFECT_WET, "干湿比", "", EFFECT, 0.0, 1.0, 0.25, LINEAR, true, 6.0, REALTIME_SMOOTHED),
                    ParameterSpec.continuous("room.predelayMs", "预延迟", "ms", EFFECT, 0.0, 100.0, 12.0, LINEAR, false, 0, RECOMPILE_REQUIRED),
                    ParameterSpec.continuous("room.earlyLevel", "早期反射", "", EFFECT, 0.0, 1.0, 0.40, LINEAR, false, 0, RECOMPILE_REQUIRED),
                    ParameterSpec.continuous("room.size", "房间尺度", "", EFFECT, 0.3, 3.0, 1.0, LINEAR, false, 0, RECOMPILE_REQUIRED),
                    ParameterSpec.continuous("room.spread", "立体声扩散", "", EFFECT, 0.0, 1.0, 0.65, LINEAR, false, 0, RECOMPILE_REQUIRED));
        };
    }
}
