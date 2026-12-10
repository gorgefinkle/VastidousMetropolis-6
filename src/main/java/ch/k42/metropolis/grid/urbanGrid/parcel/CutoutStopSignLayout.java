package ch.k42.metropolis.grid.urbanGrid.parcel;

import ch.k42.metropolis.grid.urbanGrid.enums.Direction;
import ch.k42.metropolis.grid.urbanGrid.enums.PieceOpenness;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Geometry for one STOP marker per continuous authored building-to-road opening. */
final class CutoutStopSignLayout {
    /**
     * New STOP boards sit three blocks beyond the schematic edge: the old
     * anchor was one block out, so this moves it two additional blocks into
     * the adjacent street parcel without changing its lateral opening anchor.
     */
    private static final int CUTOUT_STOP_ROADWARD_OFFSET = 3;

    private CutoutStopSignLayout() { }

    static Span span(Direction side, int startPoint, int length,
                     int sizeX, int sizeZ, int chunkX, int chunkZ, boolean mirrored) {
        if (!isCardinal(side)) throw new IllegalArgumentException("A cardinal cutout side is required");
        if (length == 0) throw new IllegalArgumentException("A cutout length cannot be zero");
        if (sizeX < 1 || sizeZ < 1) throw new IllegalArgumentException("Schematic dimensions must be positive");
        int edgeLength = (side == Direction.NORTH || side == Direction.SOUTH) ? sizeX : sizeZ;
        int effectiveStart = mirrored
                ? Math.subtractExact(Math.addExact(edgeLength, 2), Math.addExact(startPoint, length))
                : startPoint;
        int baseX = Math.multiplyExact(chunkX, 16);
        int baseZ = Math.multiplyExact(chunkZ, 16);
        int start;
        int signedLength;
        switch (side) {
            case NORTH -> {
                start = Math.addExact(baseX, Math.subtractExact(sizeX, effectiveStart));
                signedLength = Math.negateExact(length);
            }
            case EAST -> {
                start = Math.addExact(baseZ, Math.subtractExact(sizeZ, effectiveStart));
                signedLength = Math.negateExact(length);
            }
            case SOUTH -> {
                start = Math.addExact(baseX, effectiveStart - 1);
                signedLength = length;
            }
            case WEST -> {
                start = Math.addExact(baseZ, effectiveStart - 1);
                signedLength = length;
            }
            default -> throw new IllegalArgumentException("Cutouts must face a cardinal direction: " + side);
        }
        int end = signedEnd(start, signedLength);
        return new Span(Math.min(start, end), Math.max(start, end));
    }

    /** Merge overlapping or immediately adjoining intervals; a wall pier stays separate. */
    static List<Span> mergeContiguous(List<Span> spans) {
        if (spans == null || spans.isEmpty()) return List.of();
        List<Span> sorted = new ArrayList<>(spans);
        sorted.sort(Comparator.comparingInt(Span::min).thenComparingInt(Span::max));
        List<Span> result = new ArrayList<>();
        int min = sorted.get(0).min();
        int max = sorted.get(0).max();
        for (int i = 1; i < sorted.size(); i++) {
            Span next = sorted.get(i);
            if ((long) next.min() <= (long) max + 1L) {
                max = Math.max(max, next.max());
            } else {
                result.add(new Span(min, max));
                min = next.min();
                max = next.max();
            }
        }
        result.add(new Span(min, max));
        return List.copyOf(result);
    }

    static boolean touchesRoad(Direction side, Span span, int roadChunkX, int roadChunkZ,
                               int buildingChunkX, int buildingChunkZ, int sizeX, int sizeZ) {
        if (span == null || !isCardinal(side) || sizeX < 1 || sizeZ < 1) return false;
        return switch (side) {
            case NORTH -> roadChunkZ == buildingChunkZ - 1 && overlapsChunk(span, roadChunkX);
            case EAST -> roadChunkX == buildingChunkX + (sizeX >> 4) && overlapsChunk(span, roadChunkZ);
            case SOUTH -> roadChunkZ == buildingChunkZ + (sizeZ >> 4) && overlapsChunk(span, roadChunkX);
            case WEST -> roadChunkX == buildingChunkX - 1 && overlapsChunk(span, roadChunkZ);
            default -> false;
        };
    }

    static Anchor leftSideAnchor(Direction side, Span span,
                                 int sizeX, int sizeZ, int chunkX, int chunkZ) {
        if (!isCardinal(side)) throw new IllegalArgumentException("A cardinal cutout side is required");
        if (span == null) throw new IllegalArgumentException("A merged cutout span is required");
        if (sizeX < 1 || sizeZ < 1) throw new IllegalArgumentException("Schematic dimensions must be positive");
        int baseX = Math.multiplyExact(chunkX, 16);
        int baseZ = Math.multiplyExact(chunkZ, 16);
        return switch (side) {
            case NORTH -> new Anchor(Math.addExact(span.max(), 1),
                    Math.subtractExact(baseZ, CUTOUT_STOP_ROADWARD_OFFSET), PieceOpenness.S);
            case EAST -> new Anchor(Math.addExact(baseX, Math.addExact(sizeX - 1,
                    CUTOUT_STOP_ROADWARD_OFFSET)), Math.addExact(span.max(), 1), PieceOpenness.W);
            case SOUTH -> new Anchor(Math.subtractExact(span.min(), 1),
                    Math.addExact(baseZ, Math.addExact(sizeZ - 1, CUTOUT_STOP_ROADWARD_OFFSET)), PieceOpenness.N);
            case WEST -> new Anchor(Math.subtractExact(baseX, CUTOUT_STOP_ROADWARD_OFFSET),
                    Math.subtractExact(span.min(), 1), PieceOpenness.E);
            default -> throw new IllegalArgumentException("Cutouts must face a cardinal direction: " + side);
        };
    }

    /** Compatibility overload retained for the original R95 single-span probe. */
    static Anchor leftSideAnchor(Direction side, int startPoint, int length,
                                 int sizeX, int sizeZ, int chunkX, int chunkZ, boolean mirrored) {
        return leftSideAnchor(side, span(side, startPoint, length, sizeX, sizeZ,
                chunkX, chunkZ, mirrored), sizeX, sizeZ, chunkX, chunkZ);
    }

    private static boolean overlapsChunk(Span span, int coordinate) {
        int start = Math.multiplyExact(coordinate, 16);
        int end = Math.addExact(start, 15);
        return span.min() <= end && span.max() >= start;
    }

    private static boolean isCardinal(Direction side) {
        return side == Direction.NORTH || side == Direction.EAST
                || side == Direction.SOUTH || side == Direction.WEST;
    }

    private static int signedEnd(int start, int signedLength) {
        long count = Math.abs((long) signedLength);
        long delta = signedLength < 0 ? -1L : 1L;
        return Math.toIntExact(start + delta * (count - 1L));
    }

    record Span(int min, int max) {
        Span {
            if (min > max) throw new IllegalArgumentException("Span minimum exceeds maximum");
        }
    }

    record Anchor(int worldX, int worldZ, int facing) { }
}
