package ch.k42.metropolis.grid.urbanGrid.river;

import ch.k42.metropolis.grid.urbanGrid.highway.HighwayNetwork;

/** Pure geometry checks for creek-origin separation from highway lanes. */
public final class CreekHighwayClearancePolicyProbe {
    private CreekHighwayClearancePolicyProbe() { }

    public static void main(String[] args) {
        boolean[][] cells = new boolean[24][24];
        HighwayNetwork.Mask mask = (x, z) ->
                x >= 0 && z >= 0 && x < cells.length && z < cells[0].length
                        && cells[z][x];

        // Park-plus-ring rectangle is [5..8] x [5..7].
        cells[6][9] = true;
        require(CreekHighwayClearancePolicy.nearestClearanceChunks(
                5, 5, 4, 3, mask, 3) == 1,
                "adjacent highway lane must report one chunk separation");

        cells[6][9] = false;
        cells[6][10] = true;
        require(CreekHighwayClearancePolicy.nearestClearanceChunks(
                5, 5, 4, 3, mask, 3) == 2,
                "one empty chunk between park ring and highway must report distance two");

        cells[6][10] = false;
        cells[4][9] = true;
        require(CreekHighwayClearancePolicy.nearestClearanceChunks(
                5, 5, 4, 3, mask, 3) == 1,
                "diagonal nearest highway must use Chebyshev clearance");

        cells[4][9] = false;
        cells[6][11] = true;
        require(CreekHighwayClearancePolicy.nearestClearanceChunks(
                5, 5, 4, 3, mask, 2) == 3,
                "two full empty chunk cells must satisfy a preferred clearance of three");

        cells[6][11] = false;
        require(CreekHighwayClearancePolicy.nearestClearanceChunks(
                5, 5, 4, 3, mask, 2) == 3,
                "no highway in the search radius must return the minimum proven clearance");

        boolean invalidRejected = false;
        try {
            CreekHighwayClearancePolicy.nearestClearanceChunks(5, 5, 0, 3, mask, 2);
        } catch (IllegalArgumentException expected) {
            invalidRejected = true;
        }
        require(invalidRejected, "empty park dimensions must be rejected");

        System.out.println("PASS R117 creek highway clearance: adjacency, one-chunk gap, diagonal gap and fallback threshold.");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException("FAIL R117 creek highway clearance: " + message);
    }
}
