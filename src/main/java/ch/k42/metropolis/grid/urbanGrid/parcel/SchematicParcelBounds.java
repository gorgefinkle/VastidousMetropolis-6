package ch.k42.metropolis.grid.urbanGrid.parcel;

/** Block-space intersection of an authored schematic footprint and its declared parcel chunks. */
public final class SchematicParcelBounds {
    public record Footprint(int minX, int maxX, int minZ, int maxZ) {
        public boolean contains(int x, int z) {
            return x >= minX && x <= maxX && z >= minZ && z <= maxZ;
        }
    }

    private SchematicParcelBounds() { }

    /**
     * Clips schematic content to the parcel's declared chunk rectangle.
     * Blocks beyond that rectangle are overflow, not parcel-owned content.
     */
    public static Footprint clip(int anchorChunkX, int anchorChunkZ,
                                 int parcelChunksX, int parcelChunksZ,
                                 int schematicWidth, int schematicLength) {
        if (parcelChunksX <= 0 || parcelChunksZ <= 0
                || schematicWidth <= 0 || schematicLength <= 0) {
            throw new IllegalArgumentException("parcel and schematic dimensions must be positive");
        }
        long minX = Math.multiplyExact((long) anchorChunkX, 16L);
        long minZ = Math.multiplyExact((long) anchorChunkZ, 16L);
        long parcelMaxX = Math.multiplyExact((long) anchorChunkX + parcelChunksX, 16L) - 1L;
        long parcelMaxZ = Math.multiplyExact((long) anchorChunkZ + parcelChunksZ, 16L) - 1L;
        long schematicMaxX = minX + schematicWidth - 1L;
        long schematicMaxZ = minZ + schematicLength - 1L;
        return new Footprint(Math.toIntExact(minX), Math.toIntExact(Math.min(parcelMaxX, schematicMaxX)),
                Math.toIntExact(minZ), Math.toIntExact(Math.min(parcelMaxZ, schematicMaxZ)));
    }
}
