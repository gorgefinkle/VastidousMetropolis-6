package ch.k42.metropolis.commands;

import ch.k42.metropolis.grid.urbanGrid.enums.ContextType;
import ch.k42.metropolis.grid.urbanGrid.enums.SchematicType;

import java.util.ArrayList;
import java.util.List;

/**
 * Headless probe for the PlotSquared-backed plot-cell planner.
 * This verifies cell geometry and deterministic packing without recreating
 * PlotSquared's own road, floor, border, merge or claim implementation.
 */
public final class SchematicPlotLayoutProbe {
    public static void main(String[] args) {
        List<SchematicPlotLayout.Request> requests = List.of(
                request("farm-large", "farm-variants", ContextType.FARM, SchematicType.BUILD, 96, 30, 64, 0),
                request("farm-large-east", "farm-variants", ContextType.FARM, SchematicType.BUILD, 96, 30, 64, 1),
                request("residential-small", "res-variants", ContextType.RESIDENTIAL, SchematicType.BUILD, 32, 20, 32, 2),
                request("residential-tall", "res-variants", ContextType.RESIDENTIAL, SchematicType.BUILD, 32, 40, 48, 3),
                request("park", "park", ContextType.PARK, SchematicType.BUILD, 224, 30, 176, 4),
                request("filler-a", "filler-a", ContextType.RESIDENTIAL, SchematicType.FILLER, 32, 8, 32, 5),
                request("filler-b", "filler-b", ContextType.RESIDENTIAL, SchematicType.FILLER, 64, 8, 32, 6),
                request("road-a", "road", ContextType.STREET, SchematicType.ROAD, 32, 8, 16, 7),
                request("road-b", "road", ContextType.FOREST, SchematicType.ROAD, 32, 8, 16, 8),
                request("highway-a", "highway", ContextType.HIGHWAY, SchematicType.HIGHWAY, 80, 8, 16, 9)
        );

        SchematicPlotLayout planner = new SchematicPlotLayout();
        SchematicPlotLayout.Plan plan = planner.plan(requests);
        SchematicPlotLayout.Plan repeated = planner.plan(requests);

        require(plan.slots.size() == requests.size(), "each catalogue schematic gets one allocation");
        require(plan.widthPlots > 0 && plan.depthPlots > 0, "finite PlotSquared area has positive dimensions");
        require(plan.unclaimedPlotCells > 0, "vacant cells remain available as native PlotSquared claims");
        require((long) plan.widthPlots * plan.depthPlots
                        == (long) plan.occupiedPlotCells + plan.unclaimedPlotCells,
                "every base PlotSquared cell is either allocated to an asset footprint or remains vacant");
        require(plan.widthPlots == repeated.widthPlots && plan.depthPlots == repeated.depthPlots,
                "the same asset catalogue yields identical finite area bounds");

        for (int i = 0; i < plan.slots.size(); i++) {
            SchematicPlotLayout.Slot slot = plan.slots.get(i);
            SchematicPlotLayout.Slot same = repeated.slots.get(i);
            require(slot.request.stableKey.equals(same.request.stableKey)
                            && slot.plotX == same.plotX && slot.plotZ == same.plotZ
                            && slot.plotWidth == same.plotWidth && slot.plotLength == same.plotLength,
                    "asset-to-PlotSquared-cell assignments are deterministic");
            require(slot.plotX >= 1 && slot.plotZ >= 1
                            && slot.plotX + slot.plotWidth - 1 <= plan.widthPlots
                            && slot.plotZ + slot.plotLength - 1 <= plan.depthPlots,
                    "every asset cell rectangle is contained by the finite P2 area");
            int mergedWidth = 16 + 32 * (slot.plotWidth - 1);
            int mergedLength = 16 + 32 * (slot.plotLength - 1);
            require(mergedWidth >= slot.width && mergedWidth < slot.width + 32,
                    "X merge is the smallest exact P2 rectangle that contains the source schematic");
            require(mergedLength >= slot.length && mergedLength < slot.length + 32,
                    "Z merge is the smallest exact P2 rectangle that contains the source schematic");
            require(slot.unclaimed == false,
                    "the planner does not create synthetic Metro reserve lots");
        }

        // All underlying P2 cell rectangles are pairwise disjoint. Where two
        // rectangles directly adjoin, only the native P2 road lies between them;
        // remaining unused base plots are ordinary claimable space, not per-asset padding.
        for (int i = 0; i < plan.slots.size(); i++) {
            SchematicPlotLayout.Slot left = plan.slots.get(i);
            for (int j = i + 1; j < plan.slots.size(); j++) {
                SchematicPlotLayout.Slot right = plan.slots.get(j);
                boolean clearX = left.plotX + left.plotWidth <= right.plotX
                        || right.plotX + right.plotWidth <= left.plotX;
                boolean clearZ = left.plotZ + left.plotLength <= right.plotZ
                        || right.plotZ + right.plotLength <= left.plotZ;
                require(clearX || clearZ,
                        "different schematic P2 footprints do not overlap; the native 16-block road separates adjacent merged plots");
            }
        }

        // Variant families and major type/district groups retain stable order
        // but are placed by two-dimensional packing, not in separate full-height columns.
        List<String> stableKeys = plan.slots.stream().map(slot -> slot.request.stableKey).toList();
        require(stableKeys.indexOf("farm-large") < stableKeys.indexOf("farm-large-east"),
                "rotations sharing a CONFIG family remain adjacent and in catalogue order");
        require(plan.slots.stream().anyMatch(slot -> slot.request.schematicType == SchematicType.FILLER)
                        && plan.slots.stream().anyMatch(slot -> slot.request.schematicType == SchematicType.ROAD)
                        && plan.slots.stream().anyMatch(slot -> slot.request.schematicType == SchematicType.HIGHWAY),
                "FILLER, ROAD and HIGHWAY assets remain represented in the same plan");

        // Exercise every 16-block boundary where a naïve ceil formula can
        // under-allocate a merged region (16, 32, 48, 64 and 80 blocks).
        List<SchematicPlotLayout.Request> boundaryRequests = new ArrayList<>();
        int[] dimensions = {16, 32, 48, 64, 80};
        for (int i = 0; i < dimensions.length; i++) {
            boundaryRequests.add(request("boundary-" + dimensions[i], "boundary-" + dimensions[i],
                    ContextType.FARM, SchematicType.BUILD, dimensions[i], 8, 16, i));
        }
        SchematicPlotLayout.Plan boundaryPlan = planner.plan(boundaryRequests);
        for (SchematicPlotLayout.Slot slot : boundaryPlan.slots) {
            int merged = 16 + 32 * (slot.plotWidth - 1);
            require(merged >= slot.width && merged < slot.width + 32,
                    "boundary dimension " + slot.width + " receives the minimal containing merge");
        }

        require(SchematicPlotLayout.anchorOffset(16, true, false) == 0,
                "a west/north neighbour keeps the schematic flush to the low edge");
        require(SchematicPlotLayout.anchorOffset(16, false, true) == 16,
                "an east/south neighbour keeps the schematic flush to the high edge");
        require(SchematicPlotLayout.anchorOffset(32, false, false) == 16,
                "unconstrained remainder is centered");
        require(SchematicPlotLayout.anchorOffset(3, false, false) == 0,
                "sub-chunk remainder is rounded down to a chunk-aligned source origin");
        require(SchematicPlotLayout.anchorOffset(3, true, false) == 0
                        && SchematicPlotLayout.anchorOffset(3, false, true) == 3,
                "fit remainder stays away from a directly adjacent schematic");
        require(SchematicPlotLayout.anchorOffset(0, false, false) == 0,
                "an exact-fit merged plot has no synthetic offset");
        require(SchematicPlotLayout.anchorOffset(16, false, false) == 0,
                "a 1x2 source in its 1x3 P2 merge starts on a chunk boundary rather than block 8");
        require(SchematicPlotLayout.anchorOffset(16, false, true) == 16,
                "upper-side adjacency keeps the spare merge chunk on the opposite edge");
        require(SchematicPlotLayout.anchorOffset(31, false, true) == 31,
                "a non-chunk remainder stays entirely opposite the upper-side neighbour");
        require(SchematicPlotLayout.anchorOffset(16, true, true) == 0,
                "two-sided adjacency resolves deterministically without moving the source");
        boolean invalidAnchorRejected = false;
        try {
            SchematicPlotLayout.anchorOffset(-1, false, false);
        } catch (IllegalArgumentException expected) {
            invalidAnchorRejected = true;
        }
        require(invalidAnchorRejected, "negative P2 anchor remainder is rejected");

        boolean duplicateRejected = false;
        try {
            planner.plan(List.of(request("duplicate", "a", ContextType.FARM, SchematicType.BUILD, 16, 8, 16, 0),
                    request("duplicate", "b", ContextType.PARK, SchematicType.BUILD, 16, 8, 16, 1)));
        } catch (IllegalArgumentException expected) {
            duplicateRejected = true;
        }
        require(duplicateRejected, "duplicate stable asset keys are rejected");

        SchematicPlotLayout.Plan oddSourcePlan = planner.plan(List.of(
                request("237x119-source", "odd-source", ContextType.FARM,
                        SchematicType.BUILD, 237, 8, 119, 0)));
        SchematicPlotLayout.Slot oddSource = oddSourcePlan.slots.get(0);
        require(oddSource.width == 237 && oddSource.length == 119,
                "arbitrary source dimensions remain exact and unchanged");
        require(oddSource.plotWidth == 8 && oddSource.plotLength == 5,
                "237x119 source uses the smallest containing P2 merge (240x144)");
        require(16 + 32 * (oddSource.plotWidth - 1) == 240
                        && 16 + 32 * (oddSource.plotLength - 1) == 144,
                "P2 rounds only its plot region; the source schematic itself remains unchanged");

        SchematicPlotLayout.Plan walkwayPlan = planner.plan(List.of(
                request("walkway-a", "pair", ContextType.FARM, SchematicType.BUILD, 16, 8, 16, 0),
                request("walkway-b", "pair", ContextType.FARM, SchematicType.BUILD, 16, 8, 16, 1)));
        SchematicPlotLayout.Slot walkwayA = walkwayPlan.slots.get(0);
        SchematicPlotLayout.Slot walkwayB = walkwayPlan.slots.get(1);
        boolean nativeRoadOnly = (walkwayA.plotX + walkwayA.plotWidth == walkwayB.plotX
                && walkwayA.plotZ == walkwayB.plotZ)
                || (walkwayB.plotX + walkwayB.plotWidth == walkwayA.plotX
                && walkwayA.plotZ == walkwayB.plotZ)
                || (walkwayA.plotZ + walkwayA.plotLength == walkwayB.plotZ
                && walkwayA.plotX == walkwayB.plotX)
                || (walkwayB.plotZ + walkwayB.plotLength == walkwayA.plotZ
                && walkwayA.plotX == walkwayB.plotX);
        require(nativeRoadOnly,
                "two minimum assets pack directly adjacent in P2 cell space; the native 16-block road is their only walkway");

        boolean oversizeRejected = false;
        try {
            planner.plan(List.of(request("too-large", "x", ContextType.FARM, SchematicType.BUILD,
                    Integer.MAX_VALUE, 8, 16, 0)));
        } catch (RuntimeException expected) {
            oversizeRejected = true;
        }
        require(oversizeRejected, "integer overflow and impractically large cell counts are rejected");

        System.out.println("PASS PlotSquared layout: deterministic finite cell grid, merged footprint clearance, "
                + plan.unclaimedPlotCells + " vacant claimable cells, no Metro-created reserve lots");
    }

    private static SchematicPlotLayout.Request request(String key, String family,
                                                       ContextType context, SchematicType type,
                                                       int width, int height, int length, int order) {
        return new SchematicPlotLayout.Request(key, family, context, type,
                width, height, length, false, order);
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
