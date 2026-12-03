package ch.k42.metropolis.grid.urbanGrid.farm;

/**
 * Abandoned missile silo geometry with an accessible hollow rocket remnant.
 * All coordinates are local to the silo and transformed into one of four
 * cardinal site orientations. The Sink is chunk-clipped by FarmPainter.
 */
final class FarmAbandonedSiloGeometry {
    interface Sink {
        void set(int x, int y, int z, int id, int data);
        void chest(int x, int y, int z, int facing, int salt, int tier);
    }

    enum HatchState { SEALED, AJAR, HALF_OPEN, JAMMED }

    static final int EXTENT = 63;

    // 1.12 legacy palette, resolved by FarmPainter/LegacyBlocks.
    private static final int AIR = 0, STONE = 1, DIRT = 3, COBBLE = 4;
    private static final int PLANKS = 5, WATER = 9, GLASS = 20, BED = 26;
    private static final int COBWEB = 30, WOOL = 35, IRON_BLOCK = 42, LOG = 17, BOOKSHELF = 47;
    private static final int OBSIDIAN = 49, TORCH = 50, CHEST = 54;
    private static final int FURNACE = 61, WOOD_DOOR = 64, LADDER = 65;
    private static final int STAIRS = 67, IRON_DOOR = 71, STONE_BUTTON = 77;
    private static final int STONE_SLAB = 44;
    private static final int FENCE = 85, STONE_BRICKS = 98, IRON_BARS = 101;
    private static final int GLASS_PANE = 102, CAULDRON = 118, REDSTONE_LAMP = 123;
    private static final int REDSTONE_LAMP_ON = 124, WOOD_SLAB = 126;
    private static final int TERRACOTTA = 159, HAY = 170, HOPPER = 154;
    private static final int BREWING_STAND = 117, REDSTONE_BLOCK = 152;
    private static final int DISPENSER = 23, PUMPKIN = 86, WHEAT = 59, TNT = 46;
    private static final int TIER_LOW = 0, TIER_MID = 1, TIER_TOP = 2;

    private final Sink out;
    private final int cx, cz, groundY, minY;
    private final long seed;
    private final int orientation;
    private final HatchState hatchState;
    private final boolean flooded;
    private final int shaftBottom;

    private FarmAbandonedSiloGeometry(Sink out, int cx, int cz, int groundY,
                                      int minY, long seed, int orientation,
                                      int hatchIndex, boolean flooded) {
        this.out = out;
        this.cx = cx;
        this.cz = cz;
        this.groundY = groundY;
        this.minY = minY;
        this.seed = seed;
        this.orientation = Math.floorMod(orientation, 4);
        this.hatchState = HatchState.values()[Math.floorMod(hatchIndex, HatchState.values().length)];
        this.flooded = flooded;
        int shaftDepth = Math.max(minY + 12, groundY - 64);
        this.shaftBottom = Math.max(minY + 8, shaftDepth - 2);
    }

    static void paint(Sink out, int cx, int cz, int groundY, int minY,
                      long seed, int orientation, int hatchIndex,
                      boolean flooded) {
        FarmAbandonedSiloGeometry g = new FarmAbandonedSiloGeometry(
                out, cx, cz, groundY, minY, seed, orientation,
                hatchIndex, facilityIndex, flooded);
        g.paint();
    }

    private void paint() {
        clearShaft();
        paintShaftShell();
        paintShaftButtresses();
        paintMissileRemnant();
        paintCatwalk(shaftBottom + 12, 0, 180);
        paintCatwalk(shaftBottom + 26, 90, 270);
        paintCatwalk(shaftBottom + 40, 180, 360);
        paintCatwalk(shaftBottom + 54, 270, 450);
        paintProtectedAccessLanding();
        if (flooded) paintFlooding();
        paintMonumentalHatch();
    }

    private int[] world(int u, int v) {
        return switch (this.orientation) {
            case 0 -> new int[]{this.cx + u, this.cz + v};
            case 1 -> new int[]{this.cx - v, this.cz + u};
            case 2 -> new int[]{this.cx - u, this.cz - v};
            default -> new int[]{this.cx + v, this.cz - u};
        };
    }

    private void put(int u, int y, int v, int id, int data) {
        if (Math.abs(u) > EXTENT || Math.abs(v) > EXTENT || y < this.minY || y >= 320) return;
        int[] p = world(u, v);
        this.out.set(p[0], y, p[1], id, data);
    }

    private void chest(int u, int y, int v, int facing, int salt, int tier) {
        int[] p = world(u, v);
        int[] d = switch (facing) {
            case 2 -> new int[]{0, -1};
            case 3 -> new int[]{0, 1};
            case 4 -> new int[]{-1, 0};
            default -> new int[]{1, 0};
        };
        int wx = d[0], wz = d[1];
        int rx, rz;
        switch (this.orientation) {
            case 0 -> { rx = wx; rz = wz; }
            case 1 -> { rx = -wz; rz = wx; }
            case 2 -> { rx = -wx; rz = -wz; }
            default -> { rx = wz; rz = -wx; }
        }
        int rotated = rx == 0 ? (rz < 0 ? 2 : 3) : (rx < 0 ? 4 : 5);
        this.out.chest(p[0], y, p[1], rotated, salt, tier);
    }

    private void fill(int u0, int u1, int y0, int y1, int v0, int v1, int id, int data) {
        for (int u = Math.min(u0, u1); u <= Math.max(u0, u1); u++)
            for (int v = Math.min(v0, v1); v <= Math.max(v0, v1); v++)
                for (int y = Math.min(y0, y1); y <= Math.max(y0, y1); y++)
                    put(u, y, v, id, data);
    }

    private void clearBox(int u0, int u1, int y0, int y1, int v0, int v1) {
        fill(u0, u1, y0, y1, v0, v1, AIR, 0);
    }

    private void wallU(int u, int v0, int v1, int y0, int y1,
                       int id, int data, int gapCenter, int gapWidth) {
        for (int v = v0; v <= v1; v++) {
            if (gapWidth > 0 && Math.abs(v - gapCenter) < gapWidth) continue;
            for (int y = y0; y <= y1; y++) put(u, y, v, id, data);
        }
    }

    private void wallV(int v, int u0, int u1, int y0, int y1,
                       int id, int data, int gapCenter, int gapWidth) {
        for (int u = u0; u <= u1; u++) {
            if (gapWidth > 0 && Math.abs(u - gapCenter) < gapWidth) continue;
            for (int y = y0; y <= y1; y++) put(u, y, v, id, data);
        }
    }

    private void doorU(int u, int floor, int centerV, int id, int facing) {
        put(u, floor + 1, centerV, id, facing);
        put(u, floor + 2, centerV, id, facing | 8);
    }

    private void doorV(int v, int floor, int centerU, int id, int facing) {
        put(centerU, floor + 1, v, id, facing);
        put(centerU, floor + 2, v, id, facing | 8);
    }


    private void clearShaft() {
        for (int u = -20; u <= 20; u++) {
            for (int v = -20; v <= 20; v++) {
                double d = Math.hypot(u, v);
                if (d > 17.35) continue;
                for (int y = this.shaftBottom; y <= this.groundY + 1; y++) put(u, y, v, AIR, 0);
            }
        }
    }


    private void paintShaftShell() {
        for (int u = -21; u <= 21; u++) {
            for (int v = -21; v <= 21; v++) {
                double d = Math.hypot(u, v);
                if (d < 17.35 || d > 20.8) continue;
                for (int y = this.shaftBottom; y <= this.groundY - 1; y++) {
                    int id = d > 19.5 ? STONE_BRICKS : (d > 18.5 ? OBSIDIAN : IRON_BLOCK);
                    int data = 0;
                    if (id == STONE_BRICKS) {
                        double weather = FarmRandom.unit(this.seed, this.cx + u, this.cz + v, y + 120);
                        data = weather < .12 ? 2 : weather < .20 ? 1 : 0;
                    }
                    put(u, y, v, id, data);
                }
            }
        }
        // Deep collar bands are tied into the shell, not floating as rings.
        for (int y = this.shaftBottom + 8; y < this.groundY - 5; y += 12) {
            for (int u = -20; u <= 20; u++) {
                for (int v = -20; v <= 20; v++) {
                    double d = Math.hypot(u, v);
                    if (d >= 18.0 && d <= 20.8) put(u, y, v, IRON_BLOCK, 0);
                }
            }
        }
    }

    private void paintShaftButtresses() {
        for (int degrees = 0; degrees < 360; degrees += 45) {
            double a = Math.toRadians(degrees);
            int ru = (int) Math.round(Math.cos(a) * 18.5);
            int rv = (int) Math.round(Math.sin(a) * 18.5);
            for (int y = this.shaftBottom + 1; y <= this.groundY - 2; y++) {
                put(ru, y, rv, STONE_BRICKS, 0);
                put(ru + (Math.abs(ru) > Math.abs(rv) ? 0 : 1), y,
                        rv + (Math.abs(ru) > Math.abs(rv) ? 1 : 0), IRON_BLOCK, 0);
            }
            // Radial transfer beams connect the inner shaft structure to the shell.
            for (int r = 5; r <= 18; r++) {
                int u = (int) Math.round(Math.cos(a) * r);
                int v = (int) Math.round(Math.sin(a) * r);
                put(u, this.shaftBottom + 12, v, STONE_BRICKS, 0);
                put(u, this.shaftBottom + 26, v, STONE_BRICKS, 0);
                put(u, this.shaftBottom + 40, v, STONE_BRICKS, 0);
                put(u, this.shaftBottom + 54, v, STONE_BRICKS, 0);
            }
        }
    }

    private void paintMissileRemnant() {
        int bottom = this.shaftBottom + 4;
        int top = this.groundY - 17;
        // A new abandoned casing: hollow, corroded, and supported by a compact
        // lower cradle. It is not the old four-post launch gantry.
        for (int y = bottom; y <= top; y++) {
            double t = (y - bottom) / (double) Math.max(1, top - bottom);
            double radius = t < .10 ? 4.8 : t > .82 ? Math.max(.8, 3.4 * (1.0 - (t - .82) / .18)) : 3.4;
            int reach = (int) Math.ceil(radius);
            for (int u = -reach; u <= reach; u++) {
                for (int v = -reach; v <= reach; v++) {
                    double d = Math.hypot(u, v);
                    if (d > radius || d < radius - 1.1) continue;
                    int material = IRON_BLOCK;
                    int data = 0;
                    double rust = FarmRandom.unit(this.seed, this.cx + u * 11 + y, this.cz + v, 2201);
                    if (rust < .18) { material = TERRACOTTA; data = 12; }
                    else if (rust < .28) { material = TERRACOTTA; data = 1; }
                    else if (rust < .34) { material = STONE_BRICKS; data = 2; }
                    put(u, y, v, material, data);
                }
            }
            // A deliberate lower access breach lets the player enter the hollow casing.
            if (u == 3 && v == 0 && y >= bottom + 1 && y <= bottom + 4) {
                put(u, y, v, AIR, 0);
            }
        }
        for (int u = -7; u <= 7; u++) {
            for (int v = -7; v <= 7; v++) {
                double d = Math.hypot(u, v);
                if (d >= 5.2 && d <= 7.0) put(u, bottom, v, STONE_BRICKS, 0);
            }
        }

        // A grounded cargo deck inside the rocket casing, with a top-tier loot chest
        // and a small, visible TNT payload secured around it.
        for (int u = -2; u <= 2; u++) {
            for (int v = -2; v <= 2; v++) {
                if (Math.hypot(u, v) <= 2.35) put(u, bottom + 1, v, STONE_BRICKS, 0);
            }
        }
        chest(0, bottom + 2, 0, 2, 7319, TIER_TOP);
        for (int[] p : new int[][]{{-2,0},{2,0},{0,-2},{0,2}}) {
            put(p[0], bottom + 2, p[1], TNT, 0);
        }
        for (int y : new int[]{bottom + 15, bottom + 32}) {
            for (int degrees = 0; degrees < 360; degrees += 90) {
                double a = Math.toRadians(degrees);
                for (int r = 5; r <= 14; r++) {
                    int u = (int) Math.round(Math.cos(a) * r);
                    int v = (int) Math.round(Math.sin(a) * r);
                    put(u, y, v, IRON_BLOCK, 0);
                    put(u, y + 1, v, STONE_BRICKS, 0);
                }
            }
        }
    }

    private void paintCatwalk(int y, int startDegrees, int endDegrees) {
        // Four staggered maintenance arcs; the shaft remains open and the
        // walking surfaces are tied to radial beams and the outer shell.
        for (int u = -16; u <= 16; u++) {
            for (int v = -16; v <= 16; v++) {
                double d = Math.hypot(u, v);
                if (d < 12.2 || d > 14.7) continue;
                double angle = Math.toDegrees(Math.atan2(v, u));
                if (!angleInArc(angle, startDegrees, endDegrees)) continue;
                put(u, y, v, STONE_SLAB, 5);
                if (d > 14.0) {
                    put(u, y + 1, v, STONE_BRICKS, 0);
                }
            }
        }
        // Solid wall parapets replace fragile bar fragments.
        for (int u = -16; u <= 16; u++) {
            for (int v = -16; v <= 16; v++) {
                double d = Math.hypot(u, v);
                if (d < 14.0 || d > 15.3) continue;
                double angle = Math.toDegrees(Math.atan2(v, u));
                if (angleInArc(angle, startDegrees, endDegrees)) {
                    put(u, y + 1, v, STONE_BRICKS, 0);
                }
            }
        }
    }

    private boolean angleInArc(double angle, int start, int end) {
        while (angle < start) angle += 360.0;
        while (angle >= start + 360.0) angle -= 360.0;
        return angle <= end;
    }

    private void paintProtectedAccessLanding() {
        int landingY = this.groundY - 10;
        // A protected maintenance vestibule under the hatch. The ladder ends
        // on this landing; it does not emerge through the surface by itself.
        clearBox(-18, -10, landingY + 1, this.groundY - 3, -4, 4);
        fill(-18, -10, landingY, landingY, -4, 4, STONE_BRICKS, 0);
        wallU(-18, -4, 4, landingY + 1, this.groundY - 4,
                STONE_BRICKS, 0, 0, 0);
        wallU(-10, -4, 4, landingY + 1, this.groundY - 4,
                STONE_BRICKS, 0, 0, 1);
        doorU(-10, landingY, 0, IRON_DOOR, 1);
        wallV(-4, -18, -10, landingY + 1, this.groundY - 4,
                STONE_BRICKS, 0, -14, 1);
        wallV(4, -18, -10, landingY + 1, this.groundY - 4,
                STONE_BRICKS, 0, -14, 1);
        doorV(4, landingY, -14, IRON_DOOR, 1);
        // Continuous ladder reaches the protected landing and the underside
        // of the hatch; the ceiling ring leaves only the enclosed ladder throat.
        for (int y = this.shaftBottom + 2; y <= this.groundY - 3; y++) {
            put(-14, y, 0, LADDER, 4);
            put(-15, y, 0, STONE_BRICKS, 0);
        }
        for (int u = -17; u <= -11; u++) {
            for (int v = -3; v <= 3; v++) {
                if (u == -14 && v == 0) continue;
                put(u, this.groundY - 2, v, IRON_BLOCK, 0);
            }
        }
        put(-12, landingY + 8, 0, REDSTONE_LAMP_ON, 0);
        put(-16, landingY + 8, 0, REDSTONE_LAMP_ON, 0);
    }


    private void paintFlooding() {
        int waterTop = Math.min(this.groundY - 24, this.shaftBottom + 10);
        for (int u = -15; u <= 15; u++) {
            for (int v = -15; v <= 15; v++) {
                double radius = Math.hypot(u, v);
                if (radius > 5.2 && radius <= 14.8) {
                    for (int y = this.shaftBottom + 1; y <= waterTop; y++) put(u, y, v, WATER, 0);
                }
            }
        }
        // Water has reached the lower equipment deck, but not the main entry
        // hall or upper inhabited floors.
        for (int u = -6; u <= 6; u++) {
            for (int v = -6; v <= 6; v++) {
                if (Math.hypot(u, v) > 5.2 && Math.hypot(u, v) <= 5.6)
                    put(u, this.shaftBottom + 1, v, WATER, 0);
            }
        }
    }

    private void paintMonumentalHatch() {
        // A thick 5-block collar with interlocking, independently displaced
        // panels. This is a true opening in the ground when displaced; no
        // grate, road, gate, guard-post or security perimeter is painted.
        for (int u = -25; u <= 25; u++) {
            for (int v = -25; v <= 25; v++) {
                double d = Math.hypot(u, v);
                if (d >= 18.0 && d <= 25.0) {
                    int id = d < 20.0 ? OBSIDIAN : (d < 22.5 ? IRON_BLOCK : STONE_BRICKS);
                    int data = 0;
                    double rust = FarmRandom.unit(this.seed, this.cx + u, this.cz + v, 2701);
                    if (rust < .11) { id = TERRACOTTA; data = 12; }
                    else if (rust < .17) { id = TERRACOTTA; data = 1; }
                    else if (rust < .21) { id = STONE_BRICKS; data = 2; }
                    put(u, this.groundY, v, id, data);
                    if (d > 22.0 && d < 24.5) put(u, this.groundY + 1, v, STONE_BRICKS, 0);
                }
            }
        }

        int[] offsets = switch (this.hatchState) {
            case SEALED -> new int[]{0,0,0,0,0,0};
            case AJAR -> new int[]{0,1,0,2,0,1};
            case HALF_OPEN -> new int[]{7,5,9,6,10,5};
            case JAMMED -> new int[]{2,10,4,13,1,8};
        };
        double[] angles = new double[6];
        for (int i = 0; i < 6; i++) angles[i] = -Math.PI + (i + .5) * (Math.PI / 3.0);
        for (int u = -18; u <= 18; u++) {
            for (int v = -18; v <= 18; v++) {
                if (Math.hypot(u, v) > 18.0) continue;
                double angle = Math.atan2(v, u);
                int sector = Math.floorMod((int) Math.floor((angle + Math.PI) / (Math.PI / 3.0)), 6);
                int shift = offsets[sector];
                int pu = u + (int) Math.round(Math.cos(angles[sector]) * shift);
                int pv = v + (int) Math.round(Math.sin(angles[sector]) * shift);
                double rust = FarmRandom.unit(this.seed, this.cx + pu, this.cz + pv, 2800 + sector);
                int topId = rust < .13 ? TERRACOTTA : rust < .22 ? STONE_BRICKS : IRON_BLOCK;
                int topData = rust < .13 ? 12 : rust < .18 ? 1 : rust < .22 ? 2 : 0;
                put(pu, this.groundY - 2, pv, STONE_BRICKS, 0);
                put(pu, this.groundY - 1, pv, OBSIDIAN, 0);
                put(pu, this.groundY, pv, topId, topData);
            }
        }
        // Raised mechanical ribs, hinge blocks and anchor plates belong to the
        // panels themselves and move with the sector offset.
        for (int i = 0; i < 6; i++) {
            int shift = offsets[i];
            double a = angles[i];
            for (int r = 5; r <= 16; r += 3) {
                int u = (int) Math.round(Math.cos(a) * (r + shift));
                int v = (int) Math.round(Math.sin(a) * (r + shift));
                put(u, this.groundY + 1, v, IRON_BLOCK, 0);
            }
            int hu = (int) Math.round(Math.cos(a) * (21 + shift));
            int hv = (int) Math.round(Math.sin(a) * (21 + shift));
            for (int du = -1; du <= 1; du++) for (int dv = -1; dv <= 1; dv++)
                put(hu + du, this.groundY + 1, hv + dv, STONE_BRICKS, 0);
            put(hu, this.groundY + 2, hv, IRON_BLOCK, 0);
        }
        // Old, seized actuator housings at four cardinal points.
        for (int[] p : new int[][]{{-23,0},{23,0},{0,-23},{0,23}}) {
            fill(p[0] - 2, p[0] + 2, this.groundY - 1, this.groundY + 2,
                    p[1] - 2, p[1] + 2, OBSIDIAN, 0);
            put(p[0], this.groundY + 3, p[1], TERRACOTTA, 12);
        }
    }


}
