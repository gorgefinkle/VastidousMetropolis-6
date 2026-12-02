package ch.k42.metropolis.grid.urbanGrid.farm;

/**
 * New abandoned silo geometry. This is deliberately independent of the
 * previous FarmMissileSiloGeometry: monumental segmented hatch, a protected
 * shaft landing, a rebuilt derelict missile remnant, and a separate fully
 * furnished lower facility.
 *
 * All coordinates are local to the silo and transformed into one of four
 * cardinal site orientations. The Sink is chunk-clipped by FarmPainter.
 */
final class FarmAbandonedSiloGeometry {
    interface Sink {
        void set(int x, int y, int z, int id, int data);
        void chest(int x, int y, int z, int facing, int salt, int tier);
    }

    enum HatchState { SEALED, AJAR, HALF_OPEN, JAMMED }
    enum FacilityType { LABORATORY, FALLOUT_SHELTER, NONE }

    static final int EXTENT = 63;

    // 1.12 legacy palette, resolved by FarmPainter/LegacyBlocks.
    private static final int AIR = 0, STONE = 1, DIRT = 3, COBBLE = 4;
    private static final int PLANKS = 5, WATER = 9, GLASS = 20, BED = 26;
    private static final int COBWEB = 30, WOOL = 35, IRON_BLOCK = 42, LOG = 17, BOOKSHELF = 47;
    private static final int OBSIDIAN = 49, TORCH = 50, CHEST = 54;
    private static final int FURNACE = 61, WOOD_DOOR = 64, LADDER = 65;
    private static final int STAIRS = 67, IRON_DOOR = 71, STONE_BUTTON = 77;
    private static final int FENCE = 85, STONE_BRICKS = 98, IRON_BARS = 101;
    private static final int GLASS_PANE = 102, CAULDRON = 118, REDSTONE_LAMP = 123;
    private static final int REDSTONE_LAMP_ON = 124, WOOD_SLAB = 126;
    private static final int TERRACOTTA = 159, HAY = 170, HOPPER = 154;
    private static final int BREWING_STAND = 117, REDSTONE_BLOCK = 152;
    private static final int DISPENSER = 23, PUMPKIN = 86, WHEAT = 59;
    private static final int TIER_LOW = 0, TIER_MID = 1, TIER_TOP = 2;

    private final Sink out;
    private final int cx, cz, groundY, minY;
    private final long seed;
    private final int orientation;
    private final HatchState hatchState;
    private final FacilityType facilityType;
    private final boolean flooded;
    private final int facilityBase;
    private final int shaftBottom;
    private final int[] floors;

    private FarmAbandonedSiloGeometry(Sink out, int cx, int cz, int groundY,
                                      int minY, long seed, int orientation,
                                      int hatchIndex, int facilityIndex,
                                      boolean flooded) {
        this.out = out;
        this.cx = cx;
        this.cz = cz;
        this.groundY = groundY;
        this.minY = minY;
        this.seed = seed;
        this.orientation = Math.floorMod(orientation, 4);
        this.hatchState = HatchState.values()[Math.floorMod(hatchIndex, HatchState.values().length)];
        this.facilityType = FacilityType.values()[Math.floorMod(facilityIndex, FacilityType.values().length)];
        this.flooded = flooded;
        this.facilityBase = Math.max(minY + 12, groundY - 64);
        this.shaftBottom = Math.max(minY + 8, this.facilityBase - 2);
        this.floors = new int[]{this.facilityBase, this.facilityBase + 10, this.facilityBase + 20};
    }

    static void paint(Sink out, int cx, int cz, int groundY, int minY,
                      long seed, int orientation, int hatchIndex,
                      int facilityIndex, boolean flooded) {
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
        if (this.facilityType != FacilityType.NONE) {
            clearFacility();
            paintFacilityShell();
            paintFacilityPartitions();
            paintFacilityVerticalAccess();
            paintFacilityFurnishings();
            paintLowerConnector();
        }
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

    private void roomLight(int u, int floor, int v) {
        put(u, floor + 8, v, REDSTONE_LAMP_ON, 0);
        put(u - 3, floor + 8, v, REDSTONE_LAMP_ON, 0);
        put(u + 3, floor + 8, v, REDSTONE_LAMP_ON, 0);
    }

    private void table(int u, int floor, int v) {
        put(u, floor + 1, v, FENCE, 0);
        put(u, floor + 2, v, WOOD_SLAB, 5);
        put(u - 1, floor + 1, v, STAIRS, 0);
        put(u + 1, floor + 1, v, STAIRS, 1);
    }

    private void chair(int u, int floor, int v, int facing) {
        put(u, floor + 1, v, STAIRS, facing & 3);
    }

    private void bed(int u, int floor, int v, int facing) {
        put(u, floor + 1, v, BED, facing & 3);
        put(u, floor + 1, v + 1, BED, (facing & 3) | 8);
    }

    private void locker(int u, int floor, int v) {
        put(u, floor + 1, v, IRON_BLOCK, 0);
        put(u, floor + 2, v, IRON_BLOCK, 0);
        put(u, floor + 3, v, STONE_BUTTON, 1);
    }

    private void rack(int u, int floor, int v) {
        put(u, floor + 1, v, IRON_BLOCK, 0);
        put(u, floor + 2, v, DISPENSER, 2);
        put(u, floor + 3, v, IRON_BLOCK, 0);
        put(u, floor + 4, v, REDSTONE_LAMP, 0);
    }

    private void console(int u, int floor, int v, int accent) {
        put(u, floor + 1, v, IRON_BLOCK, 0);
        put(u, floor + 2, v, TERRACOTTA, accent);
        put(u, floor + 3, v, REDSTONE_LAMP, 0);
        put(u, floor + 1, v + 1, STONE_BUTTON, 1);
    }

    private void counter(int u, int floor, int v) {
        put(u, floor + 1, v, STONE_BRICKS, 0);
        put(u, floor + 2, v, WOOD_SLAB, 5);
    }

    private void abandonClutter(int u, int floor, int v, int salt) {
        double r = FarmRandom.unit(this.seed, this.cx + u, this.cz + v, salt);
        if (r < .16) put(u, floor + 1, v, COBWEB, 0);
        else if (r < .30) put(u, floor + 1, v, WOOL, 8);
        else if (r < .43) put(u, floor + 1, v, PLANKS, 5);
        else if (r < .51) put(u, floor + 1, v, CAULDRON, 0);
    }

    private int structuralWall(int u, int v, int y) {
        double r = FarmRandom.unit(this.seed, this.cx + u * 3 + y, this.cz + v, 1771);
        if (r < .10) return COBBLE;
        if (r < .18) return 98;       // cracked stone bricks
        if (r < .23) return 98 + 0;   // weathered brick remains readable
        return STONE_BRICKS;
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

    private void clearFacility() {
        clearBox(28, 62, this.facilityBase + 1, this.facilityBase + 28, -18, 18);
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
            // One deliberate torn inspection seam, not random missing support.
            if (y > bottom + 10 && y < top - 5 && Math.floorMod(y, 9) < 3) {
                put(3, y, 0, AIR, 0);
            }
        }
        for (int u = -7; u <= 7; u++) {
            for (int v = -7; v <= 7; v++) {
                double d = Math.hypot(u, v);
                if (d >= 5.2 && d <= 7.0) put(u, bottom, v, STONE_BRICKS, 0);
            }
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

    private void paintFacilityShell() {
        for (int floor : this.floors) {
            fill(28, 62, floor, floor, -18, 18, STONE_BRICKS, 0);
            fill(28, 62, floor + 9, floor + 9, -18, 18, STONE_BRICKS, 0);
            wallU(28, -18, 18, floor + 1, floor + 8, STONE_BRICKS, 0,
                    floor == this.floors[1] ? 0 : Integer.MIN_VALUE,
                    floor == this.floors[1] ? 1 : 0);
            wallU(62, -18, 18, floor + 1, floor + 8, STONE_BRICKS, 0, 0, 0);
            wallV(-18, 28, 62, floor + 1, floor + 8, STONE_BRICKS, 0, 0, 0);
            wallV(18, 28, 62, floor + 1, floor + 8, STONE_BRICKS, 0, 0, 0);
        }
        // The lower connector enters through the lower section of the silo and
        // reaches the separate building at its middle/entry floor.
        int f = this.floors[1];
        clearBox(28, 28, f + 1, f + 2, 0, 0);
        for (int v : new int[]{-2, 1}) {
            put(28, f + 1, v, IRON_BLOCK, 0);
            put(28, f + 2, v, IRON_BLOCK, 0);
            put(28, f + 3, v, IRON_BLOCK, 0);
        }
        put(28, f + 3, -1, IRON_BLOCK, 0);
        put(28, f + 3, 0, IRON_BLOCK, 0);
        put(28, f + 3, 1, IRON_BLOCK, 0);
        doorU(28, f, 0, IRON_DOOR, 1);
    }

    private void paintFacilityPartitions() {
        int basement = this.floors[0];
        int entry = this.floors[1];
        int habitation = this.floors[2];
        int y0, y1;

        // Entry / administration floor: tunnel -> blast door -> corridor ->
        // reception vestibule -> central commons, with occupied director and
        // administration suites opening from the commons.
        y0 = entry + 1; y1 = entry + 7;
        wallV(-3, 29, 37, y0, y1, STONE_BRICKS, 0, 33, 1);
        wallV(3, 29, 37, y0, y1, STONE_BRICKS, 0, 33, 1);
        wallU(37, -8, 8, y0, y1, STONE_BRICKS, 0, 0, 1);
        doorU(37, entry, 0, IRON_DOOR, 1);
        wallU(44, -10, 10, y0, y1, STONE_BRICKS, 0, 0, 1);
        doorU(44, entry, 0, WOOD_DOOR, 1);
        wallV(-11, 38, 62, y0, y1, STONE_BRICKS, 0, 47, 1);
        doorV(-11, entry, 47, WOOD_DOOR, 0);
        wallV(11, 38, 62, y0, y1, STONE_BRICKS, 0, 47, 1);
        doorV(11, entry, 47, WOOD_DOOR, 2);
        wallU(53, -18, -12, y0, y1, STONE_BRICKS, 0, -15, 1);
        doorU(53, entry, -15, WOOD_DOOR, 1);
        wallU(53, 12, 18, y0, y1, STONE_BRICKS, 0, 15, 1);
        doorU(53, entry, 15, WOOD_DOOR, 1);

        // Habitation floor: mess hall and kitchen north of a 5-block corridor;
        // staff quarters, infirmary and washrooms south of it.
        y0 = habitation + 1; y1 = habitation + 7;
        wallV(-3, 29, 61, y0, y1, STONE_BRICKS, 0, 46, 1);
        doorV(-3, habitation, 46, WOOD_DOOR, 0);
        wallV(3, 29, 61, y0, y1, STONE_BRICKS, 0, 46, 1);
        doorV(3, habitation, 46, WOOD_DOOR, 2);
        wallU(44, -18, -4, y0, y1, STONE_BRICKS, 0, -10, 1);
        doorU(44, habitation, -10, WOOD_DOOR, 1);
        wallU(44, 4, 18, y0, y1, STONE_BRICKS, 0, 10, 1);
        doorU(44, habitation, 10, WOOD_DOOR, 1);
        wallU(37, 4, 18, y0, y1, STONE_BRICKS, 0, 10, 1);
        doorU(37, habitation, 10, WOOD_DOOR, 1);

        // Utility / variant floor: a straight central service corridor gives
        // access to three common utility rooms and three distinct variant rooms.
        y0 = basement + 1; y1 = basement + 7;
        wallV(-3, 29, 61, y0, y1, STONE_BRICKS, 0, 35, 1);
        doorV(-3, basement, 35, WOOD_DOOR, 0);
        wallV(3, 29, 61, y0, y1, STONE_BRICKS, 0, 46, 1);
        doorV(3, basement, 46, WOOD_DOOR, 2);
        wallU(40, -18, -4, y0, y1, STONE_BRICKS, 0, -10, 1);
        doorU(40, basement, -10, WOOD_DOOR, 1);
        wallU(51, -18, -4, y0, y1, STONE_BRICKS, 0, -10, 1);
        doorU(51, basement, -10, WOOD_DOOR, 1);
        wallU(40, 4, 18, y0, y1, STONE_BRICKS, 0, 10, 1);
        doorU(40, basement, 10, WOOD_DOOR, 1);
        wallU(51, 4, 18, y0, y1, STONE_BRICKS, 0, 10, 1);
        doorU(51, basement, 10, WOOD_DOOR, 1);
    }

    private void paintFacilityVerticalAccess() {
        // A protected internal ladder shaft connects all three facility levels.
        // Its floor openings are deliberate, and the landing remains beside
        // the circulation corridor rather than in the middle of a room.
        for (int floor : new int[]{this.floors[1], this.floors[2]}) {
            // Open a deliberate 3x3 shaft through each intermediate floor.
            clearBox(41, 43, floor, floor, -1, 1);
            fill(39, 40, floor, floor, -1, 1, STONE_BRICKS, 0);
        }
        clearBox(41, 43, this.facilityBase + 1, this.facilityBase + 29, -1, 1);
        for (int y = this.facilityBase + 1; y <= this.facilityBase + 28; y++) {
            put(42, y, 0, LADDER, 4);
            put(43, y, 0, STONE_BRICKS, 0);
        }
    }

    private void paintFacilityFurnishings() {
        int basement = this.floors[0];
        int entry = this.floors[1];
        int habitation = this.floors[2];

        // ENTRY / DIRECTORIAL FLOOR.
        // Reception desk, waiting seats and a physical information/records wall.
        counter(40, entry, 0);
        counter(41, entry, 0);
        chair(39, entry, -2, 0);
        chair(39, entry, 2, 0);
        locker(42, entry, -6);
        put(41, entry + 1, -7, BOOKSHELF, 0);
        roomLight(41, entry, 0);
        // Central commons: large shared table, chairs, perimeter sofas and board.
        for (int[] p : new int[][]{{48,-3},{48,0},{48,3}}) table(p[0], entry, p[1]);
        for (int v : new int[]{-5,5}) {
            chair(47, entry, v, 0);
            chair(49, entry, v, 1);
            chair(51, entry, v, 2);
        }
        for (int u = 46; u <= 52; u += 2) {
            put(u, entry + 1, -9, WOOL, 7);
            put(u, entry + 1, 9, WOOL, 7);
        }
        put(46, entry + 1, -8, WOOL, 7);
        put(46, entry + 1, 8, WOOL, 7);
        roomLight(49, entry, 0);
        put(46, entry + 2, -9, WOOL, 11);
        put(47, entry + 2, -9, WOOL, 4);
        put(48, entry + 2, -9, WOOL, 11);
        // Director's office and meeting suite.
        table(57, entry, -15);
        chair(57, entry, -13, 0);
        table(57, entry, -12);
        chest(58, entry + 1, -17, 4, 810, TIER_TOP);
        put(60, entry + 1, -17, BOOKSHELF, 0);
        locker(60, entry, -13);
        roomLight(58, entry, -14);
        // Administration / records.
        for (int u : new int[]{40,43,46,49}) rack(u, entry, -15);
        table(46, entry, -13);
        chair(46, entry, -12, 0);
        chest(50, entry + 1, -14, 4, 811, TIER_MID);
        roomLight(45, entry, -14);
        // Briefing and communications rooms.
        table(42, entry, 15);
        table(47, entry, 15);
        for (int u : new int[]{41,43,45,47,49}) chair(u, entry, 13, 0);
        roomLight(46, entry, 14);
        for (int v : new int[]{13,15,17}) rack(57, entry, v);
        console(60, entry, 14, 11);
        chest(60, entry + 1, 17, 4, 812, FarmPainter.TIER_MID);
        roomLight(58, entry, 14);
        // Main entry corridor: utility lockers, wall lights and a security station.
        locker(31, entry, -5);
        locker(31, entry, 5);
        console(34, entry, 0, 4);
        roomLight(34, entry, 0);

        // HABITATION FLOOR: kitchen / mess hall / infirmary / washrooms / quarters.
        // Kitchen counters, hot line, food stores and wash-up station.
        for (int u = 30; u <= 41; u += 2) counter(u, habitation, -15);
        for (int u : new int[]{31,35,39}) {
            put(u, habitation + 1, -13, FURNACE, 2);
            put(u, habitation + 1, -11, CAULDRON, 3);
        }
        chest(30, habitation + 1, -7, 4, 820, FarmPainter.TIER_MID);
        chest(40, habitation + 1, -7, 4, 821, FarmPainter.TIER_MID);
        roomLight(36, habitation, -10);
        // Mess hall: repeated dining tables with seating on both sides.
        for (int u : new int[]{47,52,57}) {
            table(u, habitation, -13);
            table(u, habitation, -8);
            chair(u - 1, habitation, -12, 0);
            chair(u + 1, habitation, -12, 1);
            chair(u - 1, habitation, -7, 2);
            chair(u + 1, habitation, -7, 3);
        }
        chest(60, habitation + 1, -16, 4, 822, TIER_LOW);
        roomLight(53, habitation, -10);
        // Infirmary: three treatment beds, supply cabinets and wash basin.
        bed(30, habitation, 7, 0);
        bed(33, habitation, 7, 0);
        bed(36, habitation, 7, 0);
        locker(30, habitation, 13);
        locker(33, habitation, 13);
        put(36, habitation + 1, 14, CAULDRON, 3);
        chest(40, habitation + 1, 13, 4, 823, FarmPainter.TIER_MID);
        roomLight(34, habitation, 10);
        // Washrooms and shower cubicles.
        for (int u : new int[]{39,41}) {
            put(u, habitation + 1, 7, CAULDRON, 3);
            put(u, habitation + 1, 11, CAULDRON, 3);
            put(u, habitation + 3, 7, GLASS_PANE, 0);
            put(u, habitation + 3, 11, GLASS_PANE, 0);
        }
        put(39, habitation + 1, 15, CAULDRON, 0);
        put(41, habitation + 1, 15, CAULDRON, 0);
        roomLight(40, habitation, 10);
        // Staff quarters: six bunks, lockers, personal chests and a common table.
        bed(47, habitation, 7, 0);
        bed(50, habitation, 7, 0);
        bed(53, habitation, 7, 0);
        bed(56, habitation, 7, 0);
        bed(47, habitation, 12, 0);
        bed(50, habitation, 12, 0);
        for (int u : new int[]{58,60}) locker(u, habitation, 7);
        table(56, habitation, 15);
        chest(60, habitation + 1, 16, 4, 824, FarmPainter.TIER_LOW);
        roomLight(54, habitation, 11);

        // BASEMENT COMMON UTILITIES: power, water, maintenance and stock.
        for (int u : new int[]{31,35,38}) {
            put(u, basement + 1, -14, FURNACE, 2);
            put(u, basement + 2, -14, IRON_BLOCK, 0);
            put(u, basement + 3, -14, REDSTONE_LAMP, 0);
            put(u + 1, basement + 1, -14, REDSTONE_BLOCK, 0);
        }
        console(33, basement, -10, 4);
        chest(38, basement + 1, -16, 4, 830, FarmPainter.TIER_TOP);
        roomLight(35, basement, -11);
        // Water filtration / tanks.
        for (int u : new int[]{43,47,}) {
            fill(u, u + 2, basement + 1, basement + 4, -15, -12, GLASS, 0);
            fill(u + 1, u + 1, basement + 2, basement + 3, -14, -13, WATER, 0);
            put(u, basement + 1, -10, HOPPER, 0);
        }
        put(49, basement + 1, -15, CAULDRON, 3);
        chest(50, basement + 1, -17, 4, 831, FarmPainter.TIER_MID);
        roomLight(46, basement, -10);
        // General maintenance and stores.
        for (int u : new int[]{54,57,60}) {
            put(u, basement + 1, -14, CHEST, 0);
            put(u, basement + 2, -14, HAY, 0);
            put(u, basement + 1, -10, BOOKSHELF, 0);
        }
        chest(60, basement + 1, -16, 4, 832, FarmPainter.TIER_MID);
        roomLight(57, basement, -10);

        if (this.facilityType == FacilityType.LABORATORY) {
            furnishLaboratory(basement);
        } else {
            furnishShelter(basement);
        }
        // Abandonment details are deterministic and intentionally subtle.
        for (int[] p : new int[][]{{31,-8},{37,-8},{43,-8},{50,-8},{57,-8},
                                   {31,8},{37,8},{43,8},{50,8},{57,8},
                                   {40,0},{50,0},{58,0}}) {
            abandonClutter(p[0], entry, p[1], 840 + p[0] + p[1]);
            abandonClutter(p[0], habitation, p[1], 860 + p[0] + p[1]);
        }
    }

    private void furnishLaboratory(int floor) {
        // Wet lab: long work benches, sinks, reagent stands and storage.
        for (int u : new int[]{31,34,37}) {
            for (int v : new int[]{7,11,15}) {
                counter(u, floor, v);
                put(u, floor + 3, v, GLASS, 0);
                put(u + 1, floor + 1, v, BREWING_STAND, 0);
                put(u - 1, floor + 1, v, CAULDRON, 0);
            }
        }
        chest(38, floor + 1, 17, 4, 850, FarmPainter.TIER_TOP);
        roomLight(34, floor, 11);
        // Specimen storage and containment: glazed cabinets inside a secure room.
        for (int v : new int[]{6,9,12,15}) {
            put(43, floor + 1, v, IRON_BLOCK, 0);
            put(43, floor + 2, v, GLASS, 0);
            put(43, floor + 3, v, GLASS, 0);
            put(43, floor + 4, v, IRON_BARS, 0);
            put(47, floor + 1, v, CAULDRON, 0);
        }
        for (int u = 45; u <= 49; u++) {
            put(u, floor + 1, 17, IRON_BLOCK, 0);
            put(u, floor + 2, 17, GLASS, 0);
        }
        chest(50, floor + 1, 17, 4, 851, FarmPainter.TIER_TOP);
        roomLight(45, floor, 10);
        // Instrumentation and observation: consoles, racks and viewing window.
        for (int u : new int[]{53,56,59}) {
            console(u, floor, 7, 11);
            rack(u, floor, 13);
        }
        wallV(17, 52, 61, floor + 2, floor + 5, GLASS_PANE, 0, 56, 1);
        chest(60, floor + 1, 16, 4, 852, FarmPainter.TIER_TOP);
        roomLight(57, floor, 11);
        // A small decontamination air shower is attached to the wet-lab entrance.
        for (int u : new int[]{30,32,34}) {
            put(u, floor + 1, 5, CAULDRON, 3);
            put(u, floor + 3, 5, GLASS_PANE, 0);
        }
    }

    private void furnishShelter(int floor) {
        // Hydroponics: raised crop trays, irrigation channels and grow lamps.
        for (int u : new int[]{30,33,36,39}) {
            for (int v : new int[]{7,11,15}) {
                put(u, floor + 1, v, DIRT, 0);
                put(u, floor + 2, v, WHEAT, 7);
                put(u, floor + 4, v, REDSTONE_LAMP_ON, 0);
            }
        }
        for (int u : new int[]{31,34,37}) put(u, floor + 1, 5, WATER, 0);
        chest(39, floor + 1, 17, 4, 860, FarmPainter.TIER_MID);
        roomLight(34, floor, 11);
        // Long-term food and supply stores: shelves, stacked provisions and inventory.
        for (int u : new int[]{42,45,48}) {
            for (int v : new int[]{7,11,15}) {
                put(u, floor + 1, v, HAY, 0);
                put(u, floor + 2, v, HAY, 0);
                put(u, floor + 3, v, CHEST, 0);
            }
        }
        chest(50, floor + 1, 17, 4, 861, FarmPainter.TIER_TOP);
        roomLight(46, floor, 11);
        // Recreation / library and community room, rather than another empty store.
        for (int u : new int[]{53,56,59}) {
            put(u, floor + 1, 7, BOOKSHELF, 0);
            put(u, floor + 1, 15, WOOL, 11);
        }
        table(56, floor, 11);
        chair(54, floor, 11, 0);
        chair(58, floor, 11, 1);
        chest(60, floor + 1, 16, 4, 862, FarmPainter.TIER_MID);
        roomLight(57, floor, 11);
        // Dedicated shelter provisions and water reserve at the far end.
        for (int v : new int[]{6,9,12,15}) {
            put(61, floor + 1, v, CAULDRON, 3);
            put(60, floor + 1, v, HOPPER, 0);
        }
    }

    private void paintLowerConnector() {
        int floor = this.floors[1];
        // A single reinforced personnel passage joins the lower third of the
        // silo to the detached building. It contains no rooms or side wings.
        for (int u = 14; u <= 29; u++) {
            for (int v = -2; v <= 2; v++) {
                put(u, floor, v, STONE_BRICKS, 0);
                put(u, floor + 4, v, STONE_BRICKS, 0);
                for (int y = floor + 1; y <= floor + 3; y++) {
                    if (Math.abs(v) == 2) put(u, y, v, IRON_BLOCK, 0);
                    else put(u, y, v, AIR, 0);
                }
            }
        }
        for (int u = 17; u <= 20; u++) {
            for (int v = -3; v <= 3; v++) {
                for (int y = floor + 1; y <= floor + 3; y++) put(u, y, v, AIR, 0);
            }
        }
        // A second inner security door after the arrival hall establishes a
        // controlled entry sequence rather than opening directly into a room.
        wallU(37, -8, 8, floor + 1, floor + 7, STONE_BRICKS, 0, 0, 1);
        doorU(37, floor, 0, IRON_DOOR, 1);
        for (int u = 30; u <= 37; u++) {
            for (int v : new int[]{-3,3}) {
                for (int y = floor + 1; y <= floor + 6; y++) put(u, y, v, STONE_BRICKS, 0);
            }
        }
        roomLight(33, floor, 0);
    }

    private void paintFlooding() {
        int waterTop = Math.min(this.groundY - 24, this.shaftBottom + 10);
        for (int u = -15; u <= 15; u++) {
            for (int v = -15; v <= 15; v++) {
                if (Math.hypot(u, v) <= 14.8) {
                    for (int y = this.shaftBottom + 1; y <= waterTop; y++) put(u, y, v, WATER, 0);
                }
            }
        }
        // Water has reached the lower equipment deck, but not the main entry
        // hall or upper inhabited floors.
        for (int u = -6; u <= 6; u++) {
            for (int v = -6; v <= 6; v++) {
                if (Math.hypot(u, v) <= 5.6)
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
