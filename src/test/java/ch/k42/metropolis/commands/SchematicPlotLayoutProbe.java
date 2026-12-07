package ch.k42.metropolis.commands;

import ch.k42.metropolis.grid.urbanGrid.enums.ContextType;
import ch.k42.metropolis.grid.urbanGrid.enums.SchematicType;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** Headless geometry and context-cluster acceptance probe for the PlotSquared workspace. */
public final class SchematicPlotLayoutProbe {
    public static void main(String[] args) {
        SchematicPlotLayout planner = new SchematicPlotLayout();
        List<SchematicPlotLayout.Request> requests = List.of(
                request("farm-large", "farm-variants", ContextType.FARM, SchematicType.BUILD, 96, 30, 64, 0),
                request("farm-large-east", "farm-variants", ContextType.FARM, SchematicType.BUILD, 96, 30, 64, 1),
                request("farm-large-south", "farm-variants", ContextType.FARM, SchematicType.BUILD, 64, 30, 96, 2),
                request("farm-other-family", "farm-other-family", ContextType.FARM, SchematicType.BUILD, 48, 24, 48, 3),
                request("residential-small", "res-variants", ContextType.RESIDENTIAL, SchematicType.BUILD, 32, 20, 32, 4),
                request("residential-tall", "res-variants", ContextType.RESIDENTIAL, SchematicType.BUILD, 32, 40, 48, 5),
                request("residential-other-family", "res-other-family", ContextType.RESIDENTIAL, SchematicType.BUILD, 48, 20, 48, 6),
                request("park", "park", ContextType.PARK, SchematicType.BUILD, 224, 30, 176, 7),
                request("filler-a", "filler-a", ContextType.RESIDENTIAL, SchematicType.FILLER, 32, 8, 32, 8),
                request("filler-b", "filler-b", ContextType.RESIDENTIAL, SchematicType.FILLER, 64, 8, 32, 9),
                request("road-a", "road", ContextType.STREET, SchematicType.ROAD, 32, 8, 16, 10),
                request("road-b", "road", ContextType.FOREST, SchematicType.ROAD, 32, 8, 16, 11),
                request("highway-a", "highway", ContextType.HIGHWAY, SchematicType.HIGHWAY, 80, 8, 16, 12),
                boat("boat-shore", "boats", 48, 20, 64, 13, "SHORE"),
                boat("boat-shore-rotated", "boats", 64, 20, 48, 14, "SHORE"),
                boat("boat-mid", "boats", 64, 20, 80, 15, "MID"),
                boat("boat-deep", "boats", 80, 20, 96, 16, "DEEP")
        );

        SchematicPlotLayout.Plan plan = planner.plan(requests);
        SchematicPlotLayout.Plan repeated = planner.plan(requests);
        require(plan.slots.size() == requests.size(), "every source schematic receives one allocation");
        require(plan.widthPlots > 0 && plan.depthPlots > 0, "finite area dimensions are positive");
        require(plan.unclaimedPlotCells > 0, "ordinary claimable cells remain available");
        require(plan.separatorPlotCells > 0, "all schematic and cluster gaps are represented as explicit separator chunks");
        require((long) plan.widthPlots * plan.depthPlots
                        == (long) plan.occupiedPlotCells + plan.separatorPlotCells + plan.unclaimedPlotCells,
                "every chunk is an asset cell, concrete separator, or ordinary claimable plot");
        require(plan.widthChunks() == plan.widthPlots && plan.depthChunks() == plan.depthPlots,
                "one PlotSquared cell maps to exactly one chunk");
        require(SchematicPlotLayout.PLOT_PERIOD_BLOCKS == 16
                        && SchematicPlotLayout.ROAD_WIDTH_BLOCKS == 0,
                "the PlotSquared native road cadence is disabled; roads are explicit separator cells");

        Map<String, List<SchematicPlotLayout.Slot>> clusters = new TreeMap<>();
        Set<String> allocatedKeys = new HashSet<>();
        for (int i = 0; i < plan.slots.size(); i++) {
            SchematicPlotLayout.Slot slot = plan.slots.get(i);
            SchematicPlotLayout.Slot same = repeated.slots.get(i);
            require(slot.request.stableKey.equals(same.request.stableKey)
                            && slot.plotX == same.plotX && slot.plotZ == same.plotZ
                            && slot.plotWidth == same.plotWidth && slot.plotLength == same.plotLength,
                    "repeated plans are byte-for-byte deterministic in asset placement");
            require(allocatedKeys.add(slot.request.stableKey), "each stable asset key is allocated once");
            require(slot.plotWidth == SchematicPlotLayout.requiredCells(slot.width)
                            && slot.plotLength == SchematicPlotLayout.requiredCells(slot.length),
                    "asset plot dimensions equal the exact chunk-rounded source footprint");
            require(slot.plotX >= 1 && slot.plotZ >= 1
                            && slot.plotX + slot.plotWidth - 1 <= plan.widthPlots
                            && slot.plotZ + slot.plotLength - 1 <= plan.depthPlots,
                    "every asset rectangle stays inside the finite P2 area");
            require(slot.plotWidth * 16 >= slot.width && slot.plotWidth * 16 < slot.width + 16,
                    "X footprint is the minimum whole-chunk envelope");
            require(slot.plotLength * 16 >= slot.length && slot.plotLength * 16 < slot.length + 16,
                    "Z footprint is the minimum whole-chunk envelope");
            clusters.computeIfAbsent(SchematicPlotLayout.groupingKey(slot.request), ignored -> new ArrayList<>())
                    .add(slot);
        }

        // No other context/type may be inserted into a context cluster's
        // rectangle, even when the unrelated asset would reduce packing waste.
        List<ClusterBounds> clusterBounds = new ArrayList<>();
        for (Map.Entry<String, List<SchematicPlotLayout.Slot>> entry : clusters.entrySet()) {
            int minX = entry.getValue().stream().mapToInt(slot -> slot.plotX - 1).min().orElseThrow();
            int minZ = entry.getValue().stream().mapToInt(slot -> slot.plotZ - 1).min().orElseThrow();
            int maxX = entry.getValue().stream().mapToInt(slot -> slot.plotX - 1 + slot.plotWidth).max().orElseThrow();
            int maxZ = entry.getValue().stream().mapToInt(slot -> slot.plotZ - 1 + slot.plotLength).max().orElseThrow();
            clusterBounds.add(new ClusterBounds(entry.getKey(), minX, minZ, maxX, maxZ));
            for (SchematicPlotLayout.Slot other : plan.slots) {
                if (SchematicPlotLayout.groupingKey(other.request).equals(entry.getKey())) continue;
                boolean intersects = other.plotX - 1 < maxX && other.plotX - 1 + other.plotWidth > minX
                        && other.plotZ - 1 < maxZ && other.plotZ - 1 + other.plotLength > minZ;
                require(!intersects, "unrelated context/type assets never interleave inside a cluster rectangle");
            }
        }
        for (int i = 0; i < clusterBounds.size(); i++) {
            for (int j = i + 1; j < clusterBounds.size(); j++) {
                ClusterBounds a = clusterBounds.get(i);
                ClusterBounds b = clusterBounds.get(j);
                boolean hasSeparator = a.maxX < b.minX || b.maxX < a.minX
                        || a.maxZ < b.minZ || b.maxZ < a.minZ;
                require(hasSeparator, "different context clusters remain distinct 2D neighborhoods");
            }
        }

        // CONFIG variants are an even tighter priority tier: each variant
        // family has its own padded rectangle inside the parent context cluster.
        // No different family may occupy its one-chunk-gutter-inclusive bounds.
        Map<String, List<SchematicPlotLayout.Slot>> families = new TreeMap<>();
        for (SchematicPlotLayout.Slot slot : plan.slots) {
            String family = familyKey(slot.request);
            families.computeIfAbsent(SchematicPlotLayout.groupingKey(slot.request) + "|" + family,
                    ignored -> new ArrayList<>()).add(slot);
        }
        for (Map.Entry<String, List<SchematicPlotLayout.Slot>> entry : families.entrySet()) {
            List<SchematicPlotLayout.Slot> familySlots = entry.getValue();
            int minX = familySlots.stream().mapToInt(slot -> slot.plotX - 1).min().orElseThrow();
            int minZ = familySlots.stream().mapToInt(slot -> slot.plotZ - 1).min().orElseThrow();
            int maxX = familySlots.stream().mapToInt(slot -> slot.plotX - 1 + slot.plotWidth + 1).max().orElseThrow();
            int maxZ = familySlots.stream().mapToInt(slot -> slot.plotZ - 1 + slot.plotLength + 1).max().orElseThrow();
            for (SchematicPlotLayout.Slot other : plan.slots) {
                String otherFamily = SchematicPlotLayout.groupingKey(other.request) + "|" + familyKey(other.request);
                if (otherFamily.equals(entry.getKey())) continue;
                boolean intersects = other.plotX - 1 < maxX && other.plotX - 1 + other.plotWidth > minX
                        && other.plotZ - 1 < maxZ && other.plotZ - 1 + other.plotLength > minZ;
                require(!intersects, "CONFIG variant micro-clusters cannot be interleaved with other families");
            }
        }
        require(families.values().stream().anyMatch(value -> value.size() == 3
                        && value.get(0).request.variantKey.equals("farm-variants")),
                "all authored farm rotations/mirrors sharing one CONFIG variant key form one micro-cluster");
        List<String> boatOrder = clusters.get("00:BOATS").stream()
                .map(slot -> slot.request.stableKey).toList();
        require(boatOrder.equals(List.of("boat-shore", "boat-shore-rotated", "boat-mid", "boat-deep")),
                "boats stay together, with SHORE variants before MID and DEEP families");
        require(families.entrySet().stream().anyMatch(entry -> entry.getKey().startsWith("00:BOATS|")
                        && entry.getValue().size() == 2),
                "variants of one boat depth tier form one contiguous micro-cluster");

        // Every pair of separate schematic footprints has at least one whole
        // 16x16 chunk between them in X or Z (including diagonal arrangements).
        for (int i = 0; i < plan.slots.size(); i++) {
            SchematicPlotLayout.Slot a = plan.slots.get(i);
            for (int j = i + 1; j < plan.slots.size(); j++) {
                SchematicPlotLayout.Slot b = plan.slots.get(j);
                boolean gapX = a.plotX - 1 + a.plotWidth < b.plotX - 1
                        || b.plotX - 1 + b.plotWidth < a.plotX - 1;
                boolean gapZ = a.plotZ - 1 + a.plotLength < b.plotZ - 1
                        || b.plotZ - 1 + b.plotLength < a.plotZ - 1;
                require(gapX || gapZ, "separate schematic footprints have at least one full chunk of clearance");
            }
        }

        Set<Long> separators = new HashSet<>();
        for (SchematicPlotLayout.Cell cell : plan.separatorCells) {
            require(cell.x() >= 0 && cell.z() >= 0
                            && cell.x() < plan.widthPlots && cell.z() < plan.depthPlots,
                    "separator chunks remain inside the finite P2 area");
            require(separators.add(key(cell.x(), cell.z())), "separator chunks are unique");
            for (SchematicPlotLayout.Slot slot : plan.slots) {
                boolean overlaps = cell.x() >= slot.plotX - 1 && cell.x() < slot.plotX - 1 + slot.plotWidth
                        && cell.z() >= slot.plotZ - 1 && cell.z() < slot.plotZ - 1 + slot.plotLength;
                require(!overlaps, "separator chunks cannot overlap source schematic footprints");
            }
        }

        // Every schematic edge and corner must have a full one-chunk concrete
        // collar. This catches exposed walls that previously faced claimable grass.
        for (SchematicPlotLayout.Slot slot : plan.slots) {
            for (int z = slot.plotZ - 2; z <= slot.plotZ + slot.plotLength - 1; z++) {
                for (int x = slot.plotX - 2; x <= slot.plotX + slot.plotWidth - 1; x++) {
                    boolean insideAsset = x >= slot.plotX - 1 && x < slot.plotX - 1 + slot.plotWidth
                            && z >= slot.plotZ - 1 && z < slot.plotZ - 1 + slot.plotLength;
                    if (insideAsset || x < 0 || z < 0 || x >= plan.widthPlots || z >= plan.depthPlots) continue;
                    require(separators.contains(key(x, z)),
                            "every schematic side and corner is surrounded by a concrete one-chunk plotfloor collar");
                }
            }
        }

        Set<Long> emptyPlotCells = new HashSet<>();
        for (SchematicPlotLayout.Cell cell : plan.unclaimedCells) {
            require(cell.x() > 0 && cell.z() > 0 && cell.x() < plan.widthPlots - 1
                            && cell.z() < plan.depthPlots - 1,
                    "every claimable grass plot has room for a complete perimeter inside the finite map");
            require(emptyPlotCells.add(key(cell.x(), cell.z())), "claimable plot cells are unique");
            require(!separators.contains(key(cell.x(), cell.z())),
                    "claimable grass plot cannot overlap concrete plotfloor");
            for (int dz = -1; dz <= 1; dz++) {
                for (int dx = -1; dx <= 1; dx++) {
                    if (dx == 0 && dz == 0) continue;
                    long neighbour = key(cell.x() + dx, cell.z() + dz);
                    require(separators.contains(neighbour),
                            "every empty grass plot has a complete eight-cell concrete plotfloor ring");
                    require(!emptyPlotCells.contains(neighbour),
                            "empty grass plots cannot touch directly; one full plotfloor chunk separates them");
                }
            }
        }
        for (SchematicPlotLayout.Slot slot : plan.slots) {
            for (int z = slot.plotZ - 2; z <= slot.plotZ + slot.plotLength - 1; z++) {
                for (int x = slot.plotX - 2; x <= slot.plotX + slot.plotWidth - 1; x++) {
                    boolean insideAsset = x >= slot.plotX - 1 && x < slot.plotX - 1 + slot.plotWidth
                            && z >= slot.plotZ - 1 && z < slot.plotZ - 1 + slot.plotLength;
                    if (insideAsset || x < 0 || z < 0 || x >= plan.widthPlots || z >= plan.depthPlots) continue;
                    require(separators.contains(key(x, z)),
                            "every schematic plot has a full one-chunk concrete perimeter on all sides and corners");
                }
            }
        }

        // This was the regression: 32 blocks must be a two-chunk footprint,
        // not a three-chunk PlotSquared merge caused by a hidden road interval.
        SchematicPlotLayout.Plan twoChunkPlan = planner.plan(List.of(
                request("two-chunk-wide", "one", ContextType.FARM, SchematicType.BUILD, 32, 8, 16, 0),
                request("two-chunk-deep", "two", ContextType.RESIDENTIAL, SchematicType.BUILD, 16, 8, 32, 1)));
        for (SchematicPlotLayout.Slot slot : twoChunkPlan.slots) {
            if (slot.width == 32) require(slot.plotWidth == 2, "32-block schematic width uses exactly two chunks");
            if (slot.length == 32) require(slot.plotLength == 2, "32-block schematic depth uses exactly two chunks");
        }
        require(SchematicPlotLayout.requiredCells(16) == 1
                        && SchematicPlotLayout.requiredCells(17) == 2
                        && SchematicPlotLayout.requiredCells(32) == 2
                        && SchematicPlotLayout.requiredCells(33) == 3,
                "16-block ceiling conversion has no hidden road chunk");

        SchematicPlotLayout.Plan oddSourcePlan = planner.plan(List.of(
                request("237x119-source", "odd-source", ContextType.FARM,
                        SchematicType.BUILD, 237, 8, 119, 0)));
        SchematicPlotLayout.Slot oddSource = oddSourcePlan.slots.get(0);
        require(oddSource.plotWidth == 15 && oddSource.plotLength == 8,
                "237x119 source uses its smallest containing 240x128 chunk envelope");

        List<SchematicPlotLayout.Request> boundaryRequests = new ArrayList<>();
        int[] dimensions = {16, 17, 31, 32, 33, 47, 48, 49, 64, 65, 80};
        for (int i = 0; i < dimensions.length; i++) {
            boundaryRequests.add(request("boundary-" + dimensions[i], "boundary-" + dimensions[i],
                    ContextType.FARM, SchematicType.BUILD, dimensions[i], 8, 16, i));
        }
        SchematicPlotLayout.Plan boundaryPlan = planner.plan(boundaryRequests);
        for (SchematicPlotLayout.Slot slot : boundaryPlan.slots) {
            require(slot.plotWidth == (slot.width + 15) / 16,
                    "dimension boundary " + slot.width + " gets exact chunk rounding");
        }

        require(SchematicPlotLayout.anchorOffset(16, true, false) == 0,
                "lower-side neighbor keeps the source flush to the low edge");
        require(SchematicPlotLayout.anchorOffset(16, false, true) == 16,
                "upper-side neighbor keeps the source flush to the high edge");
        require(SchematicPlotLayout.anchorOffset(3, false, false) == 0,
                "sub-chunk remainder remains chunk aligned");
        SchematicPlotLayout.Plan gutterAnchorPlan = planner.plan(List.of(
                request("odd-neighbor", "odd-family", ContextType.FARM, SchematicType.BUILD, 17, 8, 17, 0),
                request("south-neighbor", "other-family", ContextType.FARM, SchematicType.BUILD, 16, 8, 16, 1)));
        SchematicPlotLayout.Slot oddNeighbor = gutterAnchorPlan.slots.stream()
                .filter(slot -> slot.request.stableKey.equals("odd-neighbor")).findFirst().orElseThrow();
        SchematicPlotLayout.Slot southNeighbor = gutterAnchorPlan.slots.stream()
                .filter(slot -> slot.request.stableKey.equals("south-neighbor")).findFirst().orElseThrow();
        SchematicPlotLayout.NeighborSides oddSides =
                SchematicPlotLayout.neighborsAcrossGutters(oddNeighbor, gutterAnchorPlan.slots);
        require(oddSides.south() && southNeighbor.plotZ == oddNeighbor.plotZ + oddNeighbor.plotLength + 1,
                "a neighbor one cell beyond the asset envelope is recognized across its concrete gutter");
        require(SchematicPlotLayout.anchorOffset(15, oddSides.north(), oddSides.south()) == 15,
                "the source is shifted toward a south neighbor so its unused 15 blocks stay on the north side");
        boolean negativeRemainderRejected = false;
        try {
            SchematicPlotLayout.anchorOffset(-1, false, false);
        } catch (IllegalArgumentException expected) {
            negativeRemainderRejected = true;
        }
        require(negativeRemainderRejected, "negative fit remainder is rejected");

        System.out.println("PASS PlotWorld R79 bounded zero-road layout: exact chunk footprints, one-chunk concrete gutters, "
                + clusters.size() + " isolated 2D context/type clusters, " + plan.separatorPlotCells
                + " reserved uniform separator chunks, " + plan.unclaimedPlotCells + " claimable plots");
    }

    private static SchematicPlotLayout.Request request(String key, String family,
                                                       ContextType context, SchematicType type,
                                                       int width, int height, int length, int order) {
        return new SchematicPlotLayout.Request(key, family, context, type,
                width, height, length, false, order);
    }

    private static SchematicPlotLayout.Request boat(String key, String family,
                                                     int width, int height, int length,
                                                     int order, String depthTier) {
        return new SchematicPlotLayout.Request(key, family, ContextType.OCEAN, SchematicType.BUILD,
                width, height, length, false, order, depthTier);
    }

    private static String familyKey(SchematicPlotLayout.Request request) {
        String key = request.variantKey == null || request.variantKey.isBlank()
                ? "S:" + request.stableKey : "V:" + request.variantKey;
        return request.context == ContextType.OCEAN
                ? request.depthTier + ":" + key : key;
    }

    private static long key(int x, int z) {
        return ((long) x << 32) | (z & 0xffffffffL);
    }

    private record ClusterBounds(String key, int minX, int minZ, int maxX, int maxZ) { }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
