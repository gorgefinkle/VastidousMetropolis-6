package ch.k42.metropolis.grid.urbanGrid.layout;

import ch.k42.metropolis.grid.urbanGrid.highway.HighwayNetwork;

/**
 * Reproduces the creek-origin planning re-entry that overflowed R104:
 * the live water mask calls back into the boundary query. The
 * water-independent query must never touch that mask.
 */
public final class BoundaryStreetNoCreekRecursionProbe {
    public static void main(String[] args) {
        final WorldLayout[] layoutRef = new WorldLayout[1];
        final int[] waterMaskReads = {0};

        WorldLayout.Mask reentrantWaterMask = (x, z) -> {
            waterMaskReads[0]++;
            WorldLayout layout = layoutRef[0];
            if (layout == null) {
                throw new AssertionError("Layout reference was not installed");
            }
            // A live WaterField creek lookup eventually re-enters candidate
            // selection, which reaches this same boundary query again.
            layout.plannedBoundaryStreetAtIgnoringWater(x, z);
            return false;
        };

        long seed = 3924616395535647661L;
        // An all-blocked coastal mask yields no highway bands in the probe
        // window, ensuring line-conflict evaluation reaches its water check
        // on the old implementation instead of short-circuiting on a lane.
        HighwayNetwork noNearbyHighways = new HighwayNetwork(
                seed, 1_000_000.0, 44.0, 0.18, 1.0, 0.0,
                20, (x, z) -> true, 1
        );
        WorldLayout layout = new WorldLayout(
                noNearbyHighways, seed, 4, 12, 32, 0, 0, reentrantWaterMask
        );
        layoutRef[0] = layout;

        int[][] boundaryPoints = {
                {0, 7}, {32, 9}, {-32, -5},
                {5, 32}, {8, -32}, {-7, -64}
        };
        for (int[] point : boundaryPoints) {
            if (!layout.plannedBoundaryStreetAtIgnoringWater(point[0], point[1])) {
                throw new AssertionError("Expected unconflicted boundary street at "
                        + point[0] + "," + point[1]);
            }
        }

        if (waterMaskReads[0] != 0) {
            throw new AssertionError("Water-independent boundary query read the live water mask "
                    + waterMaskReads[0] + " time(s)");
        }
        System.out.println("PASS BoundaryStreetNoCreekRecursionProbe: "
                + boundaryPoints.length + " boundary queries made zero live-water callbacks.");
    }
}
