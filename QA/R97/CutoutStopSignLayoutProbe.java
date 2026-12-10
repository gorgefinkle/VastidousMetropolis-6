package ch.k42.metropolis.grid.urbanGrid.parcel;

import ch.k42.metropolis.grid.urbanGrid.enums.Direction;
import ch.k42.metropolis.grid.urbanGrid.enums.PieceOpenness;

import java.util.List;

public final class CutoutStopSignLayoutProbe {
    private CutoutStopSignLayoutProbe() { }

    public static void main(String[] args) {
        int chunkX = 10, chunkZ = 20, sizeX = 48, sizeZ = 32;
        check(Direction.NORTH, 8, 6, false, 201, 317, PieceOpenness.S);
        check(Direction.EAST, 8, 6, false, 210, 345, PieceOpenness.W);
        check(Direction.SOUTH, 8, 6, false, 166, 354, PieceOpenness.N);
        check(Direction.WEST, 8, 6, false, 157, 326, PieceOpenness.E);

        check(Direction.NORTH, 8, 6, true, 173, 317, PieceOpenness.S);
        check(Direction.EAST, 8, 6, true, 210, 333, PieceOpenness.W);
        check(Direction.SOUTH, 8, 6, true, 194, 354, PieceOpenness.N);
        check(Direction.WEST, 8, 6, true, 157, 338, PieceOpenness.E);

        check(Direction.NORTH, 8, -6, false, 206, 317, PieceOpenness.S);
        check(Direction.EAST, 8, -6, false, 210, 350, PieceOpenness.W);
        check(Direction.SOUTH, 8, -6, false, 161, 354, PieceOpenness.N);
        check(Direction.WEST, 8, -6, false, 157, 321, PieceOpenness.E);

        // Two authored entries that touch at a road-chunk seam are one opening.
        CutoutStopSignLayout.Span first = CutoutStopSignLayout.span(
                Direction.NORTH, 8, 6, sizeX, sizeZ, chunkX, chunkZ, false);
        CutoutStopSignLayout.Span continuation = CutoutStopSignLayout.span(
                Direction.NORTH, 14, 6, sizeX, sizeZ, chunkX, chunkZ, false);
        List<CutoutStopSignLayout.Span> merged =
                CutoutStopSignLayout.mergeContiguous(List.of(first, continuation));
        require(merged.size() == 1 && merged.get(0).min() == 189 && merged.get(0).max() == 200,
                "contiguous chunk-border entries must merge into one opening");
        CutoutStopSignLayout.Anchor one = CutoutStopSignLayout.leftSideAnchor(
                Direction.NORTH, merged.get(0), sizeX, sizeZ, chunkX, chunkZ);
        require(one.worldX() == 201 && one.worldZ() == 317 && one.facing() == PieceOpenness.S,
                "merged opening must get one outside-left STOP marker");
        require(one.worldX() > merged.get(0).max(),
                "STOP marker must not be inside the cutout interval");
        require((chunkZ << 4) - one.worldZ() == 3,
                "north STOP marker must be three blocks out from the schematic edge");
        require(CutoutStopSignLayout.touchesRoad(Direction.NORTH, merged.get(0), 11, 19,
                        chunkX, chunkZ, sizeX, sizeZ)
                        && CutoutStopSignLayout.touchesRoad(Direction.NORTH, merged.get(0), 12, 19,
                        chunkX, chunkZ, sizeX, sizeZ),
                "one opening can continue across two road chunks");
        require(!CutoutStopSignLayout.touchesRoad(Direction.NORTH, merged.get(0), 10, 18,
                        chunkX, chunkZ, sizeX, sizeZ),
                "unrelated road chunks must not own the opening");

        CutoutStopSignLayout.Span separate = CutoutStopSignLayout.span(
                Direction.NORTH, 22, 6, sizeX, sizeZ, chunkX, chunkZ, false);
        require(CutoutStopSignLayout.mergeContiguous(List.of(first, separate)).size() == 2,
                "a wall pier must keep distinct openings separate");

        expectFailure(() -> CutoutStopSignLayout.leftSideAnchor(
                Direction.NONE, 8, 6, sizeX, sizeZ, chunkX, chunkZ, false), "non-cardinal side");
        expectFailure(() -> CutoutStopSignLayout.span(
                Direction.NORTH, 8, 0, sizeX, sizeZ, chunkX, chunkZ, false), "zero cutout length");

        System.out.println("PASS R97 cutout geometry: N/E/S/W, mirrors, signed spans, merged seam continuations, outside anchors and owner-road filtering.");
    }

    private static void check(Direction side, int start, int length, boolean mirrored,
                              int expectedX, int expectedZ, int expectedFacing) {
        int chunkX = 10, chunkZ = 20, sizeX = 48, sizeZ = 32;
        CutoutStopSignLayout.Anchor actual = CutoutStopSignLayout.leftSideAnchor(
                side, start, length, 48, 32, 10, 20, mirrored);
        require(actual.worldX() == expectedX && actual.worldZ() == expectedZ
                        && actual.facing() == expectedFacing,
                side + " start=" + start + " length=" + length + " mirrored=" + mirrored
                        + " expected=(" + expectedX + "," + expectedZ + "," + expectedFacing
                        + ") got=(" + actual.worldX() + "," + actual.worldZ() + "," + actual.facing() + ")");
        int baseX = chunkX << 4, baseZ = chunkZ << 4;
        int roadwardClearance = switch (side) {
            case NORTH -> baseZ - actual.worldZ();
            case EAST -> actual.worldX() - (baseX + sizeX - 1);
            case SOUTH -> actual.worldZ() - (baseZ + sizeZ - 1);
            case WEST -> baseX - actual.worldX();
            default -> -1;
        };
        require(roadwardClearance == 3,
                side + " STOP must be three blocks beyond the schematic edge, into the street; got "
                        + roadwardClearance + " blocks");
    }

    private static void expectFailure(Runnable action, String label) {
        try {
            action.run();
        } catch (IllegalArgumentException expected) {
            return;
        }
        throw new IllegalStateException("Expected invalid input to fail: " + label);
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException("FAIL R97 cutout STOP layout: " + message);
    }
}
