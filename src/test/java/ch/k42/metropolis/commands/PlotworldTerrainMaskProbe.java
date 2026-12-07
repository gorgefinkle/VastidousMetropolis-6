package ch.k42.metropolis.commands;

import ch.k42.metropolis.grid.urbanGrid.enums.ContextType;
import ch.k42.metropolis.grid.urbanGrid.enums.SchematicType;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Headless persistence and cell-role regression test for the one-chunk R79 grid. */
public final class PlotworldTerrainMaskProbe {
    public static void main(String[] args) throws Exception {
        List<SchematicPlotLayout.Request> sources = List.of(
                new SchematicPlotLayout.Request("asset-a", "a-variants", ContextType.FARM,
                        SchematicType.BUILD, 32, 20, 32, false, 0),
                new SchematicPlotLayout.Request("asset-b", "b-variants", ContextType.RESIDENTIAL,
                        SchematicType.BUILD, 48, 20, 16, false, 1),
                new SchematicPlotLayout.Request("boat-a", "boat-family", ContextType.OCEAN,
                        SchematicType.BUILD, 48, 18, 32, false, 2));
        SchematicPlotLayout.Plan plan = new SchematicPlotLayout().plan(sources);
        PlotworldTerrainMask generated = PlotworldTerrainMask.fromPlan(plan);

        Path file = Files.createTempFile("metro-r73-topology-", ".bin");
        try {
            generated.save(file.toFile());
            PlotworldTerrainMask loaded = PlotworldTerrainMask.load(file.toFile());
            require(loaded != null, "saved topology reloads");
            require(loaded.widthPlots() == plan.widthPlots && loaded.depthPlots() == plan.depthPlots,
                    "persisted dimensions match the one-chunk layout plan");
            require(loaded.reservedCellCount() == plan.occupiedPlotCells,
                    "all and only schematic footprint chunks are marked as assets");
            require(loaded.separatorCellCount() == plan.separatorPlotCells,
                    "all explicit concrete chunks survive persistence");
            int expectedWaterCells = 0;
            for (SchematicPlotLayout.Slot slot : plan.slots) {
                if (SchematicPlotLayout.isWaterSlot(slot.request)) {
                    expectedWaterCells += slot.plotWidth * slot.plotLength;
                }
            }
            require(loaded.waterCellCount() == expectedWaterCells && expectedWaterCells > 0,
                    "boat schematic footprint chunks are persisted as water cells");

            for (SchematicPlotLayout.Slot slot : plan.slots) {
                for (int z = slot.plotZ - 1; z < slot.plotZ - 1 + slot.plotLength; z++) {
                    for (int x = slot.plotX - 1; x < slot.plotX - 1 + slot.plotWidth; x++) {
                        require(loaded.isReservedCell(x, z), "schematic footprint chunk is reserved as an asset");
                        require(loaded.isPlotCell(x, z), "schematic assets remain plot cells within the zero-road grid");
                        require(!loaded.isSeparatorCell(x, z), "asset chunk cannot also be a concrete separator");
                        require(!loaded.isOrdinaryPlotChunk(x, z), "asset chunk cannot be mistaken for a claimable plot");
                        boolean boatCell = SchematicPlotLayout.isWaterSlot(slot.request);
                        require(loaded.isWaterCell(x, z) == boatCell,
                                "only boat asset cells receive water substrate");
                    }
                }
            }
            for (SchematicPlotLayout.Cell cell : plan.separatorCells) {
                require(loaded.isSeparatorCell(cell.x(), cell.z()), "separator chunk survives serialization");
                require(!loaded.isReservedCell(cell.x(), cell.z()), "separator is not part of an asset merge");
                require(!loaded.isOrdinaryPlotChunk(cell.x(), cell.z()), "separator cannot be claimed as a normal plot");
                require(!loaded.isPlotCell(cell.x(), cell.z()), "plotfloor is never classified as a plot cell");
            }

            require(loaded.isSeparatorCell(0, 0) && !loaded.isPlotCell(0, 0),
                    "finite outer plotfloor cells do not masquerade as grass plots");
            for (SchematicPlotLayout.Cell cell : plan.unclaimedCells) {
                require(loaded.isOrdinaryPlotChunk(cell.x(), cell.z()),
                        "each planned empty grass plot is a claimable P2 cell");
                for (int dz = -1; dz <= 1; dz++) {
                    for (int dx = -1; dx <= 1; dx++) {
                        if (dx == 0 && dz == 0) continue;
                        require(loaded.isSeparatorCell(cell.x() + dx, cell.z() + dz),
                                "every claimable plot persists its full concrete plotfloor ring");
                    }
                }
            }

            int ordinary = 0;
            for (int z = 0; z < plan.depthPlots; z++) {
                for (int x = 0; x < plan.widthPlots; x++) {
                    if (loaded.isOrdinaryPlotChunk(x, z)) ordinary++;
                }
            }
            require(ordinary == plan.unclaimedPlotCells && ordinary > 0,
                    "unmarked chunks remain ordinary claimable PlotSquared plots");
            require(!loaded.containsCell(-1, 0) && !loaded.containsCell(plan.widthPlots, 0),
                    "no terrain topology extends beyond the finite grid");
            System.out.println("PASS R73 topology mask: " + loaded.reservedCellCount()
                    + " asset chunks, " + loaded.separatorCellCount() + " protected concrete chunks, "
                    + ordinary + " claimable plots, format v5 water-role persistence");
        } finally {
            Files.deleteIfExists(file);
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
