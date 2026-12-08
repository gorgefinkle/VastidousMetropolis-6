package ch.k42.metropolis.grid.urbanGrid.parcel;

import ch.k42.metropolis.grid.urbanGrid.enums.Direction;
import ch.k42.metropolis.grid.urbanGrid.enums.PieceOpenness;

/**
 * Pure geometry for the STOP marker attached to an authored building-to-road
 * cutout. Coordinates use the same start-point, signed-length, rotation and
 * mirror conventions as ClipboardParcel.applyCutout().
 */
final class CutoutStopSignLayout {
    private CutoutStopSignLayout() { }

    static Anchor leftSideAnchor(Direction worldSide, int startPoint, int length,
                                 int sizeX, int sizeZ, int chunkX, int chunkZ,
                                 boolean mirrored) {
        if (worldSide == null) throw new IllegalArgumentException("A world-facing cutout side is required");
        if (length == 0) throw new IllegalArgumentException("A cutout length cannot be zero");
        if (sizeX < 1 || sizeZ < 1) throw new IllegalArgumentException("Schematic dimensions must be positive");

        int edgeLength = (worldSide == Direction.NORTH || worldSide == Direction.SOUTH) ? sizeX : sizeZ;
        int effectiveStart = mirrored
                ? Math.subtractExact(Math.addExact(edgeLength, 2), Math.addExact(startPoint, length))
                : startPoint;
        int baseX = Math.multiplyExact(chunkX, 16);
        int baseZ = Math.multiplyExact(chunkZ, 16);

        return switch (worldSide) {
            case NORTH -> {
                int start = Math.addExact(baseX, Math.subtractExact(sizeX, effectiveStart));
                int end = signedEnd(start, -length);
                yield new Anchor(Math.addExact(Math.max(start, end), 1),
                        Math.subtractExact(baseZ, 1), PieceOpenness.S);
            }
            case EAST -> {
                int start = Math.addExact(baseZ, Math.subtractExact(sizeZ, effectiveStart));
                int end = signedEnd(start, -length);
                yield new Anchor(Math.addExact(baseX, sizeX),
                        Math.addExact(Math.max(start, end), 1), PieceOpenness.W);
            }
            case SOUTH -> {
                int start = Math.addExact(baseX, effectiveStart - 1);
                int end = signedEnd(start, length);
                yield new Anchor(Math.subtractExact(Math.min(start, end), 1),
                        Math.addExact(baseZ, sizeZ), PieceOpenness.N);
            }
            case WEST -> {
                int start = Math.addExact(baseZ, effectiveStart - 1);
                int end = signedEnd(start, length);
                yield new Anchor(Math.subtractExact(baseX, 1),
                        Math.subtractExact(Math.min(start, end), 1), PieceOpenness.E);
            }
            default -> throw new IllegalArgumentException("Cutouts must face a cardinal direction: " + worldSide);
        };
    }

    private static int signedEnd(int start, int signedLength) {
        long count = Math.abs((long) signedLength);
        long delta = signedLength < 0 ? -1L : 1L;
        return Math.toIntExact(start + delta * (count - 1L));
    }

    record Anchor(int worldX, int worldZ, int facing) { }
}
