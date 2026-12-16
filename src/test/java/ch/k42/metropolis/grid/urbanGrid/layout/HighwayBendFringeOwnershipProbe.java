package ch.k42.metropolis.grid.urbanGrid.layout;

import ch.k42.metropolis.grid.urbanGrid.highway.HighwayNetwork;

/** Regression: highway-bend woodland release may retire only newly carved, unreserved frontage. */
public final class HighwayBendFringeOwnershipProbe {
    private static int checks;

    private static void ok(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }

    private static WorldLayout.Domain candidate() {
        WorldLayout.Domain d = new WorldLayout.Domain(31, 0, 0, 12, 12, 1);
        for (int z = 3; z <= 4; z++) {
            d.kind[5][z] = (byte) WorldLayout.STREET;
            d.kind[6][z] = (byte) WorldLayout.ZONE;
            d.kind[3][z] = (byte) WorldLayout.NATURAL;
            d.kind[4][z] = (byte) WorldLayout.NATURAL;
            d.kind[7][z] = (byte) WorldLayout.NATURAL;
            d.kind[8][z] = (byte) WorldLayout.NATURAL;
        }
        return d;
    }

    private static final HighwayNetwork.Mask CLOSED_NORTH_BEND_FACE = (x, z) ->
            (x == 5 && z == 5) || (x == 4 && z == 5) || (x == 5 && z == 6);

    private static int release(WorldLayout.Domain d) {
        return HighwayBendFringe.release(d, CLOSED_NORTH_BEND_FACE, (x, z) -> false);
    }

    private static long key(int x, int z) {
        return ((long) x << 32) ^ (z & 0xffffffffL);
    }

    public static void main(String[] args) {
        WorldLayout.Domain ordinary = candidate();
        int released = release(ordinary);
        ok(released == 4, "a two-cell, forest-flanked cut tail may be released");
        for (int z = 3; z <= 4; z++) {
            ok(ordinary.kindAt(5, z) == WorldLayout.NATURAL,
                    "the eligible obsolete street tail is naturalized");
            ok(ordinary.kindAt(6, z) == WorldLayout.NATURAL,
                    "its matching dry shoulder is naturalized with it");
            ok(WorldLayout.naturalOriginLabel(ordinary,5,z).equals("HIGHWAY_BEND_FRINGE")
                            && WorldLayout.naturalOriginLabel(ordinary,6,z).equals("HIGHWAY_BEND_FRINGE"),
                    "both released cells retain the constrained highway-bend ownership source");
        }

        WorldLayout.Domain fixed = candidate();
        fixed.fixedRoadBeforeCarve = new boolean[13][13];
        fixed.fixedRoadBeforeCarve[5][4] = true;
        ok(release(fixed) == 0,
                "a pre-subdivision street cannot be erased as a highway-bend fringe");
        ok(fixed.kindAt(5, 4) == WorldLayout.STREET && fixed.kindAt(6, 4) == WorldLayout.ZONE,
                "pre-carve street and its adjacent zone retain their owners");

        WorldLayout.Domain rural = candidate();
        rural.ruralBoundaryRoads.add(key(5, 4));
        ok(release(rural) == 0,
                "an explicitly protected rural boundary road cannot be naturalized");
        ok(rural.kindAt(5, 4) == WorldLayout.STREET,
                "protected rural road remains a street");

        WorldLayout.Domain noRing = candidate();
        noRing.noRing = new boolean[13][13];
        noRing.noRing[6][4] = true;
        ok(release(noRing) == 0,
                "a zone half reserved by no-ring ownership cannot be reclaimed as woodland");
        ok(noRing.kindAt(5, 4) == WorldLayout.STREET && noRing.kindAt(6, 4) == WorldLayout.ZONE,
                "no-ring reservation preserves both sides of the pair");

        WorldLayout.Domain shoreRoad = candidate();
        shoreRoad.shoreRoad = new boolean[13][13];
        shoreRoad.shoreRoad[6][4] = true;
        ok(release(shoreRoad) == 0,
                "a shore-road reservation on the dry half blocks fringe release");
        ok(shoreRoad.kindAt(6, 4) == WorldLayout.ZONE,
                "shore-road-owned dry cell remains in its planned zone");

        System.out.println("HighwayBendFringeOwnershipProbe PASS checks=" + checks);
    }
}
