package ch.k42.metropolis.grid.urbanGrid.river;

/**
 * Acceptance and deterministic quality ordering for creek-origin placements.
 * A candidate is eligible only after it leaves enough clear cross-axis space
 * for a complete district and its street beside the creek. Highway proximity
 * is a bounded preference among eligible placements, never a substitute for
 * the district-fit check.
 */
public final class CreekSitePlacementPolicy {
    private CreekSitePlacementPolicy() { }

    /** Chunks of clear district land plus one chunk for its frontage road. */
    public static int requiredParallelDistrictClearance(int minimumBlockChunks) {
        return Math.max(1, minimumBlockChunks) + 1;
    }

    public static boolean hasParallelDistrictClearance(int availableChunks, int requiredChunks) {
        return requiredChunks > 0 && availableChunks >= requiredChunks;
    }

    /** The origin-park setback is also a hard requirement; zero disables it. */
    public static boolean hasMinimumParkHighwayClearance(int availableChunks,int minimumChunks) {
        return minimumChunks<=0 || availableChunks>=minimumChunks;
    }

    /**
     * Higher is better. Route-side district room is the first priority; park
     * highway clearance is capped at its configured preference so a site is
     * not pushed needlessly farther away once it already meets that minimum.
     * More matching district sides and a shorter connection break remaining ties.
     */
    public static long qualityRank(int parallelClearanceChunks, int requiredChunks,
                                   int parkClearanceChunks, int preferredParkClearanceChunks,
                                   int matchingZoneSides, int connectionLengthChunks) {
        int route = Math.max(0, Math.min(parallelClearanceChunks,
                Math.max(1, requiredChunks) + 4));
        int park = preferredParkClearanceChunks <= 0 ? 0
                : Math.max(0, Math.min(parkClearanceChunks, preferredParkClearanceChunks));
        int sides = Math.max(0, Math.min(4, matchingZoneSides));
        int length = 4096 - Math.max(0, Math.min(4096, connectionLengthChunks));
        return ((long) route << 48)
                | ((long) park << 32)
                | ((long) sides << 28)
                | (long) length;
    }

    public static boolean better(long candidateQuality, long candidateTieRank,
                                 long currentQuality, long currentTieRank) {
        return candidateQuality > currentQuality
                || (candidateQuality == currentQuality
                && Long.compareUnsigned(candidateTieRank, currentTieRank) < 0);
    }
}
