package ch.k42.metropolis.commands;

import ch.k42.metropolis.grid.urbanGrid.enums.ContextType;
import ch.k42.metropolis.grid.urbanGrid.enums.SchematicType;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Deterministic hierarchical 2D packing for the PlotSquared schematic workspace.
 *
 * A PlotSquared cell is exactly one 16x16 chunk (ROAD_WIDTH=0). Each authored
 * schematic receives only the chunk-rounded cells required by its source
 * dimensions. One-cell concrete gutters separate separate schematics. CONFIG
 * variants are packed together as indivisible micro-clusters; those family
 * rectangles are packed into indivisible context/type clusters; and only then
 * are the context clusters packed into the overall workspace. Physical fit is
 * optimized inside each tier but cannot break a higher-priority grouping.
 */
public final class SchematicPlotLayout {
    public static final int PLOT_WIDTH_BLOCKS = 16;
    public static final int ROAD_WIDTH_BLOCKS = 0;
    public static final int PLOT_PERIOD_BLOCKS = 16;
    private static final int MAX_GRID_CELLS = 250_000;
    private static final double OUTER_UTILIZATION = 0.70d;
    private static final double CONTEXT_UTILIZATION = 0.84d;
    private static final double VARIANT_UTILIZATION = 0.92d;

    public Plan plan(List<Request> input) {
        if (input == null || input.isEmpty()) {
            throw new IllegalArgumentException("A PlotSquared plotworld needs at least one schematic asset");
        }

        List<Request> requests = input.stream().filter(request -> !request.unclaimed)
                .sorted(Comparator.comparing(SchematicPlotLayout::groupingKey)
                        .thenComparingInt(SchematicPlotLayout::withinGroupOrder)
                        .thenComparing(Comparator.comparingLong(Request::area).reversed())
                        .thenComparing(Comparator.comparingInt(Request::longestSide).reversed())
                        .thenComparing(SchematicPlotLayout::variantFamilyKey)
                        .thenComparingInt(request -> request.catalogueOrder)
                        .thenComparing(request -> safe(request.stableKey)))
                .toList();
        if (requests.isEmpty()) {
            throw new IllegalArgumentException("No source schematics were supplied for the PlotSquared plotworld");
        }

        Set<String> keys = new HashSet<>();
        for (Request request : requests) {
            if (!keys.add(request.stableKey)) {
                throw new IllegalArgumentException("Duplicate schematic key in plotworld plan: " + request.stableKey);
            }
        }

        Map<String, List<Request>> grouped = new TreeMap<>();
        for (Request request : requests) {
            grouped.computeIfAbsent(groupingKey(request), ignored -> new ArrayList<>()).add(request);
        }

        List<Cluster> clusters = new ArrayList<>(grouped.size());
        for (Map.Entry<String, List<Request>> entry : grouped.entrySet()) {
            clusters.add(packCluster(entry.getKey(), entry.getValue()));
        }

        List<RectItem> clusterRectangles = new ArrayList<>(clusters.size());
        for (Cluster cluster : clusters) {
            // Each cluster's bounds already include the one-cell east/south
            // gutters carried from its source schematic rectangles. Do not add
            // another border here: that would create a two-cell gap between
            // context clusters instead of the required single concrete chunk.
            clusterRectangles.add(new RectItem(cluster.key, cluster.width, cluster.depth, cluster));
        }
        clusterRectangles.sort(Comparator.comparingLong(RectItem::area).reversed()
                .thenComparing(Comparator.comparingInt(RectItem::longestSide).reversed())
                .thenComparing(item -> item.key));

        PackResult outer = packWithClaimAllowance(clusterRectangles, OUTER_UTILIZATION);
        int width = Math.addExact(outer.width, 2);
        int depth = Math.addExact(outer.depth, 2);

        List<Slot> slots = new ArrayList<>(requests.size());
        Set<Long> assetCells = new HashSet<>();
        Set<Long> separatorCells = new LinkedHashSet<>();
        int usedCells = 0;

        for (RectPlacement groupPlacement : outer.placements) {
            Cluster cluster = (Cluster) groupPlacement.item.payload;
            int groupX = Math.addExact(groupPlacement.x, 1);
            int groupZ = Math.addExact(groupPlacement.z, 1);

            // The complete cluster rectangle is one spatial neighborhood.
            // Any cell not occupied by one of its schematic rectangles is
            // a server-reserved, uniform concrete separator, never a claim.
            Set<Long> thisClusterAssets = new HashSet<>();
            for (AssetPlacement asset : cluster.assets) {
                int assetX = groupX + asset.x;
                int assetZ = groupZ + asset.z;
                Request request = asset.request;
                Slot slot = new Slot(request, assetX + 1, assetZ + 1,
                        asset.width, asset.depth);
                slots.add(slot);
                usedCells = Math.addExact(usedCells, Math.multiplyExact(asset.width, asset.depth));
                for (int z = assetZ; z < assetZ + asset.depth; z++) {
                    for (int x = assetX; x < assetX + asset.width; x++) {
                        long key = cellKey(x, z);
                        if (!thisClusterAssets.add(key) || !assetCells.add(key)) {
                            throw new IllegalStateException("Overlapping schematic cluster allocation at " + x + ";" + z);
                        }
                    }
                }
            }

            for (int z = groupZ; z < groupZ + cluster.depth; z++) {
                for (int x = groupX; x < groupX + cluster.width; x++) {
                    long key = cellKey(x, z);
                    if (!thisClusterAssets.contains(key)) separatorCells.add(key);
                }
            }
        }

        // A one-chunk concrete outer margin keeps every plot perimeter inside
        // the finite PlotSquared area so cutout markers and server boundaries
        // never require generating chunks beyond the world border.
        for (int z = 0; z < depth; z++) {
            separatorCells.add(cellKey(0, z));
            separatorCells.add(cellKey(width - 1, z));
        }
        for (int x = 0; x < width; x++) {
            separatorCells.add(cellKey(x, 0));
            separatorCells.add(cellKey(x, depth - 1));
        }

        // A full 8-neighbour ring of plotfloor chunks surrounds every
        // schematic footprint. Multi-chunk schematic interiors stay merged;
        // only the outside of the complete footprint is wrapped.
        Set<Long> schematicBufferCells = new LinkedHashSet<>();
        for (long assetKey : assetCells) {
            int assetX = (int) (assetKey >> 32);
            int assetZ = (int) assetKey;
            for (int dz = -1; dz <= 1; dz++) {
                for (int dx = -1; dx <= 1; dx++) {
                    if (dx == 0 && dz == 0) continue;
                    long neighbour = cellKey(assetX + dx, assetZ + dz);
                    if (!assetCells.contains(neighbour)) schematicBufferCells.add(neighbour);
                }
            }
        }
        separatorCells.addAll(schematicBufferCells);

        // Fill the remaining workspace with individually claimable 16x16
        // grass plots. Claim plots occupy a deterministic every-other-cell
        // lattice (one complete plotfloor chunk between them). A candidate
        // touching a schematic reservation is skipped; its neighbours remain
        // concrete instead. This turns every spare region into a bounded map
        // rather than one contiguous unbounded grass field.
        Set<Long> unclaimedCells = new LinkedHashSet<>();
        for (int z = 1; z < depth - 1; z += 2) {
            for (int x = 1; x < width - 1; x += 2) {
                long key = cellKey(x, z);
                if (assetCells.contains(key) || separatorCells.contains(key)) continue;
                boolean touchesAsset = false;
                for (int dz = -1; dz <= 1 && !touchesAsset; dz++) {
                    for (int dx = -1; dx <= 1; dx++) {
                        if (dx == 0 && dz == 0) continue;
                        if (assetCells.contains(cellKey(x + dx, z + dz))) {
                            touchesAsset = true;
                            break;
                        }
                    }
                }
                if (!touchesAsset) unclaimedCells.add(key);
            }
        }
        if (unclaimedCells.isEmpty()) {
            throw new IllegalArgumentException("The finite PlotSquared layout has no isolated empty claim plot.");
        }

        // Each empty grass plot receives the same full eight-cell plotfloor
        // collar as a schematic. The collar may be shared by neighbouring
        // empty plots; no claimable plot may border another plot directly.
        for (long plotKey : unclaimedCells) {
            int plotX = (int) (plotKey >> 32);
            int plotZ = (int) plotKey;
            for (int dz = -1; dz <= 1; dz++) {
                for (int dx = -1; dx <= 1; dx++) {
                    if (dx == 0 && dz == 0) continue;
                    long neighbour = cellKey(plotX + dx, plotZ + dz);
                    if (assetCells.contains(neighbour) || unclaimedCells.contains(neighbour)) {
                        throw new IllegalStateException("An empty plot does not have a complete plotfloor buffer at "
                                + plotX + ";" + plotZ);
                    }
                    separatorCells.add(neighbour);
                }
            }
        }

        // Every remaining cell in the finite map is plotfloor, never an
        // accidental grass extension. This includes all edges of the map.
        for (int z = 0; z < depth; z++) {
            for (int x = 0; x < width; x++) {
                long key = cellKey(x, z);
                if (!assetCells.contains(key) && !unclaimedCells.contains(key)) separatorCells.add(key);
            }
        }

        for (long key : assetCells) {
            if (separatorCells.contains(key)) {
                throw new IllegalStateException("A concrete separator overlaps a schematic cell");
            }
        }
        for (long key : unclaimedCells) {
            if (separatorCells.contains(key)) {
                throw new IllegalStateException("A claimable plot overlaps a concrete separator");
            }
        }

        slots.sort(Comparator.comparing((Slot slot) -> groupingKey(slot.request))
                .thenComparingInt(slot -> withinGroupOrder(slot.request))
                .thenComparing(slot -> safe(slot.request.stableKey)));

        long totalGridCells = Math.multiplyExact((long) width, depth);
        long occupied = Math.addExact(Math.addExact(usedCells, separatorCells.size()), unclaimedCells.size());
        if (totalGridCells > MAX_GRID_CELLS || occupied != totalGridCells) {
            throw new IllegalArgumentException("The PlotSquared layout must classify every cell as schematic, "
                    + "claimable grass, or concrete plotfloor (classified=" + occupied
                    + ", total=" + totalGridCells + ").");
        }

        List<Cell> separators = separatorCells.stream()
                .map(key -> new Cell((int) (key >> 32), (int) (long) key))
                .sorted(Comparator.comparingInt(Cell::z).thenComparingInt(Cell::x))
                .toList();

        int minChunkX = 0;
        int minChunkZ = 0;
        int maxChunkX = width - 1;
        int maxChunkZ = depth - 1;
        List<Cell> emptyPlots = unclaimedCells.stream()
                .map(key -> new Cell((int) (key >> 32), (int) (long) key))
                .sorted(Comparator.comparingInt(Cell::z).thenComparingInt(Cell::x))
                .toList();
        return new Plan(slots, separators, emptyPlots, width, depth, usedCells,
                emptyPlots.size(), minChunkX, maxChunkX, minChunkZ, maxChunkZ);
    }

    private static Cluster packCluster(String key, List<Request> requests) {
        // First pack each CONFIG variant family as an indivisible micro-cluster.
        // Depth-tier ordering keeps SHORE, MID and DEEP boat families in a
        // deterministic sequence inside the larger BOATS cluster.
        Map<String, List<Request>> familyRequests = new LinkedHashMap<>();
        List<Request> familyOrdered = requests.stream()
                .sorted(Comparator.comparingInt(SchematicPlotLayout::withinGroupOrder)
                        .thenComparing(SchematicPlotLayout::variantFamilyKey)
                        .thenComparingInt(request -> request.catalogueOrder)
                        .thenComparing(request -> safe(request.stableKey)))
                .toList();
        for (Request request : familyOrdered) {
            String familyKey = withinGroupOrder(request) + ":" + variantFamilyKey(request);
            familyRequests.computeIfAbsent(familyKey, ignored -> new ArrayList<>()).add(request);
        }

        List<RectItem> familyItems = new ArrayList<>(familyRequests.size());
        for (Map.Entry<String, List<Request>> entry : familyRequests.entrySet()) {
            List<RectItem> assetItems = new ArrayList<>(entry.getValue().size());
            for (Request request : entry.getValue().stream()
                    .sorted(Comparator.comparingLong(Request::area).reversed()
                            .thenComparing(Comparator.comparingInt(Request::longestSide).reversed())
                            .thenComparingInt(value -> value.catalogueOrder)
                            .thenComparing(value -> safe(value.stableKey)))
                    .toList()) {
                int width = requiredCells(request.width);
                int depth = requiredCells(request.length);
                // Every source gets a one-chunk east/south gutter. That gutter
                // travels with the family rectangle, so variants cannot be
                // split apart by unrelated assets during later packing.
                assetItems.add(new RectItem(request.stableKey,
                        Math.addExact(width, 1), Math.addExact(depth, 1),
                        new AssetSpec(request, width, depth)));
            }

            // Variant members are the highest-priority packing unit. Give
            // their own micro-cluster the tightest target utilization so the
            // family is not spread out merely to create spare claim space.
            PackResult assetPack = packWithClaimAllowance(assetItems, VARIANT_UTILIZATION);
            List<AssetPlacement> assets = new ArrayList<>(assetItems.size());
            int familyWidth = 0;
            int familyDepth = 0;
            for (RectPlacement placement : assetPack.placements) {
                AssetSpec spec = (AssetSpec) placement.item.payload;
                assets.add(new AssetPlacement(spec.request, placement.x, placement.z,
                        spec.width, spec.depth));
                familyWidth = Math.max(familyWidth,
                        Math.addExact(placement.x, placement.item.width));
                familyDepth = Math.max(familyDepth,
                        Math.addExact(placement.z, placement.item.depth));
            }
            // familyWidth/familyDepth already include each source rectangle's
            // one-chunk east/south gutter. Carry that padding with the family;
            // adding another cell here would double the inter-family gap.
            Family family = new Family(entry.getKey(), familyWidth, familyDepth, assets);
            familyItems.add(new RectItem(entry.getKey(), familyWidth, familyDepth, family));
        }

        // Next pack the variant-family rectangles into one compact 2D context
        // cluster. Empty cells inside this bounding rectangle become concrete
        // separator chunks; another context is never allowed to occupy them.
        familyItems.sort(Comparator.comparingLong(RectItem::area).reversed()
                .thenComparing(Comparator.comparingInt(RectItem::longestSide).reversed())
                .thenComparing(item -> item.key));
        PackResult familyPack = packWithClaimAllowance(familyItems, CONTEXT_UTILIZATION);
        List<AssetPlacement> assets = new ArrayList<>(requests.size());
        int clusterWidth = 0;
        int clusterDepth = 0;
        for (RectPlacement placement : familyPack.placements) {
            Family family = (Family) placement.item.payload;
            clusterWidth = Math.max(clusterWidth,
                    Math.addExact(placement.x, placement.item.width));
            clusterDepth = Math.max(clusterDepth,
                    Math.addExact(placement.z, placement.item.depth));
            for (AssetPlacement asset : family.assets) {
                assets.add(new AssetPlacement(asset.request,
                        Math.addExact(placement.x, asset.x),
                        Math.addExact(placement.z, asset.z),
                        asset.width, asset.depth));
            }
        }
        return new Cluster(key, clusterWidth, clusterDepth, assets);
    }

    private static PackResult packWithClaimAllowance(List<RectItem> items) {
        return packWithClaimAllowance(items, OUTER_UTILIZATION);
    }

    private static PackResult packWithClaimAllowance(List<RectItem> items, double targetUtilization) {
        if (!(targetUtilization > 0.0d && targetUtilization <= 1.0d)) {
            throw new IllegalArgumentException("Packing utilization must be in (0, 1].");
        }
        long totalArea = 0L;
        int largestWidth = 1;
        int largestDepth = 1;
        for (RectItem item : items) {
            totalArea = Math.addExact(totalArea, item.area());
            largestWidth = Math.max(largestWidth, item.width);
            largestDepth = Math.max(largestDepth, item.depth);
        }

        int width = Math.max(largestWidth,
                Math.max(1, (int) Math.ceil(Math.sqrt(totalArea / targetUtilization))));
        long reserveDepth = Math.max(largestDepth,
                (long) Math.ceil((totalArea + 1L) / (width * targetUtilization)));
        long depth = Math.max((long) largestDepth + 1L, reserveDepth + largestDepth);

        while ((long) width * depth <= MAX_GRID_CELLS) {
            List<RectPlacement> placements = packRectangles(items, width, Math.toIntExact(depth));
            if (placements != null) {
                int packedDepth = 0;
                for (RectPlacement placement : placements) {
                    packedDepth = Math.max(packedDepth,
                            Math.addExact(placement.z, placement.item.depth));
                }
                int finalDepth = Math.max(packedDepth, Math.toIntExact(reserveDepth));
                if ((long) width * finalDepth <= MAX_GRID_CELLS) {
                    return new PackResult(width, finalDepth, placements);
                }
            }
            // Widen as well as deepen on retry. A fixed-width greedy guillotine
            // pass must not permanently reject a valid rectangle arrangement.
            width = Math.addExact(width, Math.max(1, width / 8));
            depth = Math.max(depth + largestDepth, reserveDepth + largestDepth);
        }
        throw new IllegalArgumentException("Could not pack the schematic clusters into the supported PlotSquared area");
    }

    private static List<RectPlacement> packRectangles(List<RectItem> items, int width, int depth) {
        List<FreeRect> free = new ArrayList<>();
        free.add(new FreeRect(0, 0, width, depth));
        List<RectPlacement> placed = new ArrayList<>(items.size());

        for (RectItem item : items) {
            Candidate best = null;
            for (FreeRect rectangle : free) {
                if (item.width > rectangle.width || item.depth > rectangle.depth) continue;
                int remainingX = rectangle.width - item.width;
                int remainingZ = rectangle.depth - item.depth;
                int shortSide = Math.min(remainingX, remainingZ);
                long freeArea = (long) rectangle.width * rectangle.depth;
                long waste = freeArea - item.area();
                Candidate candidate = new Candidate(rectangle, shortSide, waste);
                if (best == null || candidate.compareTo(best) < 0) best = candidate;
            }
            if (best == null) return null;
            RectPlacement allocation = new RectPlacement(item, best.rectangle.x, best.rectangle.z);
            splitFreeRectangle(free, best.rectangle, item.width, item.depth);
            placed.add(allocation);
        }
        return placed;
    }

    private static void splitFreeRectangle(List<FreeRect> free, FreeRect source,
                                           int usedWidth, int usedDepth) {
        free.remove(source);
        int remainingX = source.width - usedWidth;
        int remainingZ = source.depth - usedDepth;
        if (remainingX < 0 || remainingZ < 0) {
            throw new IllegalStateException("Packer selected a rectangle that cannot contain its item");
        }

        long splitAFirst = (long) remainingX * source.depth;
        long splitASecond = (long) usedWidth * remainingZ;
        long splitBFirst = (long) remainingX * usedDepth;
        long splitBSecond = (long) source.width * remainingZ;
        long imbalanceA = Math.abs(splitAFirst - splitASecond);
        long imbalanceB = Math.abs(splitBFirst - splitBSecond);

        if (imbalanceA <= imbalanceB) {
            if (remainingX > 0) free.add(new FreeRect(source.x + usedWidth,
                    source.z, remainingX, source.depth));
            if (remainingZ > 0) free.add(new FreeRect(source.x,
                    source.z + usedDepth, usedWidth, remainingZ));
        } else {
            if (remainingX > 0) free.add(new FreeRect(source.x + usedWidth,
                    source.z, remainingX, usedDepth));
            if (remainingZ > 0) free.add(new FreeRect(source.x,
                    source.z + usedDepth, source.width, remainingZ));
        }
    }

    static int requiredCells(int dimension) {
        if (dimension < 1) throw new IllegalArgumentException("Schematic dimensions must be positive");
        return Math.toIntExact(((long) dimension + PLOT_WIDTH_BLOCKS - 1L) / PLOT_WIDTH_BLOCKS);
    }

    /** Keep any sub-chunk fit remainder aligned to a chunk boundary. */
    static int anchorOffset(int freeBlocks, boolean lowerNeighbor, boolean upperNeighbor) {
        if (freeBlocks < 0) {
            throw new IllegalArgumentException("PlotSquared schematic remainder must be non-negative");
        }
        if (lowerNeighbor) return 0;
        if (upperNeighbor) return freeBlocks;
        int centered = Math.floorDiv(freeBlocks, 2);
        return centered - Math.floorMod(centered, 16);
    }

    /** Locate schematic neighbors across the explicit one-cell separator gutter. */
    static NeighborSides neighborsAcrossGutters(Slot slot, List<Slot> allSlots) {
        boolean west = false;
        boolean east = false;
        boolean north = false;
        boolean south = false;
        for (Slot other : allSlots) {
            if (other == slot) continue;
            boolean overlapX = slot.plotX < other.plotX + other.plotWidth
                    && slot.plotX + slot.plotWidth > other.plotX;
            boolean overlapZ = slot.plotZ < other.plotZ + other.plotLength
                    && slot.plotZ + slot.plotLength > other.plotZ;
            if (overlapZ) {
                west |= other.plotX + other.plotWidth + 1 == slot.plotX;
                east |= slot.plotX + slot.plotWidth + 1 == other.plotX;
            }
            if (overlapX) {
                north |= other.plotZ + other.plotLength + 1 == slot.plotZ;
                south |= slot.plotZ + slot.plotLength + 1 == other.plotZ;
            }
        }
        return new NeighborSides(west, east, north, south);
    }

    record NeighborSides(boolean west, boolean east, boolean north, boolean south) { }

    /** True only for ocean BUILD schematics whose complete reserved footprint is generated as water. */
    static boolean isWaterSlot(Request request) {
        return request != null
                && request.context == ContextType.OCEAN
                && request.schematicType == SchematicType.BUILD;
    }

    static String groupingKey(Request request) {
        if (request.schematicType == SchematicType.BUILD && request.context == ContextType.OCEAN) {
            return "00:BOATS";
        }
        if (request.schematicType == SchematicType.BUILD) {
            return "10:BUILD:" + contextName(request.context);
        }
        if (request.schematicType == SchematicType.FILLER) {
            return "20:FILLER:" + contextName(request.context);
        }
        if (request.schematicType == SchematicType.ROAD) return "30:ROAD";
        if (request.schematicType == SchematicType.HIGHWAY) return "40:HIGHWAY";
        return "50:" + (request.schematicType == null ? "UNDEFINED" : request.schematicType.name());
    }

    private static String contextName(ContextType context) {
        return context == null ? "UNDEFINED" : context.name();
    }

    private static int withinGroupOrder(Request request) {
        if (request.schematicType == SchematicType.BUILD && request.context == ContextType.OCEAN) {
            ch.k42.metropolis.grid.urbanGrid.ocean.OceanDepthTier tier =
                    ch.k42.metropolis.grid.urbanGrid.ocean.OceanDepthTier.getByString(request.depthTier);
            if (tier == null) return 3;
            return switch (tier) {
                case SHORE -> 0;
                case MID -> 1;
                case DEEP -> 2;
            };
        }
        return 0;
    }

    private static String variantFamilyKey(Request request) {
        return request.variantKey == null || request.variantKey.isBlank()
                ? "S:" + safe(request.stableKey) : "V:" + request.variantKey;
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private static long cellKey(int x, int z) {
        return ((long) x << 32) | (z & 0xffffffffL);
    }

    private record RectItem(String key, int width, int depth, Object payload) {
        long area() { return (long) width * depth; }
        int longestSide() { return Math.max(width, depth); }
    }
    private record AssetSpec(Request request, int width, int depth) { }
    private record AssetPlacement(Request request, int x, int z, int width, int depth) { }
    private record Family(String key, int width, int depth, List<AssetPlacement> assets) { }
    private record Cluster(String key, int width, int depth, List<AssetPlacement> assets) { }
    private record RectPlacement(RectItem item, int x, int z) { }
    private record FreeRect(int x, int z, int width, int depth) { }
    private record PackResult(int width, int depth, List<RectPlacement> placements) { }

    private record Candidate(FreeRect rectangle, int shortSide, long areaWaste)
            implements Comparable<Candidate> {
        @Override
        public int compareTo(Candidate other) {
            int compare = Integer.compare(shortSide, other.shortSide);
            if (compare != 0) return compare;
            compare = Long.compare(areaWaste, other.areaWaste);
            if (compare != 0) return compare;
            compare = Integer.compare(rectangle.z, other.rectangle.z);
            if (compare != 0) return compare;
            return Integer.compare(rectangle.x, other.rectangle.x);
        }
    }

    public record Cell(int x, int z) { }

    public static final class Request {
        public final String stableKey;
        public final String variantKey;
        public final ContextType context;
        public final SchematicType schematicType;
        public final int catalogueOrder;
        public final String depthTier;
        public final int width;
        public final int height;
        public final int length;
        public final boolean unclaimed;

        public Request(String stableKey, String variantKey, ContextType context,
                       int width, int height, int length, boolean unclaimed) {
            this(stableKey, variantKey, context, SchematicType.BUILD,
                    width, height, length, unclaimed, 0, null);
        }

        public Request(String stableKey, String variantKey, ContextType context,
                       SchematicType schematicType, int width, int height, int length,
                       boolean unclaimed, int catalogueOrder) {
            this(stableKey, variantKey, context, schematicType, width, height, length,
                    unclaimed, catalogueOrder, null);
        }

        public Request(String stableKey, String variantKey, ContextType context,
                       SchematicType schematicType, int width, int height, int length,
                       boolean unclaimed, int catalogueOrder, String depthTier) {
            if (stableKey == null || stableKey.isBlank()) throw new IllegalArgumentException("A stable asset key is required");
            if (width < 1 || height < 1 || length < 1) throw new IllegalArgumentException("Schematic dimensions must be positive");
            this.stableKey = stableKey;
            this.variantKey = variantKey;
            this.context = context;
            this.schematicType = schematicType;
            this.catalogueOrder = catalogueOrder;
            this.depthTier = depthTier;
            this.width = width;
            this.height = height;
            this.length = length;
            this.unclaimed = unclaimed;
        }

        long area() { return (long) width * length; }
        int longestSide() { return Math.max(width, length); }
    }

    public static final class Plan {
        public final List<Slot> slots;
        public final List<Cell> separatorCells;
        public final List<Cell> unclaimedCells;
        public final int widthPlots;
        public final int depthPlots;
        public final int occupiedPlotCells;
        public final int separatorPlotCells;
        public final int unclaimedPlotCells;
        public final int minChunkX;
        public final int maxChunkX;
        public final int minChunkZ;
        public final int maxChunkZ;

        private Plan(List<Slot> slots, List<Cell> separatorCells, List<Cell> unclaimedCells,
                     int widthPlots, int depthPlots, int occupiedPlotCells, int unclaimedPlotCells,
                     int minChunkX, int maxChunkX, int minChunkZ, int maxChunkZ) {
            this.slots = List.copyOf(slots);
            this.separatorCells = List.copyOf(separatorCells);
            this.unclaimedCells = List.copyOf(unclaimedCells);
            this.widthPlots = widthPlots;
            this.depthPlots = depthPlots;
            this.occupiedPlotCells = occupiedPlotCells;
            this.separatorPlotCells = separatorCells.size();
            this.unclaimedPlotCells = unclaimedPlotCells;
            this.minChunkX = minChunkX;
            this.maxChunkX = maxChunkX;
            this.minChunkZ = minChunkZ;
            this.maxChunkZ = maxChunkZ;
        }

        public int widthChunks() { return Math.addExact(Math.subtractExact(maxChunkX, minChunkX), 1); }
        public int depthChunks() { return Math.addExact(Math.subtractExact(maxChunkZ, minChunkZ), 1); }
    }

    public static final class Slot {
        public final Request request;
        public final boolean unclaimed = false;
        public final int plotX;
        public final int plotZ;
        public final int plotWidth;
        public final int plotLength;
        public int x;
        public int z;
        public final int width;
        public final int height;
        public final int length;
        public int plotMinX;
        public int plotMinZ;
        public int plotWidthBlocks;
        public int plotLengthBlocks;

        private Slot(Request request, int plotX, int plotZ, int plotWidth, int plotLength) {
            this.request = request;
            this.plotX = plotX;
            this.plotZ = plotZ;
            this.plotWidth = plotWidth;
            this.plotLength = plotLength;
            this.width = request.width;
            this.height = request.height;
            this.length = request.length;
        }
    }
}
