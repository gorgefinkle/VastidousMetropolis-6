package ch.k42.metropolis.commands;

import ch.k42.metropolis.grid.urbanGrid.enums.ContextType;
import java.util.List;

/**
 * PlotWorld displays one context per schematic variant. When a source config
 * lists more than one zoning context, the most urban/high-density tier wins.
 * Dense residential is folded into the ordinary residential display tier.
 */
public final class PlotworldContextPriority {
    private PlotworldContextPriority() { }

    public static ContextType preferred(List<ContextType> contexts) {
        if (contexts == null || contexts.isEmpty()) return ContextType.UNDEFINED;
        ContextType best = ContextType.UNDEFINED;
        int bestRank = Integer.MAX_VALUE;
        for (ContextType context : contexts) {
            if (context == null) continue;
            int rank = rank(context);
            if (rank < bestRank) {
                best = normalize(context);
                bestRank = rank;
            }
        }
        return best;
    }

    public static int rank(ContextType context) {
        if (context == null || context == ContextType.UNDEFINED
                || context == ContextType.DENSERESIDENTIAL_PRIMARY) return Integer.MAX_VALUE;
        // Ocean is its own BOAT catalogue, never a land zoning fallback.
        if (context == ContextType.OCEAN) return -1;
        return switch (context) {
            case HIGHRISE -> 0;
            case MIDRISE -> 1;
            case INDUSTRIAL -> 2;
            case LOWRISE -> 3;
            case RESIDENTIAL, DENSERESIDENTIAL -> 4;
            default -> 100 + context.ordinal();
        };
    }

    private static ContextType normalize(ContextType context) {
        if (context == ContextType.DENSERESIDENTIAL) return ContextType.RESIDENTIAL;
        if (context == ContextType.DENSERESIDENTIAL_PRIMARY) return ContextType.RESIDENTIAL;
        return context;
    }
}
