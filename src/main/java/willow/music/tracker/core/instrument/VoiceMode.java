package willow.music.tracker.core.instrument;

/**
 * Track voice allocation behavior.
 */
public enum VoiceMode {
    /** Multiple simultaneous notes up to track polyphony budget. */
    POLY,
    /** Single note per track; new note retriggers envelope and optionally glides pitch. */
    MONO,
    /** Single note per track; overlapping note glides pitch without retriggering envelope. */
    LEGATO
}
