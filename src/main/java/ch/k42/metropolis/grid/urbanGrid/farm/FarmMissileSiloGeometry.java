package ch.k42.metropolis.grid.urbanGrid.farm;

/**
 * Pure block geometry for the rare abandoned missile-silo landmark.
 *
 * A decommissioned launch facility: collapsed fence, half-slid closure lid, a rotted
 * catwalk shaft with black water in the bottom, a ruined blockhouse over a spiral
 * stair, and a flooded launch-control level. Two of the three variants carry a large
 * underground complex (a research laboratory or a civil-defence fallout shelter).
 *
 * The feature is deliberately self-contained: every call is a deterministic function
 * of site coordinates, seed and variant, and the sink may clip the result to one
 * chunk. No world reads, chunk loads or follow-up repair pass.
 */
final class FarmMissileSiloGeometry {
    interface Sink {
        void set(int x, int y, int z, int id, int data);
        void chest(int x, int y, int z, int facing, int salt, int tier);

        /** Optional world-space window {minX, minZ, maxX, maxZ}; writes outside it may be skipped. */
        default int[] clip() { return null; }
    }

    enum Variant { DECOMMISSIONED, LABORATORY, SHELTER }

    /** The whole complex sits inside a square of this half-width around the site centre. */
    static final int HALF_FOOTPRINT = 46;
    /** Blocks from the surface down to the top of the duct floor. */
    static final int SHAFT_DEPTH = 46;
    /** How far below the surface the painter must scan for bar/pane connections (floor slab is at -47). */
    static final int PANE_SCAN_DEPTH = 52;
    /** Floor row of the launch-control level, relative to the surface (u). */
    static final int CONTROL_FLOOR = -31;

    private FarmMissileSiloGeometry() { }

    static void paint(Sink out, int cx, int cz, int h, int minY, long seed, Variant variant) {
        paint(out, cx, cz, h, minY, seed, variant, -1, -1, -1);
    }

    /**
     * @param orientation quarter turn 0..3 from the farm layout, or negative to derive it from the site hash
     * @param hatchState  0..3 from the layout (how far the lid has been pulled), or negative to roll it here
     * @param flooded     1 = the duct holds a deep flood (6 or 8 layers), 0 = shallow (2 or 4), negative = roll here
     */
    static void paint(Sink out, int cx, int cz, int h, int minY, long seed, Variant variant,
                      int orientation, int hatchState, int flooded) {
        // A site that would dig below the world floor is simply not built; it can't be walked anyway.
        if (h - 50 < minY) return;
        MissileSiloCanvas site = new MissileSiloCanvas(out, cx, cz, h, minY, seed, orientation);
        // The silo sits on the east side of the plot; the facilities lie to the west, reached only by tunnel.
        MissileSiloCanvas silo = site.shifted(MissileSiloFacility.SILO_X, 0);
        MissileSiloProps siteProps = new MissileSiloProps(site);
        MissileSiloProps siloProps = new MissileSiloProps(silo);

        int slide = hatchState < 0 ? 8 + site.pick(1, 0, 0, 2001, 6)       // lid pulled 8..13 blocks west
                : 8 + Math.min(3, hatchState) + site.pick(1, 0, 0, 2001, 3);
        int flood = flooded < 0 ? 2 + 2 * site.pick(2, 0, 0, 2002, 4)      // 2,4,6,8 layers; top stays below the south mouth sill
                : (flooded > 0 ? 6 : 2) + 2 * site.pick(2, 0, 0, 2002, 2);
        boolean missile = site.unit(3, 0, 0, 2003) < 0.35;

        MissileSiloSurface surface = new MissileSiloSurface(silo, siloProps);
        MissileSiloFacility facility = new MissileSiloFacility(site, siteProps, variant);
        MissileSiloShaft shaft = new MissileSiloShaft(silo, siloProps, slide, flood, missile);

        // Order matters: ground first; tunnels and facilities next; the shaft after them so its wall
        // lining and tunnel mouths win where they meet; surface props last so nothing buries them.
        surface.ground();
        facility.paint();
        shaft.paint();
        surface.structures();
    }
}
