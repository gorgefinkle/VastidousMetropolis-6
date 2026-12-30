package ch.k42.metropolis.grid.urbanGrid;

import ch.k42.metropolis.grid.urbanGrid.layout.WorldLayout;

/**
 * World-plan-only reservation permission for a creek-side district replacement
 * ring. The same cell gets the same answer whichever 64x64 tile is generated
 * first. A street is reusable only when the immutable road plan keeps it.
 */
public final class CreekFrameCapacity {
    private CreekFrameCapacity() {}

    /**
     * A replacement ring can reuse an existing surviving public road or move
     * inward over the SAME original city block. A planned street marked for
     * dissolution is not spare road capacity; it belongs to Morphomos.
     */
    public static boolean allows(int plannedKind, boolean belongsToOriginalBlock,
                                 boolean survivingPlannedStreet) {
        return (plannedKind == WorldLayout.STREET && survivingPlannedStreet)
                || plannedKind == WorldLayout.LANE
                || (plannedKind == WorldLayout.BLOCK && belongsToOriginalBlock);
    }

    /** A schematic district is valid only when every side has a real road. */
    public static boolean fullyWrapped(boolean north, boolean south, boolean east, boolean west) {
        return north && south && east && west;
    }

    @FunctionalInterface
    public interface ProtectedCell {
        boolean isProtected(int chunkX, int chunkZ);
    }

    /**
     * A schematic may neither occupy a reserved creek cell nor touch one
     * cardinally. A real road parcel between the two makes the check false.
     */
    public static boolean touchesProtectedCell(int baseX, int baseZ, int sizeX, int sizeZ,
                                               ProtectedCell protectedCell) {
        if (protectedCell == null || sizeX <= 0 || sizeZ <= 0) return false;
        for (int x = baseX; x < baseX + sizeX; x++) {
            for (int z = baseZ; z < baseZ + sizeZ; z++) {
                if (protectedCell.isProtected(x, z)
                        || protectedCell.isProtected(x, z - 1)
                        || protectedCell.isProtected(x + 1, z)
                        || protectedCell.isProtected(x, z + 1)
                        || protectedCell.isProtected(x - 1, z)) return true;
            }
        }
        return false;
    }
}
