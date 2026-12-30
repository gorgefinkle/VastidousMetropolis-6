package ch.k42.metropolis.grid.urbanGrid.river;

import ch.k42.metropolis.grid.urbanGrid.enums.ContextType;
import ch.k42.metropolis.grid.urbanGrid.layout.WorldLayout;

/** City-ring fallback checks for residual dry creek-origin ZONE slivers. */
public final class CreekSliverRingFallbackProbe {
    private CreekSliverRingFallbackProbe() { }

    public static void main(String[] args) {
        int checks = 0;
        require(BoundedRiverDryHandoff.plannedUse(WorldLayout.ZONE, ContextType.RESIDENTIAL)
                        == BoundedRiverOwnershipPlan.DryUse.NATURAL_BANK,
                "a planning-only ZONE cell was misclassified as a real city district"); checks++;
        require(BoundedRiverDryHandoff.plannedUse(WorldLayout.ZONE, ContextType.HIGHRISE)
                        == BoundedRiverOwnershipPlan.DryUse.NATURAL_BANK,
                "a highrise preference inside a non-district ZONE overrode creek-bank ownership"); checks++;
        require(BoundedRiverDryHandoff.plannedUse(WorldLayout.BLOCK, ContextType.RESIDENTIAL)
                        == BoundedRiverOwnershipPlan.DryUse.CITY_BLOCK,
                "a real residential BLOCK lost city ownership"); checks++;
        require(BoundedRiverDryHandoff.plannedUse(WorldLayout.BLOCK, ContextType.HIGHRISE)
                        == BoundedRiverOwnershipPlan.DryUse.CITY_BLOCK,
                "a real highrise BLOCK lost city ownership"); checks++;
        require(BoundedRiverDryHandoff.plannedUse(WorldLayout.ZONE, ContextType.FARM)
                        == BoundedRiverOwnershipPlan.DryUse.NATURAL_BANK,
                "farm-ring sliver lost its farm/natural owner"); checks++;
        require(BoundedRiverDryHandoff.plannedUse(WorldLayout.ZONE, ContextType.FOREST)
                        == BoundedRiverOwnershipPlan.DryUse.NATURAL_BANK,
                "forest-ring sliver lost its forest owner"); checks++;
        require(BoundedRiverDryHandoff.plannedUse(WorldLayout.ZONE, null)
                        == BoundedRiverOwnershipPlan.DryUse.NATURAL_BANK,
                "missing ring context did not retain safe natural fallback"); checks++;
        require(BoundedRiverDryHandoff.resolveCell(
                        BoundedRiverOwnershipPlan.Owner.DRY_CANDIDATE, WorldLayout.ZONE, ContextType.RESIDENTIAL)
                        == BoundedRiverOwnershipPlan.Owner.VEGETATED_BANK,
                "creek bank in a planning-only ZONE did not remain river-owned"); checks++;
        require(BoundedRiverDryHandoff.resolveCell(
                        BoundedRiverOwnershipPlan.Owner.DRY_CANDIDATE, WorldLayout.BLOCK, ContextType.RESIDENTIAL)
                        == BoundedRiverOwnershipPlan.Owner.CITY,
                "creek handoff stole a real residential BLOCK"); checks++;
        require(BoundedRiverDryHandoff.resolveCell(
                        BoundedRiverOwnershipPlan.Owner.DRY_CANDIDATE, WorldLayout.ZONE, ContextType.FARM)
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
