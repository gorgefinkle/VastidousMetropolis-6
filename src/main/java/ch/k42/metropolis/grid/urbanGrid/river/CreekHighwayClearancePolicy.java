package ch.k42.metropolis.grid.urbanGrid.river;

import ch.k42.metropolis.grid.urbanGrid.highway.HighwayNetwork;

/**
 * Measures how much open chunk space separates a creek-origin park's
 * perimeter-road rectangle from the nearest highway lane.
 *
 * Distance is Chebyshev chunk distance between the two rectangles: 1 means
 * directly adjacent, 2 means one empty chunk between them, and 3 means two
 * empty chunks between them. The caller passes the park rectangle including
 * its one-chunk perimeter road.
 */
public final class CreekHighwayClearancePolicy {
    private CreekHighwayClearancePolicy() { }

    /**
     * Return the nearest highway clearance up to radius. If no highway exists
     * within the searched rings, return radius + 1 (the minimum proven
     * clearance needed by the candidate preference search).
     */
    public static int nearestClearanceChunks(int minX, int minZ, int width, int depth,
                                             HighwayNetwork.Mask highways, int radius) {
        if (width < 1 || depth < 1) {
            throw new IllegalArgumentException("park rectangle must have positive dimensions");
        }
        if (highways == null) throw new IllegalArgumentException("highway mask is required");
        if (radius < 0) throw new IllegalArgumentException("radius must be non-negative");

        int maxX = minX + width - 1;
        int maxZ = minZ + depth - 1;
        for (int distance = 1; distance <= radius; distance++) {
            int left = minX - distance;
            int right = maxX + distance;
            int north = minZ - distance;
            int south = maxZ + distance;

            for (int x = left; x <= right; x++) {
                if (highways.at(x, north) || highways.at(x, south)) return distance;
            }
            for (int z = north + 1; z < south; z++) {
                if (highways.at(left, z) || highways.at(right, z)) return distance;
            }
        }
        return radius + 1;
    }
}
