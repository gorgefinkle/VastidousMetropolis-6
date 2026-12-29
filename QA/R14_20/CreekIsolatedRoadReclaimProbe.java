package ch.k42.metropolis.grid.urbanGrid;

import ch.k42.metropolis.grid.urbanGrid.layout.WorldLayout;

/** Regression checks for isolated RoadParcels left behind by creek/Morphomos handoff. */
public final class CreekIsolatedRoadReclaimProbe {
    private static void check(boolean expected, boolean actual, String label) {
        if (expected != actual) throw new AssertionError(label + " expected=" + expected + " actual=" + actual);
    }

    public static void main(String[] args) {
        check(true, CreekRoadOwnership.mayReclaimIsolatedRoad(
                WorldLayout.UNCLAIMED, false, false, false, true),
                "unowned creek-adjacent isolated road is reclaimed");
        check(false, CreekRoadOwnership.mayReclaimIsolatedRoad(
                WorldLayout.STREET, false, false, false, true),
                "immutable street remains protected");
        check(false, CreekRoadOwnership.mayReclaimIsolatedRoad(
                WorldLayout.LANE, false, false, false, true),
                "immutable lane remains protected");
        check(false, CreekRoadOwnership.mayReclaimIsolatedRoad(
                WorldLayout.UNCLAIMED, true, false, false, true),
                "city road remains protected");
        check(false, CreekRoadOwnership.mayReclaimIsolatedRoad(
                WorldLayout.UNCLAIMED, false, true, false, true),
                "accepted connected creek road remains protected");
        check(false, CreekRoadOwnership.mayReclaimIsolatedRoad(
                WorldLayout.UNCLAIMED, false, false, true, true),
                "lot footprint remains protected");
        check(false, CreekRoadOwnership.mayReclaimIsolatedRoad(
                WorldLayout.UNCLAIMED, false, false, false, false),
                "unrelated isolated road is untouched");
        System.out.println("CreekIsolatedRoadReclaimProbe: PASS (7 ownership cases)");
    }
}