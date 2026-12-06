package ch.k42.metropolis.commands;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.TreeSet;

/**
 * Converts authored edge-marker indices into CONFIG cutout spans.
 *
 * Metropolis's existing cutout implementation counts NORTH/EAST offsets
 * backwards from the high-coordinate edge, and SOUTH/WEST offsets forwards
 * from the low-coordinate edge. This helper deliberately matches those
 * exact formulas so saved markers have the same meaning as hand-authored JSON.
 */
public final class CutoutMarkerLayout {
    private CutoutMarkerLayout() {
    }

    public enum Side {
        NORTH(true),
        EAST(true),
        SOUTH(false),
        WEST(false);

        private final boolean reverse;

        Side(boolean reverse) {
            this.reverse = reverse;
        }
    }

    public record Span(int startPoint, int length) {
        public Span {
            if (startPoint < 1) throw new IllegalArgumentException("startPoint must be positive");
            if (length < 1) throw new IllegalArgumentException("length must be positive");
        }
    }

    public record BlockPosition(int x, int z) {
    }

    public enum MarkerType {
        START, MIDDLE, END
    }

    public record Marker(BlockPosition position, MarkerType type) {
    }

    /**
     * Label the exact border blocks in CONFIG traversal order. The first block
     * is START, the last is END, and the interior is MIDDLE. A one-block span
     * is START so its single physical slab has one deterministic identity.
     */
    public static List<Marker> markers(Side side, int plotX, int plotZ,
                                       int width, int depth, int startPoint, int length) {
        List<BlockPosition> positions = blocks(side, plotX, plotZ,
                width, depth, startPoint, length);
        List<Marker> result = new ArrayList<>(positions.size());
        for (int i = 0; i < positions.size(); i++) {
            MarkerType type = i == 0 ? MarkerType.START
                    : i == positions.size() - 1 ? MarkerType.END : MarkerType.MIDDLE;
            result.add(new Marker(positions.get(i), type));
        }
        return List.copyOf(result);
    }

    /**
     * Resolve a CONFIG span along the schematic edge, but place its blocks on
     * the outer PlotSquared merge perimeter. The along-edge coordinates track
     * the exact pasted schematic location; only the perpendicular coordinate
     * is moved to the actual shared border-slab row.
     */
    public static List<Marker> markersOnBorder(
            Side side,
            int schematicX, int schematicZ,
            int borderMinX, int borderMinZ,
            int borderMaxXExclusive, int borderMaxZExclusive,
            int width, int depth, int startPoint, int length) {
        if (side == null) throw new IllegalArgumentException("side is required");
        if (width < 1 || depth < 1) throw new IllegalArgumentException("schematic dimensions must be positive");
        int edgeLength = (side == Side.EAST || side == Side.WEST) ? depth : width;
        long lastPoint = (long) startPoint + (long) length - 1L;
        if (startPoint < 1 || length < 1 || lastPoint > edgeLength) {
            throw new IllegalArgumentException("Invalid cutout span: side=" + side
                    + ", startPoint=" + startPoint + ", length=" + length
                    + ", lastPoint=" + lastPoint + ", edgeLength=" + edgeLength
                    + ", schematicWidth=" + width + ", schematicDepth=" + depth);
        }
        if (borderMaxXExclusive <= borderMinX || borderMaxZExclusive <= borderMinZ) {
            throw new IllegalArgumentException("Plot border bounds must have positive width and depth");
        }

        List<Marker> result = new ArrayList<>(length);
        for (int i = 0; i < length; i++) {
            BlockPosition position = switch (side) {
                case NORTH -> new BlockPosition(
                        schematicX + width - startPoint - i, borderMinZ - 1);
                case EAST -> new BlockPosition(
                        borderMaxXExclusive, schematicZ + depth - startPoint - i);
                case SOUTH -> new BlockPosition(
                        schematicX + startPoint - 1 + i, borderMaxZExclusive);
                case WEST -> new BlockPosition(
                        borderMinX - 1, schematicZ + startPoint - 1 + i);
            };
            MarkerType type = i == 0 ? MarkerType.START
                    : i == length - 1 ? MarkerType.END : MarkerType.MIDDLE;
            result.add(new Marker(position, type));
        }
        return List.copyOf(result);
    }

    /**
     * Return every clickable slab position on one PlotSquared outer border row,
     * in the same canonical order used by the CONFIG serializer. Bounds are
     * inclusive plot-region block coordinates; the result is one block outside.
     */
    public static List<BlockPosition> borderEdgePositions(Side side,
                                                           int minX, int minZ,
                                                           int maxXInclusive, int maxZInclusive) {
        if (side == null) throw new IllegalArgumentException("side is required");
        if (maxXInclusive - minX < 2 || maxZInclusive - minZ < 2) {
            throw new IllegalArgumentException("Plot border must have at least three blocks along each axis");
        }
        List<BlockPosition> result = new ArrayList<>();
        switch (side) {
            case NORTH -> {
                for (int x = maxXInclusive - 1; x > minX; x--) result.add(new BlockPosition(x, minZ - 1));
            }
            case EAST -> {
                for (int z = maxZInclusive - 1; z > minZ; z--) result.add(new BlockPosition(maxXInclusive + 1, z));
            }
            case SOUTH -> {
                for (int x = minX + 1; x < maxXInclusive; x++) result.add(new BlockPosition(x, maxZInclusive + 1));
            }
            case WEST -> {
                for (int z = minZ + 1; z < maxZInclusive; z++) result.add(new BlockPosition(minX - 1, z));
            }
        }
        return List.copyOf(result);
    }

    /**
     * Produce canonical endpoint/interior roles for two right-clicked indices.
     * Reversing click order does not reverse the saved CONFIG direction. A
     * one-block selection is represented by the single START role.
     */
    public static List<MarkerType> markersBetweenEndpoints(int edgeExtent,
                                                           int firstIndex, int secondIndex) {
        if (edgeExtent < 1 || firstIndex < 0 || firstIndex >= edgeExtent
                || secondIndex < 0 || secondIndex >= edgeExtent) {
            throw new IllegalArgumentException("Cutout endpoint is outside the selected plot edge");
        }
        int low = Math.min(firstIndex, secondIndex);
        int high = Math.max(firstIndex, secondIndex);
        List<MarkerType> result = new ArrayList<>(high - low + 1);
        for (int index = low; index <= high; index++) {
            result.add(index == low ? MarkerType.START
                    : index == high ? MarkerType.END : MarkerType.MIDDLE);
        }
        return List.copyOf(result);
    }

    /**
     * Expand one saved CONFIG cutout span into the exact edge blocks it
     * represents in the unrotated source schematic. These are the same
     * local-side coordinate conventions used by ClipboardParcel.applyCutout.
     */
    public static List<BlockPosition> blocks(Side side, int plotX, int plotZ,
                                             int width, int depth, int startPoint, int length) {
        if (side == null) throw new IllegalArgumentException("side is required");
        if (width < 1 || depth < 1) throw new IllegalArgumentException("plot dimensions must be positive");
        int edgeLength = (side == Side.EAST || side == Side.WEST) ? depth : width;
        long lastPoint = (long) startPoint + (long) length - 1L;
        if (startPoint < 1 || length < 1 || lastPoint > edgeLength) {
            throw new IllegalArgumentException("Invalid cutout span: side=" + side
                    + ", startPoint=" + startPoint + ", length=" + length
                    + ", lastPoint=" + lastPoint + ", edgeLength=" + edgeLength
                    + ", schematicWidth=" + width + ", schematicDepth=" + depth);
        }
        List<BlockPosition> result = new ArrayList<>(length);
        for (int i = 0; i < length; i++) {
            switch (side) {
                case NORTH -> result.add(new BlockPosition(plotX + width - startPoint - i, plotZ - 1));
                case EAST -> result.add(new BlockPosition(plotX + width, plotZ + depth - startPoint - i));
                case SOUTH -> result.add(new BlockPosition(plotX + startPoint - 1 + i, plotZ + depth));
                case WEST -> result.add(new BlockPosition(plotX - 1, plotZ + startPoint - 1 + i));
            }
        }
        return List.copyOf(result);
    }

    /**
     * @param extent edge length in blocks
     * @param markerIndices zero-based indices from the low-coordinate end of the edge
     */
    public static List<Span> spans(Side side, int extent, Collection<Integer> markerIndices) {
        if (side == null) throw new IllegalArgumentException("side is required");
        if (extent < 1) throw new IllegalArgumentException("edge extent must be positive");
        if (markerIndices == null || markerIndices.isEmpty()) return List.of();

        TreeSet<Integer> sorted = new TreeSet<>();
        for (Integer index : markerIndices) {
            if (index == null || index < 0 || index >= extent) {
                throw new IllegalArgumentException("marker index is outside the edge: " + index);
            }
            sorted.add(index);
        }

        List<Integer> ordered = new ArrayList<>(sorted);
        if (side.reverse) Collections.reverse(ordered);
        List<Span> result = new ArrayList<>();
        int runStart = -1;
        int runEnd = -1;
        for (int index : ordered) {
            if (runStart < 0) {
                runStart = runEnd = index;
            } else if (Math.abs(index - runEnd) == 1) {
                runEnd = index;
            } else {
                result.add(toSpan(side, extent, runStart, runEnd));
                runStart = runEnd = index;
            }
        }
        if (runStart >= 0) result.add(toSpan(side, extent, runStart, runEnd));
        return List.copyOf(result);
    }

    private static Span toSpan(Side side, int extent, int firstIndex, int lastIndex) {
        int lowIndex = Math.min(firstIndex, lastIndex);
        int highIndex = Math.max(firstIndex, lastIndex);
        int startPoint = side.reverse ? extent - highIndex : lowIndex + 1;
        return new Span(startPoint, highIndex - lowIndex + 1);
    }
}
