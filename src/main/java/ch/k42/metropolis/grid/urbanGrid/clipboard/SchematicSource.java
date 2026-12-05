package ch.k42.metropolis.grid.urbanGrid.clipboard;

import java.io.File;
import java.io.IOException;
import java.util.Objects;

/**
 * A pristine pre-rotation schematic and its original JSON config, assigned to
 * one logical PlotWorld catalogue. A physical file can appear in more than one
 * genuinely different catalogue (for example, a BUILD and a ROAD config), but
 * never more than once within the same catalogue.
 */
public record SchematicSource(File schematicFile, File configFile, String catalogueKey) {
    public SchematicSource {
        Objects.requireNonNull(schematicFile, "schematicFile");
        Objects.requireNonNull(configFile, "configFile");
        if (catalogueKey == null || catalogueKey.isBlank()) {
            throw new IllegalArgumentException("catalogueKey must be non-blank");
        }
    }

    /** Backwards-compatible constructor for callers that represent a build catalogue. */
    public SchematicSource(File schematicFile, File configFile) {
        this(schematicFile, configFile, "BUILD");
    }

    public String originalFileName() {
        return schematicFile.getName();
    }

    /** Physical file + semantic catalogue identity; allows cross-catalogue reuse only. */
    public String stableKey() throws IOException {
        return schematicFile.getCanonicalPath() + "|catalogue=" + catalogueKey;
    }
}
