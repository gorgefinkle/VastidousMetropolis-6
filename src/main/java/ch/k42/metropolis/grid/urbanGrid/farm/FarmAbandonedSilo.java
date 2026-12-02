package ch.k42.metropolis.grid.urbanGrid.farm;

/**
 * Chunk-clipped adapter for the new abandoned silo and its detached lower
 * laboratory / fallout-shelter facility.
 */
final class FarmAbandonedSilo extends FarmFeature {
    static final int HALF_FOOTPRINT = FarmAbandonedSiloGeometry.EXTENT;

    private final int cx, cz, groundY;
    private final long seed;
    private final int orientation, hatchState, facilityType;
    private final boolean flooded;
    private static final int SURFACE_MIN_OFFSET = -48;
    private static final int SURFACE_MAX_OFFSET = 47;

    FarmAbandonedSilo(int cx, int cz, int groundY, long seed,
                      int orientation, int hatchState, int facilityType,
                      boolean flooded) {
        super(cx - HALF_FOOTPRINT, cz - HALF_FOOTPRINT,
              cx + HALF_FOOTPRINT, cz + HALF_FOOTPRINT);
        this.cx = cx;
        this.cz = cz;
        this.groundY = groundY;
        this.seed = seed;
        this.orientation = orientation;
        this.hatchState = hatchState;
        this.facilityType = facilityType;
        this.flooded = flooded;
    }

    @Override
    boolean reserves(int x, int z) {
        return x >= this.cx + SURFACE_MIN_OFFSET && x <= this.cx + SURFACE_MAX_OFFSET
                && z >= this.cz + SURFACE_MIN_OFFSET && z <= this.cz + SURFACE_MAX_OFFSET;
    }

    @Override
    void paint(FarmPainter painter) {
        FarmAbandonedSiloGeometry.paint(new FarmAbandonedSiloGeometry.Sink() {
            @Override
            public void set(int x, int y, int z, int id, int data) {
                painter.set(x, y, z, id, data);
            }

            @Override
            public void chest(int x, int y, int z, int facing, int salt, int tier) {
                painter.chest(x, y, z, facing, salt, tier);
            }
        }, this.cx, this.cz, this.groundY, painter.minY, this.seed,
                this.orientation, this.hatchState, this.facilityType, this.flooded);
    }
}
