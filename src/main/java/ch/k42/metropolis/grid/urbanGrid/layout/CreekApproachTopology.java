package ch.k42.metropolis.grid.urbanGrid.layout;

import ch.k42.metropolis.grid.urbanGrid.enums.PieceOpenness;

/**
 * Pure reciprocal-road check shared by creek approach selection and bridge pruning.
 * Neighbour masks are ordered N, E, S, W and each value is the neighbour's
 * own N/E/S/W mask. Excluded sides are normally the candidate bridge deck,
 * so the deck itself cannot masquerade as a shore road.
 */
public final class CreekApproachTopology {
    private static final int[] SIDE = {
        PieceOpenness.N, PieceOpenness.E, PieceOpenness.S, PieceOpenness.W
    };

    private CreekApproachTopology() { }

    public static boolean hasReciprocalRoadNeighbour(int currentMask, int[] neighbourMasks, int excludedSides) {
        if (neighbourMasks == null || neighbourMasks.length != 4 || currentMask <= 0) return false;
        for (int i = 0; i < 4; i++) {
            int side = SIDE[i];
            if ((excludedSides & side) != 0 || (currentMask & side) == 0) continue;
            if ((neighbourMasks[i] & PieceOpenness.opposite(side)) != 0) return true;
        }
        return false;
    }
}
