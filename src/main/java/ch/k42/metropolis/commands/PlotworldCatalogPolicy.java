package ch.k42.metropolis.commands;

import ch.k42.metropolis.grid.urbanGrid.enums.ContextType;
import ch.k42.metropolis.grid.urbanGrid.enums.SchematicType;
import java.util.List;

/**
 * Logical PlotWorld catalogues. The five zoning tiers form one BUILD
 * catalogue, while explicit non-BUILD schematic types and OCEAN boats remain
 * independent catalogues and therefore cannot be lost to zoning deduplication.
 */
public final class PlotworldCatalogPolicy {
    public static final String BUILD = "BUILD";
    public static final String BOAT = "BOAT";

    private PlotworldCatalogPolicy() { }

    public static String catalogueKey(SchematicType type, List<ContextType> contexts) {
        return catalogueKey(type, contexts, null);
    }

    /** A depth-tier value is itself an explicit ocean-asset declaration. */
    public static String catalogueKey(SchematicType type, List<ContextType> contexts, String depthTier) {
        if (type == null) throw new IllegalArgumentException("SchematicType is required for PlotWorld");
        if (type != SchematicType.BUILD) return "TYPE:" + type.name();
        if ((contexts != null && contexts.contains(ContextType.OCEAN))
                || (depthTier != null && !depthTier.isBlank())) return BOAT;
        return BUILD;
    }

    public static ContextType preferredContext(String catalogueKey, List<ContextType> contexts) {
        if (BOAT.equals(catalogueKey) || (contexts != null && contexts.contains(ContextType.OCEAN))) {
            return ContextType.OCEAN;
        }
        if (BUILD.equals(catalogueKey) || "TYPE:FILLER".equals(catalogueKey)) {
            return PlotworldContextPriority.preferred(contexts);
        }
        return ContextType.UNDEFINED;
    }
}
