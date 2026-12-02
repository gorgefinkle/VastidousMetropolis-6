package ch.k42.metropolis.grid.urbanGrid.farm;

/**
 * Detached underground laboratory or fallout-shelter annex for the modern
 * R28 missile silo. The annex is deliberately placed well beyond the silo's
 * 46-block surface perimeter. Only a narrow descending passage and one
 * controlled doorway touch the silo; no rooms are built around or inside it.
 *
 * Coordinates are local to the silo. "along" points away from the silo and
 * "side" spans the annex width. The geometry is deterministic and writes
 * through a chunk-clipping sink, exactly like the silo geometry.
 */
final class FarmSiloAnnexGeometry {
    interface Sink {
        void set(int x, int y, int z, int id, int data);
        void chest(int x, int y, int z, int facing, int salt, int tier);
    }

    static final int POS_X = 0, NEG_X = 1, POS_Z = 2, NEG_Z = 3;
    static final int MIN_ALONG = 45;
    static final int MAX_ALONG = 108;
    static final int MAX_SIDE = 18;
    static final int FACILITY_FLOOR_DROP = 8;

    private static final int AIR = 0, STONE = 1, DIRT = 3, COBBLE = 4, PLANKS = 5, COBWEB = 30;
    private static final int WATER = 9, GLASS = 20, BED = 26, BOOKSHELF = 47;
    private static final int IRON_BLOCK = 42, STONE_BRICKS = 98, IRON_BARS = 101;
    private static final int GLASS_PANE = 102, LADDER = 65, IRON_DOOR = 71;
    private static final int FENCE = 85, TORCH = 50, CHEST = 54, FURNACE = 61;
    private static final int CAULDRON = 118, REDSTONE_LAMP = 123, QUARTZ = 155;
    private static final int TERRACOTTA = 159, HAY = 170, HOPPER = 154;
    private static final int BREWING_STAND = 117, COBBLE_STAIRS = 67, WOOD_SLAB = 126;
    private static final int IRON_TRAPDOOR = 167, REDSTONE_BLOCK = 152;

    private final Sink out;
    private final int cx, cz, groundY, minY, direction;
    private final int controlFloor, floorY;
    private final long seed;
    private final boolean laboratory;

    private FarmSiloAnnexGeometry(Sink out, int cx, int cz, int groundY, int minY,
                                  long seed, int direction, boolean laboratory) {
        this.out = out;
        this.cx = cx;
        this.cz = cz;
        this.groundY = groundY;
        this.minY = minY;
        this.seed = seed;
        this.direction = Math.floorMod(direction, 4);
        this.laboratory = laboratory;
        int bottom = Math.max(minY + 8, groundY - 82);
        this.controlFloor = bottom + 18;
        this.floorY = groundY - 72;
    }

    static void paint(Sink out, int cx, int cz, int groundY, int minY,
                      long seed, int direction, boolean laboratory) {
        FarmSiloAnnexGeometry geometry =
                new FarmSiloAnnexGeometry(out, cx, cz, groundY, minY, seed, direction, laboratory);
        geometry.paint();
    }

    private void paint() {
        // If the world has insufficient depth, leave the modern silo untouched.
        if (this.floorY <= this.minY + 4 || this.floorY >= this.controlFloor) return;
        paintSiloConnection();
        paintDescendingConnector();
        paintSpine();
        paintRoomShells();
        paintRoomDoorways();
        paintRoomInteriors();
    }

    private int worldX(int along, int side) {
        switch (this.direction) {
            case POS_X: return this.cx + along;
            case NEG_X: return this.cx - along;
            case POS_Z: return this.cx + side;
            default: return this.cx - side;
        }
    }

    private int worldZ(int along, int side) {
        switch (this.direction) {
            case POS_X:
            case NEG_X: return this.cz + side;
            case POS_Z: return this.cz + along;
            default: return this.cz - along;
        }
    }

    private void put(int along, int y, int side, int id, int data) {
        // Nothing in the annex is ever allowed near the surface farm layer.
        if (y < this.minY || y > this.groundY - 56 || y >= 320) return;
        this.out.set(worldX(along, side), y, worldZ(along, side), id, data);
    }

    private void chest(int along, int side, int facing, int salt, int tier) {
        this.out.chest(worldX(along, side), this.floorY + 1,
                worldZ(along, side), facing, salt, tier);
    }

    private int connectorFloor(int along) {
        int drop = Math.min(FACILITY_FLOOR_DROP, Math.max(0, (along - MIN_ALONG) / 4));
        return this.controlFloor - drop;
    }

    private void paintSiloConnection() {
        // This is the only edit to the silo: a framed personnel doorway through
        // the east/west/north/south outer wall at the lowest control-centre level.
        for (int side = -2; side <= 2; side++) {
            this.put(MIN_ALONG, this.controlFloor + 4, side, IRON_BLOCK, 0);
            for (int y = this.controlFloor + 1; y <= this.controlFloor + 3; y++) {
                if (Math.abs(side) == 2) this.put(MIN_ALONG, y, side, IRON_BLOCK, 0);
                else this.put(MIN_ALONG, y, side, AIR, 0);
            }
        }
    }

    private void paintDescendingConnector() {
        // A three-block clear passage descends eight blocks over 32 blocks.
        // Its floor remains walkable in one-block steps; sidewalls and ceiling
        // form a continuous reinforced tunnel, not an open trench.
        for (int along = MIN_ALONG; along <= 79; along++) {
            int f = connectorFloor(along);
            for (int side = -2; side <= 2; side++) {
                this.put(along, f, side, STONE_BRICKS, 0);
                this.put(along, f + 4, side, STONE_BRICKS, 0);
                if (Math.abs(side) == 2) {
                    for (int y = f + 1; y <= f + 3; y++)
                        this.put(along, y, side, y == f + 3 ? IRON_BLOCK : STONE_BRICKS, 0);
                } else {
                    for (int y = f + 1; y <= f + 3; y++) this.put(along, y, side, AIR, 0);
                }
            }
            if (along % 8 == 0) {
                this.put(along, f + 3, -1, REDSTONE_LAMP, 0);
                this.put(along, f + 3, 1, REDSTONE_LAMP, 0);
            }
        }
        paintBlastBulkhead(49, connectorFloor(49), 2701);
        paintBlastBulkhead(76, connectorFloor(76), 2702);

        // A small arrival vestibule flares to five blocks wide at the annex end.
        for (int along = 77; along <= 80; along++) {
            int f = this.floorY;
            for (int side = -4; side <= 4; side++) {
                this.put(along, f, side, STONE_BRICKS, 0);
                this.put(along, f + 5, side, IRON_BLOCK, 0);
                if (Math.abs(side) == 4) {
                    for (int y = f + 1; y <= f + 4; y++) this.put(along, y, side, STONE_BRICKS, 0);
                } else {
                    for (int y = f + 1; y <= f + 4; y++) this.put(along, y, side, AIR, 0);
                }
            }
        }
    }

    private void paintBlastBulkhead(int along, int floor, int salt) {
        for (int side = -2; side <= 2; side++) {
            for (int y = floor + 1; y <= floor + 3; y++) {
                this.put(along, y, side, Math.abs(side) == 2 ? IRON_BLOCK : IRON_BARS, 0);
            }
            this.put(along, floor + 4, side, IRON_BLOCK, 0);
        }
        for (int side = -1; side <= 1; side++) {
            this.put(along, floor + 1, side, IRON_DOOR, 0);
            this.put(along, floor + 2, side, IRON_DOOR, 8);
        }
        this.put(along - 1, floor + 5, 0, REDSTONE_LAMP, 0);
        this.put(along + 1, floor + 5, 0, REDSTONE_LAMP, 0);
    }

    private void paintSpine() {
        for (int along = 79; along <= 108; along++) {
            this.put(along, this.floorY, -2, STONE_BRICKS, 0);
            this.put(along, this.floorY, -1, STONE_BRICKS, 0);
            this.put(along, this.floorY, 0, STONE_BRICKS, 0);
            this.put(along, this.floorY, 1, STONE_BRICKS, 0);
            this.put(along, this.floorY, 2, STONE_BRICKS, 0);
            this.put(along, this.floorY + 5, -2, IRON_BLOCK, 0);
            this.put(along, this.floorY + 5, -1, STONE_BRICKS, 0);
            this.put(along, this.floorY + 5, 0, STONE_BRICKS, 0);
            this.put(along, this.floorY + 5, 1, STONE_BRICKS, 0);
            this.put(along, this.floorY + 5, 2, IRON_BLOCK, 0);
            for (int y = this.floorY + 1; y <= this.floorY + 4; y++) {
                this.put(along, y, -2, STONE_BRICKS, 0);
                this.put(along, y, 2, STONE_BRICKS, 0);
                for (int side = -1; side <= 1; side++) this.put(along, y, side, AIR, 0);
            }
            if ((along - 80) % 6 == 0) this.put(along, this.floorY + 4, 0, REDSTONE_LAMP, 0);
            // Keep the connector/arrival transition clear; decay clutter starts deeper in the spine.
            if (along >= 84 && FarmRandom.unit(this.seed, along, this.direction, 2710) < 0.14)
                this.put(along, this.floorY + 1, 0, COBWEB, 0);
        }
        // End bulkhead closes the far end without blocking any of the six rooms.
        for (int side = -2; side <= 2; side++) {
            for (int y = this.floorY + 1; y <= this.floorY + 4; y++)
                this.put(108, y, side, IRON_BLOCK, 0);
        }
        for (int side = -1; side <= 1; side++) {
            this.put(108, this.floorY + 1, side, IRON_DOOR, 0);
            this.put(108, this.floorY + 2, side, IRON_DOOR, 8);
        }
    }

    private int roomHeight(int side, int slot) {
        if (this.laboratory) {
            if (side > 0) return slot == 1 ? 7 : 5;          // wet lab, containment, server vault
            return slot == 1 ? 9 : 5;                       // decon, double-height lab, director's office
        }
        if (side > 0) return slot == 0 ? 6 : 5;              // cistern, generators, stores
        return slot == 1 ? 6 : 5;                           // infirmary, dormitory, mess
    }

    private int roomMaterial() {
        return this.laboratory ? QUARTZ : STONE_BRICKS;
    }

    private void paintRoomShells() {
        int[] centres = {82, 92, 102};
        for (int sign : new int[]{-1, 1}) {
            for (int slot = 0; slot < centres.length; slot++) {
                int centre = centres[slot], a0 = centre - 4, a1 = centre + 4;
                int inner = sign * 4, outer = sign * 17;
                int lo = Math.min(inner, outer), hi = Math.max(inner, outer);
                int roof = this.floorY + roomHeight(sign, slot);
                for (int along = a0; along <= a1; along++) {
                    for (int side = lo; side <= hi; side++) {
                        this.put(along, this.floorY, side, roomMaterial(), 0);
                        this.put(along, roof, side, this.laboratory ? IRON_BLOCK : STONE_BRICKS, 0);
                        if (side > lo && side < hi) {
                            for (int y = this.floorY + 1; y < roof; y++) this.put(along, y, side, AIR, 0);
                        }
                    }
                    for (int y = this.floorY + 1; y < roof; y++) {
                        this.put(along, y, inner, this.laboratory ? TERRACOTTA : IRON_BLOCK, this.laboratory ? 7 : 0);
                        this.put(along, y, outer, this.laboratory ? TERRACOTTA : STONE_BRICKS, this.laboratory ? 7 : 0);
                    }
                }
                for (int side = lo; side <= hi; side++) {
                    for (int y = this.floorY + 1; y < roof; y++) {
                        this.put(a0, y, side, STONE_BRICKS, 0);
                        this.put(a1, y, side, STONE_BRICKS, 0);
                    }
                }
                this.put(centre, roof - 1, sign * 10, REDSTONE_LAMP, 0);
            }
        }
    }

    private void paintRoomDoorways() {
        int[] centres = {82, 92, 102};
        for (int sign : new int[]{-1, 1}) {
            int inner = sign * 4;
            for (int centre : centres) {
                for (int along = centre - 1; along <= centre + 1; along++) {
                    // Open the spine wall as well as the room wall. The one-block
                    // buffer becomes a proper threshold so each room is reachable.
                    this.put(along, this.floorY, sign * 3, STONE_BRICKS, 0);
                    this.put(along, this.floorY + 5, sign * 3, IRON_BLOCK, 0);
                    for (int y = this.floorY + 1; y <= this.floorY + 3; y++) {
                        this.put(along, y, sign * 2, AIR, 0);
                        this.put(along, y, sign * 3, AIR, 0);
                        this.put(along, y, inner, AIR, 0);
                    }
                }
                for (int y = this.floorY + 1; y <= this.floorY + 3; y++) {
                    this.put(centre - 2, y, inner, IRON_BLOCK, 0);
                    this.put(centre + 2, y, inner, IRON_BLOCK, 0);
                }
                for (int along = centre - 2; along <= centre + 2; along++)
                    this.put(along, this.floorY + 4, inner, IRON_BLOCK, 0);
            }
        }
    }

    private void paintRoomInteriors() {
        int[] centres = {82, 92, 102};
        for (int sign : new int[]{-1, 1}) {
            for (int slot = 0; slot < centres.length; slot++) {
                int centre = centres[slot];
                if (this.laboratory) paintLabRoom(sign, slot, centre);
                else paintShelterRoom(sign, slot, centre);
            }
        }
    }

    private void paintLabRoom(int sign, int slot, int a) {
        if (sign > 0 && slot == 0) {                         // wet laboratory
            for (int side = 7; side <= 15; side += 4) {
                this.put(a - 3, this.floorY + 1, side, QUARTZ, 0);
                this.put(a - 2, this.floorY + 1, side, GLASS, 0);
                this.put(a - 1, this.floorY + 1, side, BREWING_STAND, 0);
            }
            for (int along = a - 3; along <= a + 3; along += 3)
                this.put(along, this.floorY + 1, 16, CAULDRON, 0);
            this.chest(a + 3, 14, 4, 2801, 1);
        } else if (sign > 0 && slot == 1) {                  // containment hall
            for (int i = 0; i < 3; i++) {
                int centre = a - 3 + i * 3;
                for (int side = 7; side <= 14; side++) {
                    this.put(centre - 1, this.floorY + 1, side, IRON_BLOCK, 0);
                    this.put(centre + 1, this.floorY + 1, side, IRON_BLOCK, 0);
                    this.put(centre - 1, this.floorY + 3, side, GLASS, 0);
                    this.put(centre + 1, this.floorY + 3, side, GLASS, 0);
                }
                for (int along = centre - 1; along <= centre + 1; along++) {
                    this.put(along, this.floorY + 3, 7, IRON_BARS, 0);
                    this.put(along, this.floorY + 3, 14, IRON_BARS, 0);
                }
            }
            this.chest(a + 3, 15, 4, 2802, 1);
        } else if (sign > 0) {                              // server vault
            for (int side = 7; side <= 15; side += 2) {
                for (int y = this.floorY + 1; y <= this.floorY + 3; y++)
                    this.put(a - 2, y, side, y == this.floorY + 3 ? REDSTONE_LAMP : IRON_BARS, 0);
            }
            this.chest(a + 3, 15, 4, 2803, 2);
        } else if (slot == 0) {                             // decontamination
            for (int along = a - 3; along <= a + 3; along += 3) {
                this.put(along, this.floorY + 1, -15, CAULDRON, 3);
                this.put(along, this.floorY + 2, -15, IRON_BARS, 0);
                this.put(along, this.floorY + 3, -15, GLASS_PANE, 0);
            }
            this.chest(a + 3, -15, 4, 2804, 0);
        } else if (slot == 1) {                            // double-height main laboratory
            for (int along = a - 3; along <= a + 3; along += 2) {
                this.put(along, this.floorY + 1, -8, QUARTZ, 0);
                this.put(along, this.floorY + 2, -8, GLASS, 0);
                this.put(along, this.floorY + 3, -8, GLASS_PANE, 0);
                this.put(along, this.floorY + 1, -14, IRON_BLOCK, 0);
            }
            for (int y = this.floorY + 1; y <= this.floorY + 5; y++)
                this.put(a, y, -11, IRON_BARS, 0);
            this.chest(a + 3, -15, 4, 2805, 2);
        } else {                                           // director's office
            for (int side = -15; side <= -7; side += 2)
                this.put(a - 3, this.floorY + 1, side, BOOKSHELF, 0);
            this.put(a, this.floorY + 1, -14, FENCE, 0);
            this.put(a, this.floorY + 2, -14, WOOD_SLAB, 2);
            this.put(a + 2, this.floorY + 1, -12, BED, 0);
            this.chest(a + 3, -15, 4, 2806, 2);
        }
    }

    private void paintShelterRoom(int sign, int slot, int a) {
        if (sign > 0 && slot == 0) {                         // cistern
            for (int along = a - 3; along <= a + 3; along++) {
                for (int side = 7; side <= 15; side++) {
                    boolean rim = along == a - 3 || along == a + 3 || side == 7 || side == 15;
                    if (rim) {
                        this.put(along, this.floorY + 1, side, IRON_BLOCK, 0);
                        this.put(along, this.floorY + 2, side, STONE_BRICKS, 0);
                    } else {
                        this.put(along, this.floorY + 1, side, WATER, 0);
                    }
                }
            }
            this.put(a, this.floorY + 3, 11, IRON_BARS, 0);
            this.chest(a + 3, 16, 4, 2810, 0);
        } else if (sign > 0 && slot == 1) {                  // generator room
            for (int along = a - 3; along <= a + 3; along += 3) {
                this.put(along, this.floorY + 1, 8, FURNACE, 2);
                this.put(along, this.floorY + 2, 8, IRON_BLOCK, 0);
                this.put(along, this.floorY + 3, 8, REDSTONE_LAMP, 0);
                this.put(along, this.floorY + 1, 14, REDSTONE_BLOCK, 0);
            }
            this.chest(a + 3, 15, 4, 2811, 1);
        } else if (sign > 0) {                              // supply vault
            for (int along = a - 3; along <= a + 3; along += 2)
                for (int side = 8; side <= 15; side += 3) {
                    this.put(along, this.floorY + 1, side, HAY, 0);
                    this.put(along, this.floorY + 2, side, HAY, 0);
                }
            this.chest(a + 3, 15, 4, 2812, 1);
        } else if (slot == 0) {                             // infirmary
            for (int along = a - 3; along <= a + 3; along += 3) {
                this.put(along, this.floorY + 1, -15, BED, 0);
                this.put(along, this.floorY + 1, -14, BED, 8);
                this.put(along, this.floorY + 1, -8, CAULDRON, 0);
            }
            this.chest(a + 3, -15, 4, 2813, 1);
        } else if (slot == 1) {                            // dormitory
            for (int along = a - 3; along <= a + 3; along += 3) {
                this.put(along, this.floorY + 1, -15, BED, 0);
                this.put(along, this.floorY + 1, -14, BED, 8);
                this.put(along, this.floorY + 1, -7, IRON_BLOCK, 0);
                this.put(along, this.floorY + 2, -7, IRON_BLOCK, 0);
            }
            this.chest(a + 3, -15, 4, 2814, 0);
        } else {                                           // mess hall
            for (int along = a - 2; along <= a + 2; along += 2) {
                this.put(along, this.floorY + 1, -15, FURNACE, 2);
                this.put(along, this.floorY + 1, -9, FENCE, 0);
                this.put(along, this.floorY + 2, -9, WOOD_SLAB, 2);
            }
            this.chest(a + 3, -15, 4, 2815, 1);
        }
    }
}
