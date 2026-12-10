package ch.k42.metropolis.grid.urbanGrid.parcel;

/** Pure acceptance policy for highway-side retaining wall segments. */
final class HighwayRiverWallPolicy {
    static final int MIN_TERRAIN_DROP_BLOCKS = 4;
    static final int MIN_CONSECUTIVE_DROP_COLUMNS = 3;
    static final int EDGE_COLUMNS = 16;

    private HighwayRiverWallPolicy() { }

    static Assessment assess(boolean[] waterAtEdge, int[] groundY, int roadSurfaceY) {
        if (waterAtEdge == null || groundY == null
                || waterAtEdge.length != EDGE_COLUMNS || groundY.length != EDGE_COLUMNS) {
            throw new IllegalArgumentException("Highway wall assessment requires exactly 16 edge columns");
        }

        boolean water = false;
        for (boolean wet : waterAtEdge) water |= wet;
        boolean[] wallColumns = new boolean[EDGE_COLUMNS];
        int lowestQualifyingGroundY = Integer.MAX_VALUE;

        if (water) {
            java.util.Arrays.fill(wallColumns, true);
            return new Assessment(true, true, false, Integer.MAX_VALUE, wallColumns, groundY.clone());
        }

        int runStart = -1;
        int runLength = 0;
        for (int i = 0; i <= EDGE_COLUMNS; i++) {
            boolean low = i < EDGE_COLUMNS
                    && roadSurfaceY - groundY[i] >= MIN_TERRAIN_DROP_BLOCKS;
            if (low) {
                if (runLength == 0) runStart = i;
                runLength++;
                continue;
            }
            if (runLength >= MIN_CONSECUTIVE_DROP_COLUMNS) {
                for (int c = runStart; c < runStart + runLength; c++) {
                    wallColumns[c] = true;
                    lowestQualifyingGroundY = Math.min(lowestQualifyingGroundY, groundY[c]);
                }
            }
            runStart = -1;
            runLength = 0;
        }

        boolean terrainDrop = lowestQualifyingGroundY != Integer.MAX_VALUE;
        return new Assessment(terrainDrop, false, terrainDrop,
                lowestQualifyingGroundY, wallColumns, groundY.clone());
    }

    record Assessment(boolean required, boolean waterAtEdge, boolean terrainDrop,
                      int lowestQualifyingGroundY, boolean[] wallColumns, int[] groundLevels) {
        boolean wallAtColumn(int column) {
            return column >= 0 && column < EDGE_COLUMNS && this.wallColumns[column];
        }

        int groundY(int column) {
            if (column < 0 || column >= EDGE_COLUMNS) {
                throw new IndexOutOfBoundsException("Highway edge column " + column);
            }
            return this.groundLevels[column];
        }
    }
}
