package ch.k42.metropolis.grid.urbanGrid.farm;

/**
 * Entirely rebuilt abandoned containment silo.
 *
 * The surface is only the monumental mechanical closure: no road, apron,
 * fence, gate, guard post, vehicle spur or above-ground access building.
 * Beneath it is a deep cylindrical shaft. A separate, fully fitted facility
 * may sit beside the lower shaft and connect only through an enclosed tunnel.
 *
 * Pure deterministic geometry. Each chunk replays the complete site through
 * a chunk-clipping Sink; no chunk loads or repair passes are needed.
 */
final class FarmMissileSiloGeometry {
    interface Sink {
        void set(int x, int y, int z, int id, int data);
        void chest(int x, int y, int z, int facing, int salt, int tier);
    }

    enum Variant {
        LABORATORY,
        FALLOUT_SHELTER,
        FLOODED,
        NONE
    }

    static final int HALF_FOOTPRINT = 46;
    static final int SHAFT_RADIUS = 18;
    static final int SHAFT_DEPTH = 82;
    static final int GALLERY_COUNT = 3;

    // Legacy block IDs are converted by FarmPainter/LegacyBlocks.
    private static final int AIR = 0, STONE = 1, COBBLE = 4, PLANKS = 5;
    private static final int WATER = 9, GLASS = 20, BED = 26, WOOL = 35;
    private static final int OBSIDIAN = 49, TORCH = 50, OAK_STAIRS = 53;
    private static final int CHEST = 54, FURNACE = 61, LADDER = 65;
    private static final int IRON_DOOR = 71, BOOKSHELF = 47;
    private static final int IRON_BLOCK = 42, STONE_SLAB = 44, WOOD_SLAB = 126;
    private static final int CAULDRON = 118, STONE_BRICKS = 98;
    private static final int GLASS_PANE = 102, REDSTONE_LAMP_ON = 124;
    private static final int TERRACOTTA = 159, HOPPER = 154;
    private static final int BREWING_STAND = 117, STONE_BUTTON = 77;
    private static final int IRON_BARS = 101;

    private static final int RUST_ORANGE = 1;
    private static final int RUST_RED = 14;
    private static final int RUST_BROWN = 12;

    private final Sink out;
    private final int cx, cz, groundY, minY, bottom, facilityFloor;
    private final long seed;
    private final Variant variant;
    private final int hatchState;

    private FarmMissileSiloGeometry(Sink out, int cx, int cz, int groundY,
                                    int minY, long seed, Variant variant) {
        this.out = out;
        this.cx = cx;
        this.cz = cz;
        this.groundY = groundY;
        this.minY = minY;
        this.bottom = Math.max(minY + 12, groundY - SHAFT_DEPTH);
        this.facilityFloor = this.bottom + 18;
        this.seed = seed;
        this.variant = variant == null ? Variant.NONE : variant;
        // Four distinct mechanical conditions, selected independently of the
        // facility type so one site can be closed, ajar, open or jammed.
        this.hatchState = hatchStateFor(seed, cx, cz);
    }

    static int hatchStateFor(long seed, int cx, int cz) {
        return Math.min(3, (int)(FarmRandom.unit(seed, cx, cz, 902) * 4.0));
    }

    static void paint(Sink out, int cx, int cz, int groundY, int minY,
                      long seed, Variant variant) {
        FarmMissileSiloGeometry g =
                new FarmMissileSiloGeometry(out, cx, cz, groundY, minY, seed, variant);
        g.paint();
    }

    private void paint() {
        // The old missile, gantry, military perimeter, apron, road and annex
        // are deliberately not reused. This is a different structure.
        this.paintShaftShell();
        this.paintShaftCore();
        this.paintGalleries();
        this.paintShaftAccess();
        this.paintMonumentalHatch();
        if (this.variant != Variant.NONE) {
            this.paintConnectingPassage();
            this.paintFacilityShell();
            this.paintFacilityPartitions();
            this.paintFacilityDoors();
            this.paintFacilityFurniture();
        }
    }

    private int x(int dx) { return this.cx + dx; }
    private int z(int dz) { return this.cz + dz; }

    private void put(int dx, int y, int dz, int id, int data) {
        if (Math.abs(dx) > HALF_FOOTPRINT || Math.abs(dz) > HALF_FOOTPRINT) return;
        if (y < this.minY || y >= 320) return;
        this.out.set(this.x(dx), y, this.z(dz), id, data);
    }

    private void clearBox(int x0, int x1, int y0, int y1, int z0, int z1) {
        for (int dx = Math.min(x0, x1); dx <= Math.max(x0, x1); dx++)
            for (int y = Math.min(y0, y1); y <= Math.max(y0, y1); y++)
                for (int dz = Math.min(z0, z1); dz <= Math.max(z0, z1); dz++)
                    this.put(dx, y, dz, AIR, 0);
    }

    private void fillBox(int x0, int x1, int y0, int y1, int z0, int z1,
                         int id, int data) {
        for (int dx = Math.min(x0, x1); dx <= Math.max(x0, x1); dx++)
            for (int y = Math.min(y0, y1); y <= Math.max(y0, y1); y++)
                for (int dz = Math.min(z0, z1); dz <= Math.max(z0, z1); dz++)
                    this.put(dx, y, dz, id, data);
    }

    private void paintShaftShell() {
        // Clear the shaft first, then build a double-thickness circular lining.
        for (int dx = -20; dx <= 20; dx++) {
            for (int dz = -20; dz <= 20; dz++) {
                double d = Math.hypot(dx, dz);
                if (d <= 15.0) {
                    for (int y = this.bottom + 1; y < this.groundY; y++)
                        this.put(dx, y, dz, AIR, 0);
                } else if (d <= 17.2) {
                    for (int y = this.bottom; y < this.groundY; y++) {
                        int material = (d > 16.35 && ((y - this.bottom) % 9 == 0))
                                ? IRON_BLOCK : STONE_BRICKS;
                        if (FarmRandom.unit(this.seed, this.cx + dx, this.cz + dz, y + 911) < 0.012)
                            material = COBBLE;
                        this.put(dx, y, dz, material, 0);
                    }
                } else if (d <= 19.0) {
                    for (int y = this.bottom; y < this.groundY; y++) {
                        int material = ((y - this.bottom) % 12 == 0) ? IRON_BLOCK : STONE;
                        this.put(dx, y, dz, material, 0);
                    }
                }
            }
        }

        // Structural hoops are continuous bands tied directly into the shell.
        for (int y = this.bottom + 12; y < this.groundY - 4; y += 12) {
            for (int dx = -18; dx <= 18; dx++) {
                for (int dz = -18; dz <= 18; dz++) {
                    double d = Math.hypot(dx, dz);
                    if (d >= 16.0 && d <= 18.2)
                        this.put(dx, y, dz, IRON_BLOCK, 0);
                }
            }
        }

        // The bottom closes the shaft as a real structural floor, not raw terrain.
        for (int dx = -17; dx <= 17; dx++)
            for (int dz = -17; dz <= 17; dz++)
                if (Math.hypot(dx, dz) <= 17.0)
                    this.put(dx, this.bottom, dz, STONE_BRICKS, 0);
    }

    private void paintShaftCore() {
        // A heavy, ancient containment assembly occupies the bottom of the
        // otherwise open shaft. There is no rocket or launch gantry.
        for (int y = this.bottom + 2; y <= this.bottom + 16; y++) {
            for (int dx = -5; dx <= 5; dx++) {
                for (int dz = -5; dz <= 5; dz++) {
                    double d = Math.hypot(dx, dz);
                    if (d <= 4.8) {
                        int material = d <= 2.2 ? OBSIDIAN : STONE_BRICKS;
                        this.put(dx, y, dz, material, 0);
                    }
                }
            }
        }

        for (int y : new int[]{this.bottom + 5, this.bottom + 11, this.bottom + 16}) {
            for (int dx = -7; dx <= 7; dx++) {
                for (int dz = -7; dz <= 7; dz++) {
                    double d = Math.hypot(dx, dz);
                    if (d >= 4.8 && d <= 6.8)
                        this.put(dx, y, dz, (y == this.bottom + 11) ? WOOL : IRON_BLOCK,
                                (y == this.bottom + 11) ? 10 : 0);
                }
            }
        }

        // Four large transfer members connect the core to the shaft's lower wall.
        for (int y = this.bottom + 3; y <= this.bottom + 15; y++) {
            for (int r = 6; r <= 13; r++) {
                this.put(r, y, 0, IRON_BLOCK, 0);
                this.put(-r, y, 0, IRON_BLOCK, 0);
                this.put(0, y, r, IRON_BLOCK, 0);
                this.put(0, y, -r, IRON_BLOCK, 0);
            }
        }
    }

    private int[] galleryLevels() {
        return new int[]{this.bottom + 18, this.bottom + 40, this.bottom + 62};
    }

    private void paintGalleries() {
        for (int floor : this.galleryLevels()) {
            // Open annular gallery: the central shaft remains completely visible.
            for (int dx = -17; dx <= 17; dx++) {
                for (int dz = -17; dz <= 17; dz++) {
                    double d = Math.hypot(dx, dz);
                    if (d >= 11.7 && d <= 16.6)
                        this.put(dx, floor, dz, (d > 15.8) ? IRON_BLOCK : STONE_SLAB, 5);
                }
            }

            // Four solid radial bridges, tied to the annular deck at both ends.
            for (int r = 7; r <= 13; r++) {
                this.put(r, floor, 0, STONE_BRICKS, 0);
                this.put(-r, floor, 0, STONE_BRICKS, 0);
                this.put(0, floor, r, STONE_BRICKS, 0);
                this.put(0, floor, -r, STONE_BRICKS, 0);
            }

            // Continuous low parapet, deliberately built from solid blocks
            // rather than disconnected iron-bar segments.
            for (int dx = -16; dx <= 16; dx++) {
                int edge = (int)Math.round(Math.sqrt(Math.max(0.0, 16.2 * 16.2 - dx * dx)));
                this.put(dx, floor + 1, edge, IRON_BLOCK, 0);
                this.put(dx, floor + 1, -edge, IRON_BLOCK, 0);
            }
            for (int dz = -16; dz <= 16; dz++) {
                int edge = (int)Math.round(Math.sqrt(Math.max(0.0, 16.2 * 16.2 - dz * dz)));
                this.put(edge, floor + 1, dz, IRON_BLOCK, 0);
                this.put(-edge, floor + 1, dz, IRON_BLOCK, 0);
            }

            // Repeated maintenance alcoves and lamps are integrated into the ring.
            this.put(-15, floor + 2, -7, REDSTONE_LAMP_ON, 0);
            this.put(15, floor + 2, -7, REDSTONE_LAMP_ON, 0);
            this.put(-15, floor + 2, 7, REDSTONE_LAMP_ON, 0);
            this.put(15, floor + 2, 7, REDSTONE_LAMP_ON, 0);
        }

        // Structural piers continue uninterrupted between gallery levels.
        for (int[] p : new int[][]{{-17,0},{17,0},{0,-17},{0,17}}) {
            for (int y = this.bottom + 1; y <= this.bottom + 62; y++)
                this.put(p[0], y, p[1], STONE_BRICKS, 0);
        }
    }

    private void paintShaftAccess() {
        // A protected vertical service ladder stops at an internal access lock.
        // It never emerges through the surface hatch or onto the farm field.
        for (int y = this.bottom + 18; y <= this.groundY - 13; y++) {
            this.put(-15, y, 0, LADDER, 5);
            this.put(-16, y, 0, STONE_BRICKS, 0);
        }

        int floor = this.groundY - 15;
        this.fillBox(-14, -8, floor, floor, -4, 4, STONE_BRICKS, 0);
        this.fillBox(-14, -14, floor + 1, floor + 6, -4, 4, STONE_BRICKS, 0);
        this.fillBox(-8, -8, floor + 1, floor + 6, -4, 4, STONE_BRICKS, 0);
        this.fillBox(-13, -9, floor + 1, floor + 6, -4, -4, STONE_BRICKS, 0);
        this.fillBox(-13, -9, floor + 1, floor + 6, 4, 4, STONE_BRICKS, 0);
        this.fillBox(-13, -9, floor + 7, floor + 7, -4, 4, STONE_BRICKS, 0);
        this.clearBox(-13, -9, floor + 1, floor + 6, -3, 3);
        this.doorX(-8, floor + 1, 0, 0);
        this.put(-11, floor + 6, 0, REDSTONE_LAMP_ON, 0);
        this.put(-12, floor + 1, -2, CHEST, 2);
    }

    private boolean hatchPanelOpen(int sector) {
        switch (this.hatchState) {
            case 1: return sector == 0;
            case 2: return sector == 0 || sector == 2 || sector == 4 || sector == 6;
            case 3: return sector == 1 || sector == 2 || sector == 5;
            default: return false;
        }
    }

    private int hatchSector(int dx, int dz) {
        double a = Math.atan2(dz, dx) + Math.PI;
        return Math.floorMod((int)Math.floor(a * 8.0 / (Math.PI * 2.0)), 8);
    }

    private int hatchPanelMaterial(int dx, int dz) {
        double rust = FarmRandom.unit(this.seed, this.cx + dx, this.cz + dz, 931);
        if (rust < 0.035) return TERRACOTTA;
        if (rust < 0.055) return COBBLE;
        if (rust < 0.075) return STONE_BRICKS;
        return ((dx + dz) & 3) == 0 ? IRON_BLOCK : STONE_BRICKS;
    }

    private int hatchRustData(int dx, int dz) {
        int v = (int)(FarmRandom.unit(this.seed, this.cx + dx, this.cz + dz, 932) * 3.0);
        return v == 0 ? RUST_ORANGE : v == 1 ? RUST_RED : RUST_BROWN;
    }

    private void paintMonumentalHatch() {
        // Thick concentric mechanical collar, flush with the farm's existing
        // ground plane. No apron, road, fence, gate, sign, or access spur.
        for (int dx = -20; dx <= 20; dx++) {
            for (int dz = -20; dz <= 20; dz++) {
                double d = Math.hypot(dx, dz);
                if (d > 20.0) continue;

                if (d >= 18.0) {
                    this.put(dx, this.groundY - 1, dz, STONE, 0);
                    this.put(dx, this.groundY, dz,
                            (FarmRandom.unit(this.seed, this.cx + dx, this.cz + dz, 941) < 0.14)
                                    ? COBBLE : STONE_BRICKS, 0);
                } else if (d >= 16.3) {
                    this.put(dx, this.groundY - 1, dz, IRON_BLOCK, 0);
                    this.put(dx, this.groundY, dz, IRON_BLOCK, 0);
                } else if (d >= 14.2) {
                    this.put(dx, this.groundY - 1, dz, STONE_BRICKS, 0);
                    this.put(dx, this.groundY, dz, ((int)d & 1) == 0 ? IRON_BLOCK : STONE_BRICKS, 0);
                }
            }
        }

        // Eight huge sliding door leaves. Open sectors expose the actual shaft;
        // the remaining leaves are layered, ribbed, rusted mechanical plates.
        for (int dx = -14; dx <= 14; dx++) {
            for (int dz = -14; dz <= 14; dz++) {
                double d = Math.hypot(dx, dz);
                if (d > 14.0) continue;
                int sector = this.hatchSector(dx, dz);
                if (this.hatchPanelOpen(sector)) continue;

                int material = this.hatchPanelMaterial(dx, dz);
                int data = material == TERRACOTTA ? this.hatchRustData(dx, dz) : 0;
                this.put(dx, this.groundY - 1, dz, STONE_BRICKS, 0);
                this.put(dx, this.groundY, dz, material, data);
            }
        }

        // Panel ribs and sliding tracks are continuous with the collar.
        for (int sector = 0; sector < 8; sector++) {
            // A leaf rib runs through the middle of each panel that is still
            // present; an open sector remains a genuinely unobstructed view.
            double angle = (sector + 0.5) * Math.PI / 4.0;
            if (!this.hatchPanelOpen(sector)) {
                for (int r = 3; r <= 14; r++) {
                    int dx = (int)Math.round(Math.cos(angle) * r);
                    int dz = (int)Math.round(Math.sin(angle) * r);
                    this.put(dx, this.groundY, dz, IRON_BLOCK, 0);
                }
            }
            // Radial tracks sit only in the thick outer collar.
            for (int r = 15; r <= 19; r++) {
                int dx = (int)Math.round(Math.cos(angle) * r);
                int dz = (int)Math.round(Math.sin(angle) * r);
                this.put(dx, this.groundY, dz, IRON_BLOCK, 0);
                this.put(dx, this.groundY + 1, dz, IRON_BLOCK, 0);
            }
        }

        // Eight lock housings and recessed actuator blocks sit in the rim.
        for (int sector = 0; sector < 8; sector++) {
            double angle = sector * Math.PI / 4.0;
            int dx = (int)Math.round(Math.cos(angle) * 17.2);
            int dz = (int)Math.round(Math.sin(angle) * 17.2);
            this.put(dx, this.groundY + 1, dz, IRON_BLOCK, 0);
            this.put(dx, this.groundY, dz, TERRACOTTA, RUST_BROWN);
            this.put(dx, this.groundY - 1, dz, IRON_BLOCK, 0);
        }

        // A jammed closure has a few broken plate fragments still attached to
        // their tracks; it is not a clean empty hole with a decorative ring.
        if (this.hatchState == 3) {
            for (int dx = -10; dx <= 10; dx++) {
                for (int dz = -10; dz <= 10; dz++) {
                    double d = Math.hypot(dx, dz);
                    if (d < 6.0 || d > 13.5) continue;
                    if (FarmRandom.unit(this.seed, this.cx + dx, this.cz + dz, 955) < 0.09)
                        this.put(dx, this.groundY, dz, IRON_BLOCK, 0);
                }
            }
        }
    }

    private void paintConnectingPassage() {
        int floor = this.facilityFloor;
        // The passage runs from the lower east wall of the shaft to the
        // independent building. It is fully roofed and walled, not a surface road.
        this.clearBox(17, 25, floor + 1, floor + 4, -2, 2);
        this.fillBox(17, 25, floor, floor, -2, 2, STONE_BRICKS, 0);
        this.fillBox(17, 25, floor + 5, floor + 5, -2, 2, IRON_BLOCK, 0);
        for (int x = 17; x <= 25; x++) {
            for (int y = floor + 1; y <= floor + 4; y++) {
                this.put(x, y, -2, STONE_BRICKS, 0);
                this.put(x, y, 2, STONE_BRICKS, 0);
            }
            this.put(x, floor + 4, 0, REDSTONE_LAMP_ON, 0);
        }
        // Independent reinforced collars distinguish the connector from the
        // circular shaft and from the facility's own outer wall.
        for (int x : new int[]{18, 22, 25}) {
            for (int y = floor + 1; y <= floor + 5; y++) {
                this.put(x, y, -3, IRON_BLOCK, 0);
                this.put(x, y, 3, IRON_BLOCK, 0);
            }
        }
        // Open the shaft wall only at this lower, enclosed tunnel junction.
        for (int y = floor + 1; y <= floor + 4; y++)
            for (int z = -1; z <= 1; z++)
                this.put(17, y, z, AIR, 0);
    }

    private void paintFacilityShell() {
        int f = this.facilityFloor;
        int roof = f + 9;

        // Clear the entire interior before furnishing it, so it is a building
        // with actual rooms and circulation space rather than props in solid earth.
        this.clearBox(25, 46, f + 1, roof - 1, -22, 22);

        this.fillBox(25, 46, f, f, -22, 22, STONE_BRICKS, 0);
        this.fillBox(25, 46, roof, roof, -22, 22, STONE_BRICKS, 0);

        for (int y = f + 1; y < roof; y++) {
            for (int z = -22; z <= 22; z++) {
                this.put(25, y, z, IRON_BLOCK, 0);
                this.put(26, y, z, STONE_BRICKS, 0);
                this.put(45, y, z, STONE_BRICKS, 0);
                this.put(46, y, z, IRON_BLOCK, 0);
            }
            for (int x = 25; x <= 46; x++) {
                this.put(x, y, -22, IRON_BLOCK, 0);
                this.put(x, y, -21, STONE_BRICKS, 0);
                this.put(x, y, 21, STONE_BRICKS, 0);
                this.put(x, y, 22, IRON_BLOCK, 0);
            }
        }

        // Load-bearing columns at corners and corridor intersections.
        for (int[] p : new int[][]{{27,-20},{27,20},{44,-20},{44,20},{32,0},{36,0}}) {
            for (int y = f; y <= roof; y++)
                this.put(p[0], y, p[1], IRON_BLOCK, 0);
        }

        // The buried complex has no windows to the surface; observation is
        // handled by instruments and internal displays, not glass facades.
        this.put(37, f + 7, 0, REDSTONE_LAMP_ON, 0);
        this.put(40, f + 7, 12, REDSTONE_LAMP_ON, 0);
        this.put(40, f + 7, -12, REDSTONE_LAMP_ON, 0);
    }

    private void paintFacilityPartitions() {
        int f = this.facilityFloor;
        int top = f + 7;

        // Long central corridor; each room has a framed doorway opening onto it.
        for (int y = f + 1; y <= top; y++) {
            for (int z = -20; z <= 20; z++) {
                if (!in(z, -1, 1) && !in(z, 13, 14) && !in(z, -14, -13))
                    this.put(32, y, z, STONE_BRICKS, 0);
                if (!in(z, -1, 1) && !in(z, 13, 14) && !in(z, -14, -13))
                    this.put(36, y, z, STONE_BRICKS, 0);
            }
            // Central room is at the east end of the corridor.
            for (int x = 37; x <= 44; x++) {
                if (!in(x, 40, 41)) {
                    this.put(x, y, 7, STONE_BRICKS, 0);
                    this.put(x, y, -7, STONE_BRICKS, 0);
                }
            }
        }

        // The entry vestibule is a genuine room off the blast door. Its open
        // east end joins the central corridor without any awkward dead-end.
        for (int y = f + 1; y <= top; y++) {
            for (int x = 27; x <= 31; x++) {
                if (!in(x, 30, 31)) {
                    this.put(x, y, -5, STONE_BRICKS, 0);
                    this.put(x, y, 5, STONE_BRICKS, 0);
                }
            }
        }

        // Internal furnishings divide the service, dining and sleeping wings
        // without cutting their doors off from the main hall.
        for (int y = f + 1; y <= top; y++) {
            for (int x = 27; x <= 31; x++) {
                if (!in(x, 29, 30)) {
                    this.put(x, y, 7, STONE_BRICKS, 0);
                    this.put(x, y, -7, STONE_BRICKS, 0);
                }
            }
        }
    }

    private static boolean in(int value, int lo, int hi) {
        return value >= lo && value <= hi;
    }

    private void doorX(int dx, int y, int z, int facing) {
        this.put(dx, y, z, IRON_DOOR, facing & 3);
        this.put(dx, y + 1, z, IRON_DOOR, 8);
        this.put(dx, y, z - 1, IRON_BLOCK, 0);
        this.put(dx, y + 1, z - 1, IRON_BLOCK, 0);
        this.put(dx, y, z + 1, IRON_BLOCK, 0);
        this.put(dx, y + 1, z + 1, IRON_BLOCK, 0);
        this.put(dx, y + 2, z, IRON_BLOCK, 0);
    }

    private void doorZ(int dz, int y, int x, int facing) {
        this.put(x, y, dz, IRON_DOOR, facing & 3);
        this.put(x, y + 1, dz, IRON_DOOR, 8);
        this.put(x - 1, y, dz, IRON_BLOCK, 0);
        this.put(x - 1, y + 1, dz, IRON_BLOCK, 0);
        this.put(x + 1, y, dz, IRON_BLOCK, 0);
        this.put(x + 1, y + 1, dz, IRON_BLOCK, 0);
        this.put(x, y + 2, dz, IRON_BLOCK, 0);
    }

    private void paintFacilityDoors() {
        int f = this.facilityFloor;
        // Monumental three-leaf security door at the facility's only entrance.
        for (int dz = -1; dz <= 1; dz++) {
            this.put(25, f + 1, dz, IRON_DOOR, 0);
            this.put(25, f + 2, dz, IRON_DOOR, 8);
            this.put(25, f + 3, dz, IRON_BLOCK, 0);
            // A second sealed leaf sits one wall-thickness inside, creating
            // an airlock rather than leaving a solid wall behind the blast door.
            this.put(26, f + 1, dz, IRON_DOOR, 0);
            this.put(26, f + 2, dz, IRON_DOOR, 8);
        }
        for (int y = f + 1; y <= f + 3; y++) {
            this.put(25, y, -2, IRON_BLOCK, 0);
            this.put(25, y, 2, IRON_BLOCK, 0);
            this.put(26, y, -2, IRON_BLOCK, 0);
            this.put(26, y, 2, IRON_BLOCK, 0);
        }
        this.put(25, f + 4, 0, IRON_BLOCK, 0);
        this.put(25, f + 4, -1, TERRACOTTA, RUST_ORANGE);
        this.put(25, f + 4, 1, TERRACOTTA, RUST_ORANGE);

        // Doors from the hall into the two west and two east wings.
        this.doorX(32, f + 1, 14, 0);
        this.doorX(32, f + 1, -14, 0);
        this.doorX(36, f + 1, 14, 0);
        this.doorX(36, f + 1, -14, 0);
        this.doorX(36, f + 1, 0, 0);
        this.doorZ(7, f + 1, 40, 0);
        this.doorZ(-7, f + 1, 40, 0);

        // The lock between the shaft connector and facility is independent
        // from the interior security doors.
        for (int dz = -1; dz <= 1; dz++) {
            this.put(25, f + 1, dz, IRON_DOOR, 0);
            this.put(25, f + 2, dz, IRON_DOOR, 8);
        }
    }

    private void table(int x, int z, int width, int length, int material, int data) {
        for (int dx = 0; dx < width; dx++) {
            for (int dz = 0; dz < length; dz++) {
                this.put(x + dx, this.facilityFloor + 2, z + dz, WOOD_SLAB, 0);
                if ((dx == 0 || dx == width - 1) && (dz == 0 || dz == length - 1))
                    this.put(x + dx, this.facilityFloor + 1, z + dz, material, data);
            }
        }
    }

    private void chair(int x, int z, int facing) {
        this.put(x, this.facilityFloor + 1, z, OAK_STAIRS, facing & 7);
    }

    private void lamp(int x, int z) {
        this.put(x, this.facilityFloor + 7, z, REDSTONE_LAMP_ON, 0);
    }

    private void paintCentralRoom() {
        int f = this.facilityFloor;
        this.table(39, -2, 4, 5, IRON_BLOCK, 0);
        this.chair(38, 0, 1);
        this.chair(44, 0, 0);
        this.chair(40, -3, 2);
        this.chair(41, 3, 3);
        this.put(38, f + 1, -5, CHEST, 2);
        this.put(43, f + 1, -5, BOOKSHELF, 0);
        this.put(43, f + 1, 5, BOOKSHELF, 0);
        this.put(38, f + 1, 5, STONE_BUTTON, 0);
        this.lamp(40, -5);
        this.lamp(42, 5);
        this.put(44, f + 1, -3, REDSTONE_LAMP_ON, 0);
        this.put(44, f + 1, 3, REDSTONE_LAMP_ON, 0);
    }

    private void paintDirectorsRoom() {
        int f = this.facilityFloor;
        // Executive desk, visitors' table, records wall and personal storage.
        this.table(39, 11, 4, 2, IRON_BLOCK, 0);
        this.chair(40, 13, 2);
        this.table(38, 16, 5, 2, STONE_BRICKS, 0);
        this.chair(37, 16, 1);
        this.chair(43, 16, 0);
        for (int z = 9; z <= 12; z++)
            this.put(44, f + 1, z, BOOKSHELF, 0);
        this.put(43, f + 1, 9, CHEST, 4);
        this.put(37, f + 1, 19, WOOL, 11);
        this.put(38, f + 1, 19, WOOL, 11);
        this.lamp(40, 10);
        this.lamp(43, 18);
    }

    private void paintMessHall() {
        int f = this.facilityFloor;
        this.table(28, 10, 3, 2, IRON_BLOCK, 0);
        this.table(28, 16, 3, 2, IRON_BLOCK, 0);
        this.chair(27, 10, 1);
        this.chair(31, 10, 0);
        this.chair(27, 16, 1);
        this.chair(31, 16, 0);

        // Kitchen line: counters, cooking, water and food stores.
        this.fillBox(27, 27, f + 1, f + 2, 18, 20, STONE_BRICKS, 0);
        this.put(27, f + 1, 18, FURNACE, 2);
        this.put(27, f + 1, 19, CAULDRON, 0);
        this.put(28, f + 1, 20, CHEST, 2);
        this.put(31, f + 1, 19, CHEST, 3);
        this.put(31, f + 1, 18, HOPPER, 0);
        this.put(30, f + 1, 20, BOOKSHELF, 0);
        this.put(27, f + 1, 9, WOOL, 14);
        this.lamp(29, 11);
        this.lamp(29, 18);
    }

    private void paintLivingQuarters() {
        int f = this.facilityFloor;
        // Four separate bunks with lockers, personal storage and a shared bench.
        for (int x : new int[]{28, 30}) {
            // Each bunk is a real two-block bed; two rows provide four beds.
            this.put(x, f + 1, -18, BED, 0);
            this.put(x, f + 1, -17, BED, 8);
            this.put(x, f + 1, -11, BED, 0);
            this.put(x, f + 1, -10, BED, 8);
        }
        this.put(31, f + 1, -17, CHEST, 2);
        this.put(31, f + 1, -10, CHEST, 2);
        this.put(27, f + 1, -12, IRON_BLOCK, 0);
        this.put(27, f + 1, -14, IRON_BLOCK, 0);
        this.put(27, f + 1, -16, IRON_BLOCK, 0);
        this.table(28, -19, 3, 1, STONE_BRICKS, 0);
        this.chair(30, -18, 1);
        this.put(30, f + 1, -12, BOOKSHELF, 0);
        this.put(30, f + 1, -15, BOOKSHELF, 0);
        this.lamp(29, -13);
        this.lamp(29, -19);
    }

    private void paintLaboratory() {
        int f = this.facilityFloor;
        // Actual benches, sample storage, containment cabinets and utility sinks.
        this.table(38, -18, 5, 2, IRON_BLOCK, 0);
        this.table(38, -12, 5, 2, IRON_BLOCK, 0);
        this.put(37, f + 1, -19, CHEST, 2);
        this.put(43, f + 1, -19, CHEST, 3);
        this.put(38, f + 1, -9, CAULDRON, 0);
        this.put(40, f + 1, -9, BREWING_STAND, 0);
        this.put(42, f + 1, -9, FURNACE, 2);
        this.put(44, f + 1, -12, GLASS, 0);
        this.put(44, f + 2, -12, GLASS, 0);
        this.put(44, f + 3, -12, GLASS, 0);
        this.put(44, f + 1, -15, GLASS, 0);
        this.put(44, f + 2, -15, GLASS, 0);
        this.put(44, f + 3, -15, GLASS, 0);
        this.put(37, f + 1, -15, BED, 0);
        this.put(37, f + 1, -14, BED, 8);
        this.put(37, f + 1, -18, BOOKSHELF, 0);
        this.lamp(40, -19);
        this.lamp(42, -10);
    }

    private void paintShelterClinic() {
        int f = this.facilityFloor;
        // The shelter variant keeps the same full facility plan, but this wing
        // is stocked as a clinic, ration store and water-treatment room.
        this.put(37, f + 1, -10, BED, 0);
        this.put(37, f + 1, -9, BED, 8);
        this.put(43, f + 1, -10, CHEST, 2);
        this.put(43, f + 1, -12, CHEST, 2);
        this.put(43, f + 1, -14, CHEST, 2);
        this.put(38, f + 1, -18, CAULDRON, 0);
        this.put(40, f + 1, -18, FURNACE, 2);
        this.put(42, f + 1, -18, HOPPER, 0);
        this.put(37, f + 1, -19, BOOKSHELF, 0);
        this.put(44, f + 1, -19, WOOL, 14);
        this.put(40, f + 1, -14, IRON_BLOCK, 0);
        this.lamp(40, -11);
        this.lamp(42, -18);
    }

    private void paintFloodedWing() {
        int f = this.facilityFloor;
        // Flooding is confined to a damaged utility sump; the command, office,
        // mess and sleeping rooms remain furnished and accessible above it.
        this.paintLaboratory();
        this.fillBox(38, 42, f + 1, f + 1, -20, -19, WATER, 0);
        this.put(37, f + 1, -19, CHEST, 2);
        this.put(44, f + 1, -19, CAULDRON, 0);
        this.put(43, f + 1, -18, TERRACOTTA, RUST_RED);
        this.put(43, f + 1, -17, TERRACOTTA, RUST_BROWN);
        this.put(44, f + 2, -17, COBBLE, 0);
    }

    private void paintFacilityFurniture() {
        this.paintCentralRoom();
        this.paintDirectorsRoom();
        this.paintMessHall();
        this.paintLivingQuarters();

        switch (this.variant) {
            case LABORATORY:
                this.paintLaboratory();
                break;
            case FALLOUT_SHELTER:
                this.paintShelterClinic();
                break;
            case FLOODED:
                this.paintFloodedWing();
                break;
            default:
                break;
        }
    }
}
