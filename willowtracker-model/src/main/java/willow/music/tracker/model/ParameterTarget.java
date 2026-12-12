package willow.music.tracker.model;

import willow.music.tracker.core.instrument.ParamValidation;

import java.util.Objects;

/**
 * Stable, ID-based object and parameter addressing for automation and real-time control (M3 §5.2).
 *
 * <p>References tracks, buses, and effects by stable persistent IDs rather than volatile list indices,
 * ensuring reordering or renaming display labels never breaks bindings.
 */
public record ParameterTarget(
        ParameterSpec.ParameterScope scope,
        String targetId,
        String effectId,
        String parameterId) {

    public ParameterTarget {
        Objects.requireNonNull(scope, "scope");
        if (scope != ParameterSpec.ParameterScope.MASTER) {
            ParamValidation.requireNonBlank("targetId", targetId);
        } else {
            targetId = targetId == null ? "master" : targetId;
        }
        effectId = effectId == null ? "" : effectId.trim();
        if (scope == ParameterSpec.ParameterScope.EFFECT && effectId.isEmpty()) {
            throw new IllegalArgumentException("EFFECT scope requires non-blank effectId");
        }
        ParamValidation.requireNonBlank("parameterId", parameterId);
    }

    public static ParameterTarget track(String trackId, String parameterId) {
        return new ParameterTarget(ParameterSpec.ParameterScope.TRACK, trackId, "", parameterId);
    }

    public static ParameterTarget bus(String busId, String parameterId) {
        return new ParameterTarget(ParameterSpec.ParameterScope.BUS, busId, "", parameterId);
    }

    public static ParameterTarget effect(String busId, String effectId, String parameterId) {
        return new ParameterTarget(ParameterSpec.ParameterScope.EFFECT, busId, effectId, parameterId);
    }

    public static ParameterTarget master(String parameterId) {
        return new ParameterTarget(ParameterSpec.ParameterScope.MASTER, "master", "", parameterId);
    }

    /** Canonical string key used in text serialization and UI inspection (never parsed on audio thread). */
    public String canonicalKey() {
        return switch (scope) {
            case TRACK -> "track:" + targetId + ":" + parameterId;
            case BUS -> "bus:" + targetId + ":" + parameterId;
            case EFFECT -> "effect:" + targetId + "/" + effectId + ":" + parameterId;
            case VOICE -> "voice:" + targetId + ":" + parameterId;
            case MASTER -> "master:" + parameterId;
        };
    }

    public static ParameterTarget parseCanonical(String key) {
        ParamValidation.requireNonBlank("canonicalKey", key);
        String[] parts = key.split(":", 3);
        if (parts.length < 2) {
            throw new IllegalArgumentException("Malformed parameter target key: " + key);
        }
        return switch (parts[0]) {
            case "track" -> {
                if (parts.length != 3) throw new IllegalArgumentException("Malformed track target: " + key);
                yield track(parts[1], parts[2]);
            }
            case "bus" -> {
                if (parts.length != 3) throw new IllegalArgumentException("Malformed bus target: " + key);
                yield bus(parts[1], parts[2]);
            }
            case "effect" -> {
                if (parts.length != 3) throw new IllegalArgumentException("Malformed effect target: " + key);
                int slash = parts[1].indexOf('/');
                if (slash <= 0 || slash >= parts[1].length() - 1) {
                    throw new IllegalArgumentException("Malformed effect bus/effectId: " + key);
                }
                yield effect(parts[1].substring(0, slash), parts[1].substring(slash + 1), parts[2]);
            }
            case "master" -> master(parts[1]);
            default -> throw new IllegalArgumentException("Unknown parameter scope in key: " + key);
        };
    }
}
