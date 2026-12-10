package ch.k42.metropolis.grid.urbanGrid.signs;

import java.util.ArrayList;
import java.util.List;

/**
 * The user's 16 x 16 highway signpost support footprint, viewed as a Y-Z
 * elevation and placed in the chunk at a depth of two blocks from the entry
 * edge. Row zero is the top of the drawing; row fifteen is road level.
 *
 * Lateral coordinates are driver's left-to-right, so the same pattern can be
 * rotated into each cardinal incoming carriageway without recentering it.
 */
public final class HighwaySignpostLayout {
    public static final int NORTH = 0, EAST = 1, SOUTH = 2, WEST = 3;
    public static final int ROAD_SURFACE_Y = 63;
    public static final int SUPPORT_DEPTH = 2;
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

    /** Top-down drawing row to world height, with row fifteen sitting at road level. */
    public static int worldY(int row) {
        if (row < 0 || row > 15) throw new IllegalArgumentException("row must be in 0..15");
        return ROAD_SURFACE_Y + 15 - row;
    }

    private static List<Cell> buildCells() {
        List<Cell> out = new ArrayList<>(55);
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
        for (int row = 10; row <= 14; row++) {
            out.add(new Cell(row, 1, BlockKind.POLISHED_TUFF_WALL));
            out.add(new Cell(row, 13, BlockKind.POLISHED_TUFF_WALL));
        }
        out.add(new Cell(15, 1, BlockKind.DOUBLE_SMOOTH_STONE_SLAB));
        out.add(new Cell(15, 13, BlockKind.DOUBLE_SMOOTH_STONE_SLAB));
        return List.copyOf(out);
    }
}
