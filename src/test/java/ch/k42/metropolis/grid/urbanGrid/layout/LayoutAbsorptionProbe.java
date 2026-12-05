package ch.k42.metropolis.grid.urbanGrid.layout;

/**
 * Focused regression probes for multi-chunk dry remainder absorption and the
 * final FOREST ownership handoff. Kept dependency-free so CI can run it beside
 * the schematic plotworld probes.
 */
public final class LayoutAbsorptionProbe {
    private LayoutAbsorptionProbe() {}

    public static void main(String[] args) {
        testEastAbsorbsTwoByFiveRemainder();
        testEastAbsorbsToTenByFive();
        testProductionAbsorbPocketsCommitsTenByFive();
        testAbsorptionHonorsCurrentRelaxationLimit();
        testAllFourGrowthDirections();
        testWaterAndMissingRoadRejectAbsorption();
        testDryRemaindersBecomeForestButWaterRemainsShore();
        System.out.println("PASS R53: production 10x5 absorption, active relaxation cap, mixed 2x5/3x5 geometry, four directions, water/domain protection and Forest fallback");
    }

    private static void testEastAbsorbsTwoByFiveRemainder() {
        WorldLayout.Domain domain = domain(0, 0, 20, 12);
        WorldLayout.Rect block = new WorldLayout.Rect(2, 3, 8, 7); // 7x5
        fill(domain, block, WorldLayout.BLOCK);
        // Mixed remainder: four cells were never assigned by the carve,
        // while the other six were explicitly closed as dry ZONE.
        fill(domain, new WorldLayout.Rect(9, 3, 9, 6), WorldLayout.UNCLAIMED);
        domain.kind[9 - domain.minX][7 - domain.minZ] = (byte) WorldLayout.ZONE;
        fill(domain, new WorldLayout.Rect(10, 3, 10, 7), WorldLayout.ZONE);
        fill(domain, new WorldLayout.Rect(11, 3, 11, 7), WorldLayout.STREET);

        WorldLayout.Rect grown = WorldLayout.growAcrossDryPocket(domain, block, 1, 17, null);
        require(grown != null, "a 7x5 block must absorb a complete dry 2x5 strip when a road borders its far edge");
        require(grown.minX == 2 && grown.maxX == 10 && grown.minZ == 3 && grown.maxZ == 7,
                "7x5 plus 2x5 must become one legal 9x5 rectangle");
        require(grown.width() == 9 && grown.depth() == 5, "the absorbed shape must remain rectangular");
        require(domain.kindAt(9, 3) == WorldLayout.UNCLAIMED,
                "a proposed growth is transactional; the probe itself must not mutate the domain");
    }

    private static void testEastAbsorbsToTenByFive() {
        WorldLayout.Domain domain = domain(0, 0, 20, 12);
        WorldLayout.Rect block = new WorldLayout.Rect(2, 3, 8, 7); // 7x5
        fill(domain, block, WorldLayout.BLOCK);
        fill(domain, new WorldLayout.Rect(9, 3, 11, 7), WorldLayout.ZONE); // 3x5
        fill(domain, new WorldLayout.Rect(12, 3, 12, 7), WorldLayout.STREET);

        WorldLayout.Rect grown = WorldLayout.growAcrossDryPocket(domain, block, 1, 17, null);
        require(grown != null, "a multi-chunk dry strip must be considered as one absorption");
        require(grown.width() == 10 && grown.depth() == 5,
                "7x5 plus 3x5 must produce the reported 10x5 acceptable rectangle");
        require(grown.maxX == 11, "the full 3-cell remainder must be absorbed");
    }

    private static void testProductionAbsorbPocketsCommitsTenByFive() {
        // Exercise the actual production pass, not only its geometry helper.
        WorldLayout layout = new WorldLayout(
                new ch.k42.metropolis.grid.urbanGrid.highway.HighwayNetwork(
                        1L, 120.0, 20.0, 0.1, 1.0, 0.0),
                1L, 4, 14, 64);
        WorldLayout.Domain domain = domain(0, 0, 20, 12);
        WorldLayout.Rect block = new WorldLayout.Rect(2, 3, 8, 7); // 7x5
        domain.blocks.add(block);
        fill(domain, block, WorldLayout.BLOCK);
        fill(domain, new WorldLayout.Rect(9, 3, 11, 7), WorldLayout.ZONE); // 3x5
        fill(domain, new WorldLayout.Rect(12, 3, 12, 7), WorldLayout.STREET);

        layout.absorbPockets(domain);

        require(domain.blocks.size() == 1, "production absorption must retain the same single district rectangle");
        WorldLayout.Rect committed = domain.blocks.get(0);
        require(committed.width() == 10 && committed.depth() == 5
                        && committed.minX == 2 && committed.maxX == 11
                        && committed.minZ == 3 && committed.maxZ == 7,
                "production absorbPockets() must commit the full 10x5 rectangle, not only report a proposed extent");
        for (int x = 9; x <= 11; x++) for (int z = 3; z <= 7; z++) {
            require(domain.kindAt(x, z) == WorldLayout.BLOCK,
                    "production absorption must reassign every absorbed cell to BLOCK");
        }
        require(domain.kindAt(12, 5) == WorldLayout.STREET,
                "production absorption must preserve the existing outer street");
    }

    private static void testAbsorptionHonorsCurrentRelaxationLimit() {
        WorldLayout layout = new WorldLayout(
                new ch.k42.metropolis.grid.urbanGrid.highway.HighwayNetwork(
                        2L, 120.0, 20.0, 0.1, 1.0, 0.0),
                2L, 4, 8, 64);
        layout.setBlockSlack(5);
        WorldLayout.Domain domain = domain(0, 0, 20, 12);
        WorldLayout.Rect block = new WorldLayout.Rect(2, 3, 8, 7); // 7x5
        domain.blocks.add(block);
        fill(domain, block, WorldLayout.BLOCK);
        fill(domain, new WorldLayout.Rect(9, 3, 11, 7), WorldLayout.ZONE); // 3x5
        fill(domain, new WorldLayout.Rect(12, 3, 12, 7), WorldLayout.STREET);

        // Before a relaxation trial widens maxBlock, the current trial is
        // still capped at 8. The global slack=5 must not leak into this pass.
        layout.absorbPockets(domain);
        require(domain.blocks.get(0).width() == 7,
                "a strict maxBlock=8 trial must not absorb a 3-chunk strip into a 10-wide rectangle");

        WorldLayout relaxed = new WorldLayout(
                new ch.k42.metropolis.grid.urbanGrid.highway.HighwayNetwork(
                        3L, 120.0, 20.0, 0.1, 1.0, 0.0),
                3L, 4, 10, 64);
        WorldLayout.Domain relaxedDomain = domain(0, 0, 20, 12);
        relaxedDomain.blocks.add(block);
        fill(relaxedDomain, block, WorldLayout.BLOCK);
        fill(relaxedDomain, new WorldLayout.Rect(9, 3, 11, 7), WorldLayout.ZONE);
        fill(relaxedDomain, new WorldLayout.Rect(12, 3, 12, 7), WorldLayout.STREET);
        relaxed.absorbPockets(relaxedDomain);
        require(relaxedDomain.blocks.get(0).width() == 10,
                "a trial whose active maxBlock is 10 may absorb the same 3x5 strip into a 10x5 rectangle");
    }

    private static void testAllFourGrowthDirections() {
        for (int side = 0; side < 4; side++) {
            WorldLayout.Domain domain = domain(0, 0, 20, 20);
            WorldLayout.Rect block = new WorldLayout.Rect(6, 6, 12, 10); // 7x5
            fill(domain, block, WorldLayout.BLOCK);
            WorldLayout.Rect pocket;
            WorldLayout.Rect road;
            WorldLayout.Rect expected;
            switch (side) {
                case 0 -> {
                    pocket = new WorldLayout.Rect(6, 4, 12, 5);
                    road = new WorldLayout.Rect(6, 3, 12, 3);
                    expected = new WorldLayout.Rect(6, 4, 12, 10);
                }
                case 1 -> {
                    pocket = new WorldLayout.Rect(13, 6, 14, 10);
                    road = new WorldLayout.Rect(15, 6, 15, 10);
                    expected = new WorldLayout.Rect(6, 6, 14, 10);
                }
                case 2 -> {
                    pocket = new WorldLayout.Rect(6, 11, 12, 12);
                    road = new WorldLayout.Rect(6, 13, 12, 13);
                    expected = new WorldLayout.Rect(6, 6, 12, 12);
                }
                default -> {
                    pocket = new WorldLayout.Rect(4, 6, 5, 10);
                    road = new WorldLayout.Rect(3, 6, 3, 10);
                    expected = new WorldLayout.Rect(4, 6, 12, 10);
                }
            }
            fill(domain, pocket, WorldLayout.ZONE);
            fill(domain, road, WorldLayout.STREET);
            WorldLayout.Rect grown = WorldLayout.growAcrossDryPocket(domain, block, side, 17, null);
            require(grown != null && same(grown, expected),
                    "multi-chunk absorption must work in direction " + side + " without making an L-shaped plot");
        }
    }

    private static void testWaterAndMissingRoadRejectAbsorption() {
        WorldLayout.Domain wet = domain(0, 0, 20, 12);
        WorldLayout.Rect block = new WorldLayout.Rect(2, 3, 8, 7);
        fill(wet, block, WorldLayout.BLOCK);
        fill(wet, new WorldLayout.Rect(9, 3, 10, 7), WorldLayout.ZONE);
        fill(wet, new WorldLayout.Rect(11, 3, 11, 7), WorldLayout.STREET);
        WorldLayout.Rect throughWater = WorldLayout.growAcrossDryPocket(
                wet, block, 1, 17, (x, z) -> x == 10 && z == 5);
        require(throughWater == null, "an actual water cell must never be absorbed into a building block");

        WorldLayout.Domain noRoad = domain(0, 0, 20, 12);
        fill(noRoad, block, WorldLayout.BLOCK);
        fill(noRoad, new WorldLayout.Rect(9, 3, 10, 7), WorldLayout.ZONE);
        fill(noRoad, new WorldLayout.Rect(11, 3, 11, 7), WorldLayout.NATURAL);
        WorldLayout.Rect intoUnownedEdge = WorldLayout.growAcrossDryPocket(noRoad, block, 1, 17, null);
        require(intoUnownedEdge == null, "absorption must stop unless the complete new outer edge is an existing road");

        WorldLayout.Domain foreign = domain(0, 0, 20, 12);
        fill(foreign, block, WorldLayout.BLOCK);
        fill(foreign, new WorldLayout.Rect(9, 3, 10, 7), WorldLayout.ZONE);
        fill(foreign, new WorldLayout.Rect(11, 3, 11, 7), WorldLayout.STREET);
        foreign.owned[9 - foreign.minX][5 - foreign.minZ] = false;
        require(WorldLayout.growAcrossDryPocket(foreign, block, 1, 17, null) == null,
                "absorption must not consume a coordinate belonging to a neighboring domain");
    }

    private static void testDryRemaindersBecomeForestButWaterRemainsShore() {
        WorldLayout.Domain domain = domain(0, 0, 12, 8);
        fill(domain, new WorldLayout.Rect(0, 0, 12, 8), WorldLayout.STREET);
        fill(domain, new WorldLayout.Rect(3, 1, 9, 5), WorldLayout.BLOCK);
        // Four unclaimed + six ZONE cells form the mixed dry 2x5 remainder.
        fill(domain, new WorldLayout.Rect(1, 1, 1, 4), WorldLayout.UNCLAIMED);
        domain.kind[1][5] = (byte) WorldLayout.ZONE;
        fill(domain, new WorldLayout.Rect(2, 1, 2, 5), WorldLayout.ZONE);
        domain.kind[10][0] = (byte) WorldLayout.ZONE; // actual shore/water cell
        domain.kind[11][7] = (byte) WorldLayout.UNCLAIMED; // bounding-box cell owned by another domain
        domain.owned[11][7] = false;
        WorldLayout.Mask water = (x, z) -> x == 10 && z == 0;
        PlannedShoreOwnership.Prepared noAdditionalBank = new PlannedShoreOwnership.Prepared(
                null, domain.minX, domain.minZ, domain.maxX, domain.maxZ);

        DryRemainderOwnership.Result result = DryRemainderOwnership.commit(domain, water, noAdditionalBank);
        require(result.woodland == 10, "all ten unowned dry cells, including city-adjacent remainder, must transfer to forest");
        require(result.unresolved == 5, "only the five dry cells directly touching the city block still require block/road ownership");
        for (int x = 1; x <= 2; x++) for (int z = 1; z <= 5; z++) {
            require(domain.kindAt(x, z) == WorldLayout.NATURAL,
                    "dry fallback cell (" + x + "," + z + ") must be NATURAL/FOREST, never ZONE");
        }
        require(domain.kindAt(10, 0) == WorldLayout.ZONE,
                "a true water/shore cell remains ZONE and is not repainted forest");
        require(domain.kindAt(11, 7) == WorldLayout.UNCLAIMED,
                "a neighboring domain's cell inside this domain's bounding box remains untouched");
    }

    private static WorldLayout.Domain domain(int minX, int minZ, int maxX, int maxZ) {
        return new WorldLayout.Domain(1, minX, minZ, maxX, maxZ, 1);
    }

    private static void fill(WorldLayout.Domain domain, WorldLayout.Rect rect, int kind) {
        for (int x = rect.minX; x <= rect.maxX; x++) {
            for (int z = rect.minZ; z <= rect.maxZ; z++) {
                domain.kind[x - domain.minX][z - domain.minZ] = (byte) kind;
            }
        }
    }

    private static boolean same(WorldLayout.Rect a, WorldLayout.Rect b) {
        return a.minX == b.minX && a.maxX == b.maxX
                && a.minZ == b.minZ && a.maxZ == b.maxZ;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
