package ch.k42.metropolis.grid.urbanGrid.farm;

/**
 * Chunk-clipped adapter for the abandoned missile silo: a derelict duct on the east side of the plot, two long
 * tunnels to a detached underground facility on the west side (control centre, laboratory or shelter), and
 * nothing of it above ground but a fenced pad around the silo. Takes the layout's orientation, hatch and
 * flooded rolls; the facility type is a stateless function of the site, so the planner's random stream is untouched.
 */
final class FarmMissileSilo extends FarmFeature {
    private final int cx, cz, groundY;
    private final long seed;
    private final int orientation, hatchState;
    private final boolean flooded;
    private final FarmMissileSiloGeometry.Variant variant;

    FarmMissileSilo(int cx, int cz, int groundY, long seed, int orientation, int hatchState, boolean flooded) {
        super(cx - FarmMissileSiloGeometry.HALF_FOOTPRINT, cz - FarmMissileSiloGeometry.HALF_FOOTPRINT,
              cx + FarmMissileSiloGeometry.HALF_FOOTPRINT, cz + FarmMissileSiloGeometry.HALF_FOOTPRINT);
        this.cx = cx;
        this.cz = cz;
        this.groundY = groundY;
        this.seed = seed;
        this.orientation = orientation;
        this.hatchState = hatchState;
        this.flooded = flooded;
        // the layout has no third roll for this, so the facility type is a stateless function of the site
        FarmMissileSiloGeometry.Variant[] all = FarmMissileSiloGeometry.Variant.values();
        this.variant = all[(int) Math.floorMod(FarmRandom.hash(seed, cx, cz, 0x2310), (long) all.length)];
    }

    /** Only the 6x6-chunk surface plot is withheld from fields; everything underground lies inside it. */
    @Override
    boolean reserves(int x, int z) {
        return x >= this.cx - 48 && x <= this.cx + 47 && z >= this.cz - 48 && z <= this.cz + 47;
    }

    @Override
    void paint(FarmPainter painter) {
        // The complex has iron bars and glass panes far below the surface; ask the painter's pane/bar
        // connection pass to look that deep in this chunk (and on its seams).
        painter.deepPaneScan = Math.max(painter.deepPaneScan, FarmMissileSiloGeometry.PANE_SCAN_DEPTH);
        FarmMissileSiloGeometry.paint(new FarmMissileSiloGeometry.Sink() {
            @Override
            public void set(int x, int y, int z, int id, int data) {
                painter.set(x, y, z, id, data);
            }

            @Override
            public void chest(int x, int y, int z, int facing, int salt, int tier) {
                painter.chestGuaranteed(x, y, z, facing, salt, tier);
            }

            @Override
            public int[] clip() {
                return new int[]{painter.minX, painter.minZ, painter.maxX, painter.maxZ};
            }
        }, this.cx, this.cz, this.groundY, painter.minY, this.seed, this.variant,
                this.orientation, this.hatchState, this.flooded ? 1 : 0);
    }
}
