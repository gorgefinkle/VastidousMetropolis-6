package ch.k42.metropolis.grid.urbanGrid;

import ch.k42.metropolis.grid.urbanGrid.layout.WorldLayout;

/** Bounded candidate-footprint tests; never scans an entire production tile. */
public final class CreekFrameCapacity {
    private CreekFrameCapacity() {}

    public static boolean allows(int plannedKind, boolean belongsToOriginalBlock,
                                 boolean survivingPlannedStreet) {
        return (plannedKind == WorldLayout.STREET && survivingPlannedStreet)
                || plannedKind == WorldLayout.LANE
                || (plannedKind == WorldLayout.BLOCK && belongsToOriginalBlock);
    }

    public static boolean fullyWrapped(boolean north, boolean south, boolean east, boolean west) {
        return north && south && east && west;
    }

    @FunctionalInterface
    public interface ProtectedCell {
        boolean isProtected(int chunkX, int chunkZ);
    }

    @FunctionalInterface
    public interface RoadCell {
        boolean isRoad(int chunkX, int chunkZ);
    }

    /**
     * Blocks a schematic that occupies a protected cell, touches one directly,
     * or has one two cardinal steps away without an actual road parcel in the
     * intervening cell. A surviving RoadParcel/HighwayParcel is the only
     * acceptable one-chunk separator.
     */
    public static boolean hasUnseparatedProtectedContact(
            int baseX, int baseZ, int sizeX, int sizeZ,
            ProtectedCell protectedCell, RoadCell roadCell) {
        if (protectedCell == null || sizeX <= 0 || sizeZ <= 0) return false;
        final int[] dx = {0, 1, 0, -1};
        final int[] dz = {-1, 0, 1, 0};
        for (int x = baseX; x < baseX + sizeX; x++) {
            for (int z = baseZ; z < baseZ + sizeZ; z++) {
                if (protectedCell.isProtected(x,z)) return true;
                for (int side = 0; side < 4; side++) {
                    int midX = x + dx[side], midZ = z + dz[side];
                    if (protectedCell.isProtected(midX,midZ)) return true;
                    int bankX = midX + dx[side], bankZ = midZ + dz[side];
                    if (protectedCell.isProtected(bankX,bankZ)
                            && (roadCell == null || !roadCell.isRoad(midX,midZ))) return true;
                }
            }
        }
        return false;
    }
}
