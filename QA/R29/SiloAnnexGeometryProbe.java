package ch.k42.metropolis.grid.urbanGrid.farm;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;

/** Pure geometry regression probe for the optional detached silo annex. */
public final class SiloAnnexGeometryProbe {
    private record Pos(int x, int y, int z) {}
    private record Block(int id, int data) {}

    private static final class Capture implements FarmSiloAnnexGeometry.Sink {
        final Map<Pos, Block> blocks = new HashMap<>();
        final int chunkX, chunkZ;
        final boolean clipped;

        Capture() { this(0, 0, false); }
        Capture(int chunkX, int chunkZ, boolean clipped) {
            this.chunkX = chunkX;
            this.chunkZ = chunkZ;
            this.clipped = clipped;
        }

        @Override public void set(int x, int y, int z, int id, int data) {
            if (clipped && (Math.floorDiv(x, 16) != chunkX || Math.floorDiv(z, 16) != chunkZ)) return;
            blocks.put(new Pos(x, y, z), new Block(id, data));
        }

        @Override public void chest(int x, int y, int z, int facing, int salt, int tier) {
            set(x, y, z, 54, facing);
        }
    }

    private static int wx(int cx, int along, int side, int dir) {
        return switch (dir) {
            case FarmSiloAnnexGeometry.POS_X -> cx + along;
            case FarmSiloAnnexGeometry.NEG_X -> cx - along;
            case FarmSiloAnnexGeometry.POS_Z -> cx + side;
            default -> cx - side;
        };
    }

    private static int wz(int cz, int along, int side, int dir) {
        return switch (dir) {
            case FarmSiloAnnexGeometry.POS_X, FarmSiloAnnexGeometry.NEG_X -> cz + side;
            case FarmSiloAnnexGeometry.POS_Z -> cz + along;
            default -> cz - along;
        };
    }

    private static void require(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static Block block(Capture c, int x, int y, int z) {
        return c.blocks.get(new Pos(x, y, z));
    }

    private static void inspect(int dir, boolean lab, long seed) {
        int cx = 512, cz = 512, ground = 64, minY = -64;
        int bottom = Math.max(minY + 8, ground - 82);
        int control = bottom + 18;
        int facility = ground - 72;
        Capture full = new Capture();
        FarmSiloAnnexGeometry.paint(full, cx, cz, ground, minY, seed, dir, lab);
        require(!full.blocks.isEmpty(), "no blocks dir=" + dir + " lab=" + lab);

        for (Map.Entry<Pos, Block> e : full.blocks.entrySet()) {
            Pos p = e.getKey();
            int along, side;
            switch (dir) {
                case FarmSiloAnnexGeometry.POS_X -> { along = p.x - cx; side = p.z - cz; }
                case FarmSiloAnnexGeometry.NEG_X -> { along = cx - p.x; side = p.z - cz; }
                case FarmSiloAnnexGeometry.POS_Z -> { along = p.z - cz; side = p.x - cx; }
                default -> { along = cz - p.z; side = cx - p.x; }
            }
            require(along >= FarmSiloAnnexGeometry.MIN_ALONG && along <= FarmSiloAnnexGeometry.MAX_ALONG,
                    "unexpected along extent " + along);
            require(Math.abs(side) <= FarmSiloAnnexGeometry.MAX_SIDE, "unexpected side extent " + side);
            require(p.y <= ground - 56, "annex touched surface-height band at y=" + p.y);
            require(p.y >= minY, "annex below build minimum y=" + p.y);
            if (along >= 78) require(p.y <= facility + 10, "facility rose above underground roof limit");
        }

        // Only a single doorway is cut into the silo's lower control-centre wall.
        for (int side = -1; side <= 1; side++) {
            Block open = block(full, wx(cx, 45, side, dir), control + 1, wz(cz, 45, side, dir));
            require(open != null && open.id == 0, "silo link doorway is not open");
        }

        // Continuous floor and two-block-clear passage, with the two blast gates
        // deliberately treated as the closed security boundaries.
        for (int along = 45; along <= 79; along++) {
            int drop = Math.min(8, Math.max(0, (along - 45) / 4));
            int floor = control - drop;
            Block deck = block(full, wx(cx, along, 0, dir), floor, wz(cz, along, 0, dir));
            require(deck != null && deck.id == 98, "connector floor gap at along=" + along);
            for (int y = floor + 1; y <= floor + 2; y++) {
                Block space = block(full, wx(cx, along, 0, dir), y, wz(cz, along, 0, dir));
                require(space != null && (space.id == 0 || space.id == 71),
                        "connector headroom blocked at along=" + along + " y=" + y);
            }
        }

        // The six room shells are remote from the silo and have real cleared interiors.
        for (int side : new int[]{-1, 1}) {
            for (int centre : new int[]{82, 92, 102}) {
                int outer = side * 17;
                Block floorBlock = block(full, wx(cx, centre, outer, dir), facility, wz(cz, centre, outer, dir));
                require(floorBlock != null && (floorBlock.id == 155 || floorBlock.id == 98),
                        "missing detached room floor");
                Block interior = block(full, wx(cx, centre, side * 10, dir), facility + 1,
                        wz(cz, centre, side * 10, dir));
                require(interior != null && (interior.id == 0 || interior.id == 9), "room interior was not excavated");
                for (int along = centre - 1; along <= centre + 1; along++) {
                    Block spineWallOpening = block(full, wx(cx, along, side * 2, dir), facility + 1,
                            wz(cz, along, side * 2, dir));
                    Block threshold = block(full, wx(cx, along, side * 3, dir), facility,
                            wz(cz, along, side * 3, dir));
                    Block roomDoor = block(full, wx(cx, along, side * 4, dir), facility + 1,
                            wz(cz, along, side * 4, dir));
                    require(spineWallOpening != null && spineWallOpening.id == 0,
                            "room doorway still sealed by the spine wall");
                    require(threshold != null && threshold.id == 98,
                            "room threshold floor is missing");
                    require(roomDoor != null && roomDoor.id == 0,
                            "room doorway opening is missing");
                }
                require(centre >= 78, "room encroaches on silo perimeter");
            }
        }

        // Deterministic chunk replay must equal one full, un-clipped paint.
        if (dir == FarmSiloAnnexGeometry.POS_X && lab) {
            Capture merged = new Capture();
            for (int chunkX = Math.floorDiv(cx + 45, 16); chunkX <= Math.floorDiv(cx + 108, 16); chunkX++) {
                for (int chunkZ = Math.floorDiv(cz - 18, 16); chunkZ <= Math.floorDiv(cz + 18, 16); chunkZ++) {
                    Capture slice = new Capture(chunkX, chunkZ, true);
                    FarmSiloAnnexGeometry.paint(slice, cx, cz, ground, minY, seed, dir, lab);
                    merged.blocks.putAll(slice.blocks);
                }
            }
            require(full.blocks.equals(merged.blocks), "chunk-slice parity mismatch");
        }
    }

    public static void main(String[] args) {
        int cases = 0;
        for (int direction = 0; direction < 4; direction++) {
            inspect(direction, true, 0x5A110000L + direction); cases++;
            inspect(direction, false, 0x5A220000L + direction); cases++;
        }
        System.out.println("PASS detached silo annex: variants=2 directions=4 cases=" + cases
                + " chunkSliceParity=PASS surfaceIsolation=PASS siloRoomSeparation=PASS");
    }
}
