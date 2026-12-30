package ch.k42.metropolis.grid.urbanGrid.river;

/** Verifies that both provisional and resolved bank owners remain attached to a creek carrier. */
public final class BoundedRiverSiteOwnershipProbe {
    private BoundedRiverSiteOwnershipProbe() { }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        using(BoundedRiverOwnershipPlan.Owner.WATER, true);
        using(BoundedRiverOwnershipPlan.Owner.PARK_BRIDGE, true);
        using(BoundedRiverOwnershipPlan.Owner.DRY_CANDIDATE, true);
        using(BoundedRiverOwnershipPlan.Owner.VEGETATED_BANK, true);

        using(BoundedRiverOwnershipPlan.Owner.PARK, false);
        using(BoundedRiverOwnershipPlan.Owner.PARK_ROAD, false);
        using(BoundedRiverOwnershipPlan.Owner.CITY, false);
        using(BoundedRiverOwnershipPlan.Owner.CITY_ROAD, false);
        using(BoundedRiverOwnershipPlan.Owner.RECEIVING_WATER, false);
        using(BoundedRiverOwnershipPlan.Owner.OUTSIDE, false);

        check(BoundedRiverDryHandoff.mayPlaceRiver(
                        BoundedRiverOwnershipPlan.Owner.VEGETATED_BANK),
                "resolved vegetated bank must be paintable by its creek carrier");
        check(!BoundedRiverDryHandoff.mayPlaceRiver(
                        BoundedRiverOwnershipPlan.Owner.CITY),
                "city ownership must not be stolen by creek painting");
        System.out.println("PASS R132 creek site ownership: resolved bank stays with its river carrier.");
    }

    private static void using(BoundedRiverOwnershipPlan.Owner owner, boolean expected) {
        check(BoundedRiverSites.isCreekOwnedCell(owner) == expected,
                "unexpected creek site lookup result for " + owner);
    }
}
