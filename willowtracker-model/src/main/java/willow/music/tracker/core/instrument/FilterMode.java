package willow.music.tracker.core.instrument;

/**
 * Pure declarative filter mode enum for voice and instrument definitions (Model layer).
 * Independent of Core's runtime {@code TptSvfFilter} implementation.
 */
public enum FilterMode {
    NONE(0),
    LPF12(1),
    LPF24(2),
    HPF12(3),
    BPF12(4),
    NOTCH12(5);

    private final int wireId;

    FilterMode(int wireId) {
        this.wireId = wireId;
    }

    public int wireId() {
        return wireId;
    }

    public static FilterMode fromWireId(int wireId) {
        for (FilterMode mode : values()) {
            if (mode.wireId == wireId) {
                return mode;
            }
        }
        throw new IllegalArgumentException("Unknown FilterMode wireId: " + wireId);
    }
}
