package ch.k42.metropolis.commands;

import java.util.List;

/** Small deterministic regression probe for PlotWorld cutout marker geometry. */
public final class CutoutMarkerLayoutProbe {
    public static void main(String[] args) {
        assertBlocks(CutoutMarkerLayout.Side.NORTH, 10, 20, 8, 5, 2, 3,
                List.of(new CutoutMarkerLayout.BlockPosition(16, 19),
                        new CutoutMarkerLayout.BlockPosition(15, 19),
                        new CutoutMarkerLayout.BlockPosition(14, 19)));
        assertBlocks(CutoutMarkerLayout.Side.EAST, 10, 20, 8, 5, 2, 3,
                List.of(new CutoutMarkerLayout.BlockPosition(18, 23),
                        new CutoutMarkerLayout.BlockPosition(18, 22),
                        new CutoutMarkerLayout.BlockPosition(18, 21)));
        assertBlocks(CutoutMarkerLayout.Side.SOUTH, 10, 20, 8, 5, 2, 3,
                List.of(new CutoutMarkerLayout.BlockPosition(11, 25),
                        new CutoutMarkerLayout.BlockPosition(12, 25),
                        new CutoutMarkerLayout.BlockPosition(13, 25)));
        assertBlocks(CutoutMarkerLayout.Side.WEST, 10, 20, 8, 5, 2, 3,
                List.of(new CutoutMarkerLayout.BlockPosition(9, 21),
                        new CutoutMarkerLayout.BlockPosition(9, 22),
                        new CutoutMarkerLayout.BlockPosition(9, 23)));

        assertMarkers(CutoutMarkerLayout.Side.NORTH, 10, 20, 8, 5, 2, 3,
                List.of(CutoutMarkerLayout.MarkerType.START, CutoutMarkerLayout.MarkerType.MIDDLE,
                        CutoutMarkerLayout.MarkerType.END));
        assertMarkers(CutoutMarkerLayout.Side.EAST, 10, 20, 8, 5, 2, 3,
                List.of(CutoutMarkerLayout.MarkerType.START, CutoutMarkerLayout.MarkerType.MIDDLE,
                        CutoutMarkerLayout.MarkerType.END));
        assertMarkers(CutoutMarkerLayout.Side.SOUTH, 10, 20, 8, 5, 2, 3,
                List.of(CutoutMarkerLayout.MarkerType.START, CutoutMarkerLayout.MarkerType.MIDDLE,
                        CutoutMarkerLayout.MarkerType.END));
        assertMarkers(CutoutMarkerLayout.Side.WEST, 10, 20, 8, 5, 2, 3,
                List.of(CutoutMarkerLayout.MarkerType.START, CutoutMarkerLayout.MarkerType.MIDDLE,
                        CutoutMarkerLayout.MarkerType.END));
        assertMarkers(CutoutMarkerLayout.Side.NORTH, 10, 20, 8, 5, 2, 1,
                List.of(CutoutMarkerLayout.MarkerType.START));

        expectInvalid(CutoutMarkerLayout.Side.NORTH, 8, 5, 8, 2,
                "side=NORTH", "startPoint=8", "length=2", "edgeLength=8", "schematicWidth=8");
        expectInvalid(CutoutMarkerLayout.Side.EAST, 8, 5, 5, 2,
                "side=EAST", "startPoint=5", "length=2", "edgeLength=5", "schematicDepth=5");
        expectInvalid(CutoutMarkerLayout.Side.SOUTH, 8, 5, 0, 1,
                "side=SOUTH", "startPoint=0", "length=1");
        expectInvalid(CutoutMarkerLayout.Side.WEST, 8, 5, 1, 0,
                "side=WEST", "startPoint=1", "length=0");

        assertOutsideEdge(CutoutMarkerLayout.Side.NORTH, 10, 20, 25, 34,
                new CutoutMarkerLayout.BlockPosition(24, 19),
                new CutoutMarkerLayout.BlockPosition(11, 19));
        assertOutsideEdge(CutoutMarkerLayout.Side.EAST, 10, 20, 25, 34,
                new CutoutMarkerLayout.BlockPosition(26, 33),
                new CutoutMarkerLayout.BlockPosition(26, 21));
        assertOutsideEdge(CutoutMarkerLayout.Side.SOUTH, 10, 20, 25, 34,
                new CutoutMarkerLayout.BlockPosition(11, 35),
                new CutoutMarkerLayout.BlockPosition(24, 35));
        assertOutsideEdge(CutoutMarkerLayout.Side.WEST, 10, 20, 25, 34,
                new CutoutMarkerLayout.BlockPosition(9, 21),
                new CutoutMarkerLayout.BlockPosition(9, 33));
        List<CutoutMarkerLayout.MarkerType> endpointRoles = List.of(
                CutoutMarkerLayout.MarkerType.START, CutoutMarkerLayout.MarkerType.MIDDLE,
                CutoutMarkerLayout.MarkerType.MIDDLE, CutoutMarkerLayout.MarkerType.MIDDLE,
                CutoutMarkerLayout.MarkerType.MIDDLE, CutoutMarkerLayout.MarkerType.END);
        if (!CutoutMarkerLayout.markersBetweenEndpoints(14, 3, 8).equals(endpointRoles)
                || !CutoutMarkerLayout.markersBetweenEndpoints(14, 8, 3).equals(endpointRoles)) {
            throw new AssertionError("two-click cutout roles must be canonical regardless of click order");
        }
        if (!CutoutMarkerLayout.markersBetweenEndpoints(14, 6, 6)
                .equals(List.of(CutoutMarkerLayout.MarkerType.START))) {
            throw new AssertionError("a same-block pair must create one START marker");
        }

        System.out.println("CutoutMarkerLayoutProbe PASS: all four perimeter sides, START/MIDDLE/END types, single-block spans and malformed ranges verified.");
    }

    private static void assertOutsideEdge(CutoutMarkerLayout.Side side, int minX, int minZ,
                                          int maxX, int maxZ,
                                          CutoutMarkerLayout.BlockPosition first,
                                          CutoutMarkerLayout.BlockPosition last) {
        List<CutoutMarkerLayout.BlockPosition> edge =
                CutoutMarkerLayout.borderEdgePositions(side, minX, minZ, maxX, maxZ);
        int expectedSize = (side == CutoutMarkerLayout.Side.EAST || side == CutoutMarkerLayout.Side.WEST)
                ? maxZ - minZ - 1 : maxX - minX - 1;
        if (edge.size() != expectedSize || !edge.get(0).equals(first)
                || !edge.get(edge.size() - 1).equals(last)) {
            throw new AssertionError(side + " one-block-outside border coordinates are incorrect: " + edge);
        }
    }

    private static void assertMarkers(CutoutMarkerLayout.Side side, int x, int z,
                                      int width, int depth, int start, int length,
                                      List<CutoutMarkerLayout.MarkerType> expected) {
        List<CutoutMarkerLayout.Marker> markers = CutoutMarkerLayout.markers(
                side, x, z, width, depth, start, length);
        List<CutoutMarkerLayout.MarkerType> actual = markers.stream()
                .map(CutoutMarkerLayout.Marker::type).toList();
        if (!actual.equals(expected)) {
            throw new AssertionError(side + " marker types expected " + expected + " but got " + actual);
        }
        List<CutoutMarkerLayout.BlockPosition> blocks = CutoutMarkerLayout.blocks(
                side, x, z, width, depth, start, length);
        if (!markers.stream().map(CutoutMarkerLayout.Marker::position).toList().equals(blocks)) {
            throw new AssertionError(side + " marker positions differ from exact outer-edge block positions");
        }
    }

    private static void assertBlocks(CutoutMarkerLayout.Side side, int x, int z,
                                     int width, int depth, int start, int length,
                                     List<CutoutMarkerLayout.BlockPosition> expected) {
        List<CutoutMarkerLayout.BlockPosition> actual =
                CutoutMarkerLayout.blocks(side, x, z, width, depth, start, length);
        if (!actual.equals(expected)) {
            throw new AssertionError(side + " expected " + expected + " but got " + actual);
        }
    }

    private static void expectInvalid(CutoutMarkerLayout.Side side, int width, int depth,
                                      int start, int length, String... fragments) {
        try {
            CutoutMarkerLayout.blocks(side, 0, 0, width, depth, start, length);
        } catch (IllegalArgumentException expected) {
            String message = expected.getMessage();
            for (String fragment : fragments) {
                if (!message.contains(fragment)) {
                    throw new AssertionError("Missing '" + fragment + "' from diagnostic: " + message);
                }
            }
            return;
        }
        throw new AssertionError("Expected invalid " + side + " span to be rejected");
    }
}
