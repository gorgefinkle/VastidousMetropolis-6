package ch.k42.metropolis.grid.urbanGrid.farm;

/**
 * Optional detached underground facility associated with a missile silo.
 * Its bounds cover only the one-way connector and annex, never the silo's
 * other chunks or any surface footprint.
 */
final class FarmSiloAnnex extends FarmFeature {
    private final int cx, cz, groundY, direction;
    private final long seed;
    private final boolean laboratory;

    FarmSiloAnnex(int cx, int cz, int groundY, long seed, int direction, boolean laboratory) {
        super(minX(cx, direction), minZ(cz, direction),
                maxX(cx, direction), maxZ(cz, direction));
        this.cx = cx;
        this.cz = cz;
        this.groundY = groundY;
        this.seed = seed;
        this.direction = Math.floorMod(direction, 4);
        this.laboratory = laboratory;
    }

    private static int minX(int cx, int direction) {
        switch (Math.floorMod(direction, 4)) {
            case FarmSiloAnnexGeometry.POS_X: return cx + FarmSiloAnnexGeometry.MIN_ALONG;
            case FarmSiloAnnexGeometry.NEG_X: return cx - FarmSiloAnnexGeometry.MAX_ALONG;
            default: return cx - FarmSiloAnnexGeometry.MAX_SIDE;
        }
    }

    private static int maxX(int cx, int direction) {
        switch (Math.floorMod(direction, 4)) {
            case FarmSiloAnnexGeometry.POS_X: return cx + FarmSiloAnnexGeometry.MAX_ALONG;
            case FarmSiloAnnexGeometry.NEG_X: return cx - FarmSiloAnnexGeometry.MIN_ALONG;
            default: return cx + FarmSiloAnnexGeometry.MAX_SIDE;
        }
    }

    private static int minZ(int cz, int direction) {
        switch (Math.floorMod(direction, 4)) {
            case FarmSiloAnnexGeometry.POS_Z: return cz + FarmSiloAnnexGeometry.MIN_ALONG;
            case FarmSiloAnnexGeometry.NEG_Z: return cz - FarmSiloAnnexGeometry.MAX_ALONG;
            default: return cz - FarmSiloAnnexGeometry.MAX_SIDE;
        }
    }

    private static int maxZ(int cz, int direction) {
        switch (Math.floorMod(direction, 4)) {
            case FarmSiloAnnexGeometry.POS_Z: return cz + FarmSiloAnnexGeometry.MAX_ALONG;
            case FarmSiloAnnexGeometry.NEG_Z: return cz - FarmSiloAnnexGeometry.MIN_ALONG;
            default: return cz + FarmSiloAnnexGeometry.MAX_SIDE;
        }
    }

    @Override
    void paint(FarmPainter painter) {
        FarmSiloAnnexGeometry.paint(new FarmSiloAnnexGeometry.Sink() {
            @Override
            public void set(int x, int y, int z, int id, int data) {
                painter.set(x, y, z, id, data);
            }

            @Override
            public void chest(int x, int y, int z, int facing, int salt, int tier) {
                painter.chest(x, y, z, facing, salt, tier);
            }
        }, this.cx, this.cz, this.groundY, painter.minY, this.seed,
                this.direction, this.laboratory);
    }
}
