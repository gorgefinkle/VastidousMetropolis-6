package ch.k42.metropolis.grid.urbanGrid.parcel;

import java.util.List;

/**
 * Bukkit-independent bit encoding for the four reciprocal parcel cutout sides.
 * The value is persisted as one byte in the building chunk's PDC.
 */
public final class ParcelCutoutDirectionMask {
    public static final int NORTH = 1;
    public static final int EAST = 2;
    public static final int SOUTH = 4;
    public static final int WEST = 8;
    public static final int ALL = NORTH | EAST | SOUTH | WEST;

    private ParcelCutoutDirectionMask() { }

    /** A persisted cutout is always owned by a building chunk and one distinct cardinal road chunk. */
    public record CutoutPair(int buildingX, int buildingZ, int roadX, int roadZ) {
        public CutoutPair {
            if (fromAdjacentChunks(buildingX, buildingZ, roadX, roadZ) == 0) {
                throw new IllegalArgumentException("Cutout pair must contain distinct cardinally adjacent chunks");
            }
        }
    }

    /**
     * The four possible road neighbors of a just-completed building slice.
     * Overflow slices use the same pair orientation as ordinary building slices:
     * the pasted slice is the building; only one of its four neighbors may be a road.
     */
    public static List<CutoutPair> adjacentRoadPairs(int buildingX, int buildingZ) {
        return List.of(
                new CutoutPair(buildingX, buildingZ, buildingX, buildingZ - 1),
                new CutoutPair(buildingX, buildingZ, buildingX, buildingZ + 1),
                new CutoutPair(buildingX, buildingZ, buildingX - 1, buildingZ),
                new CutoutPair(buildingX, buildingZ, buildingX + 1, buildingZ));
    }

    public static int withDirection(int mask, int directionBit) {
        if ((directionBit & ALL) == 0 || (directionBit & (directionBit - 1)) != 0) {
            throw new IllegalArgumentException("directionBit must be one of NORTH/EAST/SOUTH/WEST");
        }
        return mask | directionBit;
    }

    public static boolean contains(int mask, int directionBit) {
        return (mask & directionBit) != 0;
    }

    public static int fromAdjacentChunks(int buildingX, int buildingZ, int roadX, int roadZ) {
        int dx = roadX - buildingX;
        int dz = roadZ - buildingZ;
        if (dx == 0 && dz == -1) return NORTH;
        if (dx == 1 && dz == 0) return EAST;
        if (dx == 0 && dz == 1) return SOUTH;
        if (dx == -1 && dz == 0) return WEST;
        return 0;
    }
}
