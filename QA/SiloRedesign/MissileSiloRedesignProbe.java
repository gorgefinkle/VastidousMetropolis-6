package ch.k42.metropolis.grid.urbanGrid.farm;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Determinism, hatch states, no-road surface, furnished rooms and chunk parity. */
public final class MissileSiloRedesignProbe {
    private static final int CX = 48, CZ = 48, GROUND = 96, MIN_Y = -64;
    private static final long SEED = 0x5A17C0DEL;

    private static final class Capture implements FarmMissileSiloGeometry.Sink {
        final Map<String, String> blocks = new HashMap<>();
        final Map<String, String> chests = new HashMap<>();
        final Integer chunkX, chunkZ;

        Capture(Integer chunkX, Integer chunkZ) {
            this.chunkX = chunkX;
            this.chunkZ = chunkZ;
        }

        @Override public void set(int x, int y, int z, int id, int data) {
            if (this.chunkX != null &&
                    (Math.floorDiv(x, 16) != this.chunkX || Math.floorDiv(z, 16) != this.chunkZ)) return;
            this.blocks.put(key(x, y, z), id + ":" + data);
        }

        @Override public void chest(int x, int y, int z, int facing, int salt, int tier) {
            if (this.chunkX != null &&
                    (Math.floorDiv(x, 16) != this.chunkX || Math.floorDiv(z, 16) != this.chunkZ)) return;
            this.chests.put(key(x, y, z), facing + ":" + salt + ":" + tier);
        }
    }

    private static String key(int x, int y, int z) { return x + "," + y + "," + z; }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static String state(Capture c, int x, int y, int z) {
        return c.blocks.get(key(x, y, z));
    }

    private static int countId(Capture c, int id) {
        int count = 0;
        String prefix = id + ":";
        for (String value : c.blocks.values()) if (value.startsWith(prefix)) count++;
        return count;
    }

    private static int countAtY(Capture c, int y) {
        int count = 0;
        for (String k : c.blocks.keySet()) {
            String[] xyz = k.split(",");
            if (Integer.parseInt(xyz[1]) == y) count++;
        }
        return count;
    }

    private static Capture render(FarmMissileSiloGeometry.Variant variant,
                                  long seed, Integer chunkX, Integer chunkZ) {
        Capture c = new Capture(chunkX, chunkZ);
        FarmMissileSiloGeometry.paint(c, CX, CZ, GROUND, MIN_Y, seed, variant);
        return c;
    }

    private static void auditSiteBoundsAndSurface(Capture c, String label) {
        for (Map.Entry<String,String> e : c.blocks.entrySet()) {
            String[] xyz = e.getKey().split(",");
            int x = Integer.parseInt(xyz[0]);
            int y = Integer.parseInt(xyz[1]);
            int z = Integer.parseInt(xyz[2]);
            check(Math.abs(x - CX) <= 46 && Math.abs(z - CZ) <= 46,
                    label + ": geometry escaped reserved 6x6 site at " + e.getKey());
            check(y <= GROUND + 1, label + ": above-grade structure taller than hatch collar at " + e.getKey());
            check(!e.getValue().startsWith("13:"), label + ": gravel/road surface found at " + e.getKey());
            check(!e.getValue().startsWith("208:"), label + ": grass-path/service road found at " + e.getKey());
            check(!e.getValue().startsWith("85:"), label + ": perimeter fence found at " + e.getKey());
            check(!e.getValue().startsWith("107:"), label + ": vehicle gate found at " + e.getKey());
            check(!e.getValue().startsWith("101:"), label + ": iron-bar grating or disconnected bars found at " + e.getKey());
        }
        check(countAtY(c, GROUND) > 500, label + ": monumental surface hatch/collar is missing");
        check(countAtY(c, GROUND + 1) > 0, label + ": mechanical collar actuators are missing");
        for (int y = GROUND - 12; y <= GROUND + 1; y++) {
            String ladder = state(c, CX - 15, y, CZ);
            check(ladder == null || !ladder.startsWith("65:"),
                    label + ": access ladder incorrectly reaches the surface at y=" + y);
        }
    }

    private static void auditFurnishedFacility(FarmMissileSiloGeometry.Variant variant) {
        Capture c = render(variant, SEED, null, null);
        int floor = GROUND - FarmMissileSiloGeometry.SHAFT_DEPTH
                + 18;
        String label = variant.toString();

        // Two independent layers of security at the end of the enclosed passage.
        check("71:0".equals(state(c, CX + 25, floor + 1, CZ)),
                label + ": outer three-leaf blast door is missing");
        check("71:0".equals(state(c, CX + 26, floor + 1, CZ)),
                label + ": inner security door is missing; entry airlock is incomplete");
        check("98:0".equals(state(c, CX + 22, floor, CZ)),
                label + ": enclosed connector floor is missing");
        check("98:0".equals(state(c, CX + 22, floor + 1, CZ - 2)),
                label + ": enclosed connector side wall is missing");
        check("42:0".equals(state(c, CX + 22, floor + 5, CZ)),
                label + ": enclosed connector roof is missing");

        // Tunnel -> blast door -> entry vestibule -> central hall -> command room.
        check("0:0".equals(state(c, CX + 30, floor + 2, CZ)),
                label + ": entry vestibule is not open");
        check("0:0".equals(state(c, CX + 34, floor + 2, CZ)),
                label + ": main hall is not open");
        check("71:0".equals(state(c, CX + 36, floor + 1, CZ)),
                label + ": central-room security door is missing");

        // Central command/conference room, director's office and mess hall.
        check("126:0".equals(state(c, CX + 39, floor + 2, CZ - 2)),
                label + ": central room table is missing");
        check("126:0".equals(state(c, CX + 39, floor + 2, CZ + 11)),
                label + ": director's desk is missing");
        check("126:0".equals(state(c, CX + 28, floor + 2, CZ + 10)),
                label + ": mess hall table is missing");
        check(countId(c, 26) >= 4, label + ": sleeping quarters/medical beds are missing");
        check(countId(c, 54) >= 5, label + ": personal and facility storage is missing");
        check(countId(c, 61) >= 1, label + ": kitchen or utility furnace is missing");
        check(countId(c, 124) >= 8, label + ": interior lighting is missing");
        check(countId(c, 47) >= 3, label + ": records/bookshelf furnishings are missing");
        check(countId(c, 71) >= 14, label + ": interior room security doors are incomplete");

        if (variant == FarmMissileSiloGeometry.Variant.LABORATORY) {
            check("117:0".equals(state(c, CX + 40, floor + 1, CZ - 9)),
                    label + ": laboratory equipment is missing");
            check("118:0".equals(state(c, CX + 38, floor + 1, CZ - 9)),
                    label + ": laboratory utility sink is missing");
        } else if (variant == FarmMissileSiloGeometry.Variant.FALLOUT_SHELTER) {
            check("118:0".equals(state(c, CX + 38, floor + 1, CZ - 18)),
                    label + ": shelter water-treatment equipment is missing");
            check(countId(c, 54) >= 7, label + ": shelter ration storage is incomplete");
        } else {
            check(countId(c, 9) >= 8, label + ": flooded service sump is missing");
            check("118:0".equals(state(c, CX + 44, floor + 1, CZ - 19)),
                    label + ": water-damaged utility wing is not furnished");
        }

        // Room ceiling and floor remain real, walkable volumes.
        check("98:0".equals(state(c, CX + 40, floor, CZ)),
                label + ": central room floor is missing");
        check("0:0".equals(state(c, CX + 40, floor + 4, CZ)),
                label + ": central room volume is blocked");
    }

    private static void auditOptionalFacility() {
        Capture c = render(FarmMissileSiloGeometry.Variant.NONE, SEED, null, null);
        int floor = GROUND - FarmMissileSiloGeometry.SHAFT_DEPTH + 18;
        check(state(c, CX + 25, floor + 1, CZ) == null,
                "NONE: an optional facility/airlock was painted despite the no-facility roll");
        check(countId(c, 98) > 1000, "NONE: the shaft must still have its own lining and galleries");
    }

    private static void auditHatchStates() {
        Set<Integer> states = new HashSet<>();
        for (long seed = 0; seed < 256; seed++)
            states.add(FarmMissileSiloGeometry.hatchStateFor(seed, CX, CZ));
        check(states.size() == 4, "surface hatch does not expose all four deterministic states");
    }

    private static void auditDeterminismAndChunkParity(FarmMissileSiloGeometry.Variant variant) {
        Capture full = render(variant, SEED, null, null);
        Capture repeat = render(variant, SEED, null, null);
        check(full.blocks.equals(repeat.blocks), variant + ": block geometry is nondeterministic");
        check(full.chests.equals(repeat.chests), variant + ": chest operations are nondeterministic");
        auditSiteBoundsAndSurface(full, variant.toString());

        for (int chunkX = 0; chunkX < 6; chunkX++) {
            for (int chunkZ = 0; chunkZ < 6; chunkZ++) {
                Capture slice = render(variant, SEED, chunkX, chunkZ);
                Map<String,String> expectedBlocks = new HashMap<>();
                Map<String,String> expectedChests = new HashMap<>();
                for (Map.Entry<String,String> e : full.blocks.entrySet()) {
                    String[] xyz = e.getKey().split(",");
                    if (Math.floorDiv(Integer.parseInt(xyz[0]),16) == chunkX &&
                            Math.floorDiv(Integer.parseInt(xyz[2]),16) == chunkZ)
                        expectedBlocks.put(e.getKey(), e.getValue());
                }
                for (Map.Entry<String,String> e : full.chests.entrySet()) {
                    String[] xyz = e.getKey().split(",");
                    if (Math.floorDiv(Integer.parseInt(xyz[0]),16) == chunkX &&
                            Math.floorDiv(Integer.parseInt(xyz[2]),16) == chunkZ)
                        expectedChests.put(e.getKey(), e.getValue());
                }
                check(expectedBlocks.equals(slice.blocks),
                        variant + ": block chunk-slice mismatch at " + chunkX + "," + chunkZ);
                check(expectedChests.equals(slice.chests),
                        variant + ": chest chunk-slice mismatch at " + chunkX + "," + chunkZ);
            }
        }
    }

    public static void main(String[] args) {
        auditHatchStates();
        auditDeterminismAndChunkParity(FarmMissileSiloGeometry.Variant.NONE);
        auditOptionalFacility();
        for (FarmMissileSiloGeometry.Variant v : new FarmMissileSiloGeometry.Variant[]{
                FarmMissileSiloGeometry.Variant.LABORATORY,
                FarmMissileSiloGeometry.Variant.FALLOUT_SHELTER,
                FarmMissileSiloGeometry.Variant.FLOODED}) {
            auditFurnishedFacility(v);
            auditDeterminismAndChunkParity(v);
        }
        System.out.println("All redesigned missile-silo geometry checks passed.");
    }
}
