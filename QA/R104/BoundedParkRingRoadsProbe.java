package ch.k42.metropolis.grid.urbanGrid.layout;

/** Regression for creek-park alignment against a mandatory street on the adjacent super-cell segment. */
public final class BoundedParkRingRoadsProbe {
    public static void main(String[] args) {
        int offZ = 36;
        int boundaryZ = offZ;
        int parkX = 210;
        int parkZ = boundaryZ + 2;
        int width = 12;
        int depth = 10;

        // The street is at the preceding segment's north edge. The creek
        // park's own one-chunk perimeter would otherwise create a parallel row.
        FixedParkRingRoads.RoadAt exact = (x,z) ->
                z == boundaryZ && x >= parkX && x < parkX + width;
        require(FixedParkRingRoads.parallelsNewRing(
                parkX, parkZ, width, depth, exact),
                "unshifted ring must detect the adjacent-segment road");

        int[] aligned = FixedParkRingRoads.alignToExistingRoad(
                parkX, parkZ, width, depth, exact);
        require(aligned[0] == parkX && aligned[1] == boundaryZ + 1,
                "alignment must move the park one chunk toward the existing road");
        require(!FixedParkRingRoads.parallelsNewRing(
                aligned[0], aligned[1], width, depth, exact),
                "aligned park must reuse the existing road as its perimeter");
        System.out.println("PASS BoundedParkRingRoadsProbe: adjacent-segment street is reused, not duplicated");
    }

    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
