package ch.k42.metropolis.commands;

/** Exact-coordinate tests for the shared outer PlotSquared border row. */
public final class CutoutBorderMarkerProbe {
    public static void main(String[] args) {
        int sx = 160, sz = 320;
        int minX = 128, minZ = 288, maxX = 256, maxZ = 448;
        int width = 64, depth = 128;

        assertSpan(CutoutMarkerLayout.markersOnBorder(CutoutMarkerLayout.Side.NORTH,
                sx, sz, minX, minZ, maxX, maxZ, width, depth, 1, 3),
                new int[][]{{223,287},{222,287},{221,287}});
        assertSpan(CutoutMarkerLayout.markersOnBorder(CutoutMarkerLayout.Side.EAST,
                sx, sz, minX, minZ, maxX, maxZ, width, depth, 1, 3),
                new int[][]{{256,447},{256,446},{256,445}});
        assertSpan(CutoutMarkerLayout.markersOnBorder(CutoutMarkerLayout.Side.SOUTH,
                sx, sz, minX, minZ, maxX, maxZ, width, depth, 1, 3),
                new int[][]{{160,448},{161,448},{162,448}});
        assertSpan(CutoutMarkerLayout.markersOnBorder(CutoutMarkerLayout.Side.WEST,
                sx, sz, minX, minZ, maxX, maxZ, width, depth, 1, 3),
                new int[][]{{127,320},{127,321},{127,322}});

        for (CutoutMarkerLayout.Side side : CutoutMarkerLayout.Side.values()) {
            var single = CutoutMarkerLayout.markersOnBorder(side, sx, sz,
                    minX, minZ, maxX, maxZ, width, depth, 1, 1);
            require(single.size() == 1 && single.get(0).type() == CutoutMarkerLayout.MarkerType.START,
                    "a one-block cutout has one deterministic START marker on " + side);
        }

        boolean invalidRejected = false;
        try {
            CutoutMarkerLayout.markersOnBorder(CutoutMarkerLayout.Side.NORTH,
                    sx, sz, minX, minZ, maxX, maxZ, width, depth, width, 2);
        } catch (IllegalArgumentException expected) {
            invalidRejected = true;
        }
        require(invalidRejected, "an out-of-range cutout cannot write outside the plot border");

        System.out.println("PASS R69 cutout markers: all four sides share the existing outer border row; "
                + "START/MIDDLE/END order and one-block behavior are deterministic");
    }

    private static void assertSpan(java.util.List<CutoutMarkerLayout.Marker> actual, int[][] expected) {
        require(actual.size() == expected.length, "marker span length");
        for (int i = 0; i < expected.length; i++) {
            var marker = actual.get(i);
            require(marker.position().x() == expected[i][0] && marker.position().z() == expected[i][1],
                    "marker coordinate " + i + " expected " + expected[i][0] + "," + expected[i][1]
                            + " but got " + marker.position());
            var expectedType = i == 0 ? CutoutMarkerLayout.MarkerType.START
                    : i == expected.length - 1 ? CutoutMarkerLayout.MarkerType.END
                    : CutoutMarkerLayout.MarkerType.MIDDLE;
            require(marker.type() == expectedType, "marker type " + i);
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
