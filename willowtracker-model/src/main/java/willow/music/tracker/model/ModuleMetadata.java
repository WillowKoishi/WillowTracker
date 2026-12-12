package willow.music.tracker.model;

import java.util.Objects;

/**
 * Declarative song metadata persisted in WTK {@code META} chunk.
 */
public record ModuleMetadata(
        String author,
        String license,
        String projectId,
        String generatorVersion) {

    public static final ModuleMetadata EMPTY = new ModuleMetadata("", "", "", "WillowTracker-1.0");

    public ModuleMetadata {
        author = author == null ? "" : author.trim();
        license = license == null ? "" : license.trim();
        projectId = projectId == null ? "" : projectId.trim();
        generatorVersion = generatorVersion == null ? "" : generatorVersion.trim();
    }

    public boolean isEmpty() {
        return author.isEmpty() && license.isEmpty() && projectId.isEmpty()
                && (generatorVersion.isEmpty() || "WillowTracker-1.0".equals(generatorVersion));
    }

    public static ModuleMetadata of(String author, String license, String projectId) {
        return new ModuleMetadata(
                Objects.requireNonNullElse(author, ""),
                Objects.requireNonNullElse(license, ""),
                Objects.requireNonNullElse(projectId, ""),
                "WillowTracker-1.0");
    }
}
