package ch.k42.metropolis.grid.urbanGrid.river;

import ch.k42.metropolis.grid.urbanGrid.enums.ContextType;

/** City-ring fallback checks for residual dry creek-origin ZONE slivers. */
public final class CreekSliverRingFallbackProbe {
    private CreekSliverRingFallbackProbe() { }

    public static void main(String[] args) {
        int checks = 0;
        require(BoundedRiverDryHandoff.plannedUse(4, ContextType.RESIDENTIAL)
                        == BoundedRiverOwnershipPlan.DryUse.CITY_BLOCK,
                "urban-ring creek sliver did not remain a city district"); checks++;
        require(BoundedRiverDryHandoff.plannedUse(4, ContextType.HIGHRISE)
                        == BoundedRiverOwnershipPlan.DryUse.CITY_BLOCK,
                "highrise-ring creek sliver did not remain city-owned"); checks++;
        require(BoundedRiverDryHandoff.plannedUse(4, ContextType.FARM)
                        == BoundedRiverOwnershipPlan.DryUse.NATURAL_BANK,
                "farm-ring sliver lost its farm/natural owner"); checks++;
        require(BoundedRiverDryHandoff.plannedUse(4, ContextType.FOREST)
                        == BoundedRiverOwnershipPlan.DryUse.NATURAL_BANK,
                "forest-ring sliver lost its forest owner"); checks++;
        require(BoundedRiverDryHandoff.plannedUse(4, null)
                        == BoundedRiverOwnershipPlan.DryUse.NATURAL_BANK,
                "missing ring context did not retain safe natural fallback"); checks++;
        require(BoundedRiverDryHandoff.resolveCell(
                        BoundedRiverOwnershipPlan.Owner.DRY_CANDIDATE, 4, ContextType.RESIDENTIAL)
                        == BoundedRiverOwnershipPlan.Owner.CITY,
                "urban ring was not committed to city ownership"); checks++;
        require(BoundedRiverDryHandoff.resolveCell(
                        BoundedRiverOwnershipPlan.Owner.DRY_CANDIDATE, 4, ContextType.FARM)
                        == BoundedRiverOwnershipPlan.Owner.VEGETATED_BANK,
                "farm ring was incorrectly committed as city block"); checks++;
        require(BoundedRiverDryHandoff.plannedUse(3, null)
                        == BoundedRiverOwnershipPlan.DryUse.CITY_BLOCK,
                "legacy block with no explicit context changed ownership"); checks++;

        System.out.println("R118 CreekSliverRingFallbackProbe: " + checks + "/" + checks + " PASS");
    }

    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
