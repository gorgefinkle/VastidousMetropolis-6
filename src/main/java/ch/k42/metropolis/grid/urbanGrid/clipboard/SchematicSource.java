package ch.k42.metropolis.grid.urbanGrid.clipboard;

import java.io.File;
import java.util.Objects;

/**
 * A pristine pre-rotation schematic and the original JSON config that owns it.
 * PlotWorld consumes these sources directly; normal city generation continues
 * to use the directional files written into plugins/Metropolis/cache.
 */
public record SchematicSource(File schematicFile, File configFile) {
    public SchematicSource {
        Objects.requireNonNull(schematicFile, "schematicFile");
        Objects.requireNonNull(configFile, "configFile");
    }

    public String originalFileName() {
        return schematicFile.getName();
    }
}
