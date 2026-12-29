package ch.k42.metropolis.grid.urbanGrid.signs;

import java.util.ArrayList;
import java.util.List;

/**
 * The user's 16 x 17 highway signpost support footprint, viewed as a Y-Z
 * elevation and placed one block from the entry edge. Row zero is the top;
 * row sixteen is road level, making the complete support one block taller.
 *
 * Lateral coordinates are driver's left-to-right, so the same pattern can be
 * rotated into each cardinal incoming carriageway without recentering it.
 */
public final class HighwaySignpostLayout {
    public static final int NORTH = 0, EAST = 1, SOUTH = 2, WEST = 3;
    public static final int ROAD_SURFACE_Y = 63;
    public static final int SUPPORT_DEPTH = 1;
    public static final int SIGN_ROW = 8;
    private static final int[] SIGN_LATERALS = {4, 10};

    public enum BlockKind {
        LOWER_IRON_TRAPDOOR,
        UPPER_IRON_TRAPDOOR,
        POLISHED_TUFF_WALL,
        SMOOTH_QUARTZ,
        POLISHED_TUFF,
        DOUBLE_SMOOTH_STONE_SLAB
    }

    public record Cell(int row, int lateral, BlockKind kind) { }
    public record LocalPosition(int x, int z) { }

    private static final List<Cell> CELLS = buildCells();

    private HighwaySignpostLayout() { }

    public static List<Cell> cells() {
        return CELLS;
    }

    public static int[] signLaterals() {
        return SIGN_LATERALS.clone();
    }

    /** Converts one drawing cell into a chunk-local X/Z block position. */
    public static LocalPosition map(int incomingDirection, int lateral) {
        if (lateral < 0 || lateral > 15) {
            throw new IllegalArgumentException("lateral coordinate must be in 0..15");
        }
        return switch (incomingDirection) {
            // Heading north: entry is the south edge; driver's right is east.
            case NORTH -> new LocalPosition(lateral, 15 - SUPPORT_DEPTH);
            // Heading east: entry is the west edge; driver's right is south.
            case EAST -> new LocalPosition(SUPPORT_DEPTH, lateral);
            // Heading south: entry is the north edge; driver's right is west.
            case SOUTH -> new LocalPosition(15 - lateral, SUPPORT_DEPTH);
            // Heading west: entry is the east edge; driver's right is north.
            case WEST -> new LocalPosition(15 - SUPPORT_DEPTH, 15 - lateral);
            default -> throw new IllegalArgumentException("invalid incoming direction " + incomingDirection);
        };
    }

    /**
     * Maps the same signpost footprint to the intersection-facing edge of an
     * approach chunk. The legacy map() stays unchanged for X and non-junction
     * placements; T approach gantries use this so they sit just before the core,
     * not at the far/upstream edge of the approach chunk.
     */
    public static LocalPosition mapAtIntersectionEdge(int incomingDirection, int lateral) {
        if (lateral < 0 || lateral > 15) {
            throw new IllegalArgumentException("lateral coordinate must be in 0..15");
        }
        return switch (incomingDirection) {
            // Approaching north: the junction is at the north edge of this chunk.
            case NORTH -> new LocalPosition(lateral, SUPPORT_DEPTH);
            // Approaching east: the junction is at the east edge of this chunk.
            case EAST -> new LocalPosition(15 - SUPPORT_DEPTH, lateral);
            // Approaching south: the junction is at the south edge of this chunk.
            case SOUTH -> new LocalPosition(15 - lateral, 15 - SUPPORT_DEPTH);
            // Approaching west: the junction is at the west edge of this chunk.
            case WEST -> new LocalPosition(SUPPORT_DEPTH, 15 - lateral);
            default -> throw new IllegalArgumentException("invalid incoming direction " + incomingDirection);
        };
    }

    /** Top-down drawing row to world height, with row sixteen sitting at road level. */
    public static int worldY(int row) {
        if (row < 0 || row > 16) throw new IllegalArgumentException("row must be in 0..16");
        return ROAD_SURFACE_Y + 16 - row;
    }

    /** Driver-right half of the support for the single joining-street approach lane. */
    public static List<Cell> rightHalfCells() {
        return CELLS.stream().filter(cell -> cell.lateral() >= 7).toList();
    }

    public static int rightHalfSignLateral() {
        return 10;
    }

    /** Driver-left half of the support for a highway approach beside a street join. */
    public static List<Cell> leftHalfCells() {
        return CELLS.stream().filter(cell -> cell.lateral() <= 7).toList();
    }

    public static int leftHalfSignLateral() {
        return 4;
    }

    private static List<Cell> buildCells() {
        List<Cell> out = new ArrayList<>(66);
        for (int lateral = 1; lateral <= 13; lateral++) {
            out.add(new Cell(6, lateral, BlockKind.LOWER_IRON_TRAPDOOR));
        }
        for (int row : new int[]{7, 8}) {
            for (int lateral = 1; lateral <= 13; lateral++) {
                BlockKind kind = lateral == 1 || lateral == 7 || lateral == 13
                        ? BlockKind.POLISHED_TUFF_WALL
                        : BlockKind.SMOOTH_QUARTZ;
                out.add(new Cell(row, lateral, kind));
            }
        }
        for (int lateral = 1; lateral <= 13; lateral++) {
            BlockKind kind = lateral == 1 || lateral == 13
                    ? BlockKind.POLISHED_TUFF
                    : BlockKind.UPPER_IRON_TRAPDOOR;
            out.add(new Cell(9, lateral, kind));
        }
        // Exactly five exposed wall courses before the roof/cap block.
        for (int row = 10; row <= 14; row++) {
            out.add(new Cell(row, 1, BlockKind.POLISHED_TUFF_WALL));
            out.add(new Cell(row, 13, BlockKind.POLISHED_TUFF_WALL));
        }
        out.add(new Cell(15, 1, BlockKind.POLISHED_TUFF));
        out.add(new Cell(15, 13, BlockKind.POLISHED_TUFF));
        out.add(new Cell(16, 1, BlockKind.DOUBLE_SMOOTH_STONE_SLAB));
        out.add(new Cell(16, 13, BlockKind.DOUBLE_SMOOTH_STONE_SLAB));
        return List.copyOf(out);
    }
}
