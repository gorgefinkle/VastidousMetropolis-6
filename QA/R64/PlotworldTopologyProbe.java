package ch.k42.metropolis.commands;

import ch.k42.metropolis.grid.urbanGrid.enums.ContextType;
import ch.k42.metropolis.grid.urbanGrid.enums.SchematicType;

import java.io.IOException;
import java.util.List;

/**
 * Runtime regression probe for a rectangular 2x5-cell MegaMall-style reservation using R69's minimum merge dimensions.
 * It verifies that every internal east/south street and its crossings are
 * encoded before any world chunk is generated.
 */
public final class PlotworldTopologyProbe {
    public static void main(String[] args) throws IOException {
        SchematicPlotLayout.Request megaMall = new SchematicPlotLayout.Request(
                "megamallcut.schem", "MegaMall", ContextType.FARM,
                SchematicType.BUILD, 32, 40, 144, false, 0);
        SchematicPlotLayout.Plan plan = new SchematicPlotLayout().plan(List.of(megaMall));

        require(plan.slots.size() == 1, "one MegaMall source must get one asset slot");
        SchematicPlotLayout.Slot slot = plan.slots.get(0);
        require(slot.plotWidth == 2 && slot.plotLength == 5,
                "the exact-fit fixture must produce a 2x5 base-cell asset rectangle");

        PlotworldTerrainMask mask = PlotworldTerrainMask.fromPlan(plan);
        for (int z = 0; z < 5; z++) {
            for (int x = 0; x < 2; x++) {
                require(mask.isReservedCell(x, z), "every MegaMall base cell must be server-reserved");
            }
        }
        for (int z = 0; z < 5; z++) {
            require(mask.isMergedEastEdge(0, z),
                    "the internal east road must be merged for every row of the 2x5 asset");
            require(!mask.isMergedEastEdge(1, z),
                    "the exterior east boundary must not be treated as an internal merge");
        }
        for (int z = 0; z < 4; z++) {
            for (int x = 0; x < 2; x++) {
                require(mask.isMergedSouthEdge(x, z),
                        "the internal south road must be merged for every column and row pair");
            }
        }
        for (int x = 0; x < 2; x++) {
            require(!mask.isMergedSouthEdge(x, 4),
                    "the asset's exterior south boundary must stay intact");
        }
        for (int z = 0; z < 4; z++) {
            require(mask.isMergedSouthEastCorner(0, z),
                    "each internal road crossing in the 2x5 asset must be merged");
            require(!mask.isMergedSouthEastCorner(1, z),
                    "crossings beyond the asset's east edge must remain ordinary roads");
        }
        require(mask.reservedCellCount() == 10, "the topology must reserve exactly ten base cells");
        require(mask.eastMergeCount() == 5, "the topology must contain five internal east joins");
        require(mask.southMergeCount() == 8, "the topology must contain eight internal south joins");

        System.out.println("PASS R64 2x5 topology probe: 10 reserved cells, 5 east joins, 8 south joins, "
                + "4 internal road crossings, no exterior joins swallowed");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
