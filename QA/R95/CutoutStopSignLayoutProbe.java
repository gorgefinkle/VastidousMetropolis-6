package ch.k42.metropolis.grid.urbanGrid.parcel;

import ch.k42.metropolis.grid.urbanGrid.enums.Direction;
import ch.k42.metropolis.grid.urbanGrid.enums.PieceOpenness;

public final class CutoutStopSignLayoutProbe {
    private CutoutStopSignLayoutProbe() { }

    public static void main(String[] args) {
        int chunkX = 10, chunkZ = 20, sizeX = 48, sizeZ = 32;
        check(Direction.NORTH, 8, 6, false, 201, 319, PieceOpenness.S);
        check(Direction.EAST, 8, 6, false, 208, 345, PieceOpenness.W);
        check(Direction.SOUTH, 8, 6, false, 166, 352, PieceOpenness.N);
        check(Direction.WEST, 8, 6, false, 159, 326, PieceOpenness.E);

        check(Direction.NORTH, 8, 6, true, 173, 319, PieceOpenness.S);
        check(Direction.EAST, 8, 6, true, 208, 333, PieceOpenness.W);
        check(Direction.SOUTH, 8, 6, true, 178, 352, PieceOpenness.N);
        check(Direction.WEST, 8, 6, true, 159, 338, PieceOpenness.E);

        check(Direction.NORTH, 8, -6, false, 206, 319, PieceOpenness.S);
        check(Direction.EAST, 8, -6, false, 208, 350, PieceOpenness.W);
        check(Direction.SOUTH, 8, -6, false, 161, 352, PieceOpenness.N);
        check(Direction.WEST, 8, -6, false, 159, 321, PieceOpenness.E);

        expectFailure(() -> CutoutStopSignLayout.leftSideAnchor(
                Direction.NONE, 8, 6, sizeX, sizeZ, chunkX, chunkZ, false),
                "non-cardinal side");
        expectFailure(() -> CutoutStopSignLayout.leftSideAnchor(
                Direction.NORTH, 8, 0, sizeX, sizeZ, chunkX, chunkZ, false),
                "zero cutout length");

        System.out.println("PASS R95 left-edge STOP geometry: N/E/S/W, mirror reflection, signed spans, inward-facing normals and invalid inputs.");
    }

    private static void check(Direction side, int start, int length, boolean mirrored,
                              int expectedX, int expectedZ, int expectedFacing) {
        CutoutStopSignLayout.Anchor actual = CutoutStopSignLayout.leftSideAnchor(
                side, start, length, 48, 32, 10, 20, mirrored);
        require(actual.worldX() == expectedX && actual.worldZ() == expectedZ
                        && actual.facing() == expectedFacing,
                side + " start=" + start + " length=" + length + " mirrored=" + mirrored
                        + " expected=(" + expectedX + "," + expectedZ + "," + expectedFacing
                        + ") got=(" + actual.worldX() + "," + actual.worldZ() + "," + actual.facing() + ")");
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
        if (!condition) throw new IllegalStateException("FAIL R95 cutout STOP layout: " + message);
    }
}
