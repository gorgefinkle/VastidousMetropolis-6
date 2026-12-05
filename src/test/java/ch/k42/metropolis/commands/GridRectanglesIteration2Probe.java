package ch.k42.metropolis.commands;

import java.util.List;

/** Headless regression for the four face-specific cutout coordinate conventions. */
public final class GridRectanglesIteration2Probe {
    public static void main(String[] args) {
        List<Integer> markers = List.of(5, 4, 3, 3, 10);

        require(CutoutMarkerLayout.spans(CutoutMarkerLayout.Side.NORTH, 16, markers)
                        .equals(List.of(new CutoutMarkerLayout.Span(6, 1),
                                new CutoutMarkerLayout.Span(11, 3))),
                "NORTH runs count back from the high X edge and sort by config start point");

        require(CutoutMarkerLayout.spans(CutoutMarkerLayout.Side.EAST, 12,
                        List.of(8, 7, 2))
                        .equals(List.of(new CutoutMarkerLayout.Span(4, 2),
                                new CutoutMarkerLayout.Span(10, 1))),
                "EAST runs count back from the high Z edge");

        require(CutoutMarkerLayout.spans(CutoutMarkerLayout.Side.SOUTH, 16, markers)
                        .equals(List.of(new CutoutMarkerLayout.Span(4, 3),
                                new CutoutMarkerLayout.Span(11, 1))),
                "SOUTH runs count forward from the low X edge");

        require(CutoutMarkerLayout.spans(CutoutMarkerLayout.Side.WEST, 12,
                        List.of(9, 2, 3))
                        .equals(List.of(new CutoutMarkerLayout.Span(3, 2),
                                new CutoutMarkerLayout.Span(10, 1))),
                "WEST runs count forward from the low Z edge");

        require(CutoutMarkerLayout.spans(CutoutMarkerLayout.Side.NORTH, 16, List.of()).isEmpty(),
                "an unmarked edge yields no config entries");

        require(CutoutMarkerLayout.blocks(CutoutMarkerLayout.Side.NORTH, 100, 200,
                        16, 12, 3, 2).equals(List.of(
                        new CutoutMarkerLayout.BlockPosition(113, 199),
                        new CutoutMarkerLayout.BlockPosition(112, 199))),
                "NORTH cutout indicators overlay the exact high-X-counted border blocks");
        require(CutoutMarkerLayout.blocks(CutoutMarkerLayout.Side.EAST, 100, 200,
                        16, 12, 3, 2).equals(List.of(
                        new CutoutMarkerLayout.BlockPosition(116, 209),
                        new CutoutMarkerLayout.BlockPosition(116, 208))),
                "EAST cutout indicators overlay the exact high-Z-counted border blocks");
        require(CutoutMarkerLayout.blocks(CutoutMarkerLayout.Side.SOUTH, 100, 200,
                        16, 12, 3, 2).equals(List.of(
                        new CutoutMarkerLayout.BlockPosition(102, 212),
                        new CutoutMarkerLayout.BlockPosition(103, 212))),
                "SOUTH cutout indicators overlay the exact low-X-counted border blocks");
        require(CutoutMarkerLayout.blocks(CutoutMarkerLayout.Side.WEST, 100, 200,
                        16, 12, 3, 2).equals(List.of(
                        new CutoutMarkerLayout.BlockPosition(99, 202),
                        new CutoutMarkerLayout.BlockPosition(99, 203))),
                "WEST cutout indicators overlay the exact low-Z-counted border blocks");

        boolean invalidRejected = false;
        try {
            CutoutMarkerLayout.spans(CutoutMarkerLayout.Side.SOUTH, 8, List.of(8));
        } catch (IllegalArgumentException expected) {
            invalidRejected = true;
        }
        require(invalidRejected, "a marker outside the source footprint is rejected");

        System.out.println("PASS GridRectangles Iteration 2: all face mappings, contiguous runs, "
                + "visible edge indicator coordinates, duplicate collapse, empty edges and bounds validation");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
