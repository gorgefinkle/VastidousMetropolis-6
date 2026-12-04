package ch.k42.metropolis.grid.urbanGrid;

import ch.k42.metropolis.grid.urbanGrid.layout.WorldLayout;

/**
 * Creek ownership is subordinate to the immutable world plan. A validated
 * creek road may occupy an original BLOCK cell, but it may not resurrect a
 * STREET that PlanRegions has marked for dissolution.
 */
public final class CreekRoadOwnership {
    private CreekRoadOwnership() {}

    /** Preserve a creek-owned replacement only over the original city block. */
    public static boolean preservesCreekOwnedBlock(int plannedKind, boolean committedCreekRoad) {
        return committedCreekRoad && plannedKind == WorldLayout.BLOCK;
    }

    /**
     * A temporary creek branch may stop pruning only at an accepted creek
     * road, a surviving planned street, or a highway lane. A raw STREET kind
     * is insufficient: PlanRegions may have dissolved it.
     */
    public static boolean protectsFromPrune(int plannedKind, boolean survivingPlannedStreet,
                                             boolean committedCreekRoad) {
        return committedCreekRoad || survivingPlannedStreet || plannedKind == WorldLayout.LANE;
    }
}
