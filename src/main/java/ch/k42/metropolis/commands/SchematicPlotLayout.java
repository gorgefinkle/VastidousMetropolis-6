package ch.k42.metropolis.commands;

import ch.k42.metropolis.grid.urbanGrid.enums.ContextType;
import ch.k42.metropolis.grid.urbanGrid.enums.SchematicType;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Deterministic two-dimensional MaxRects packing in PlotSquared base-cell
 * coordinates. Every schematic keeps its exact chunk-multiple dimensions;
 * its reserved P2 rectangle adds only the one 16-block floor margin on each
 * side needed to separate it from neighbouring assets.
 */
public final class SchematicPlotLayout {
    public static final int PLOT_WIDTH_BLOCKS = 16;
    public static final int ROAD_WIDTH_BLOCKS = 16;
    public static final int PLOT_PERIOD_BLOCKS = PLOT_WIDTH_BLOCKS + ROAD_WIDTH_BLOCKS;
    public static final int FLOOR_MARGIN_BLOCKS = 16;

    public Plan plan(List<Request> input) {
        if (input == null || input.isEmpty()) {
            throw new IllegalArgumentException("A PlotSquared plotworld needs at least one schematic asset");
        }
        List<Request> requests = input.stream().filter(request -> !request.unclaimed)
                .sorted(Comparator.comparingLong(Request::area).reversed()
                        .thenComparing(Comparator.comparingInt(Request::longestSide).reversed())
                        .thenComparingInt(SchematicPlotLayout::typeOrder)
                        .thenComparingInt(SchematicPlotLayout::boatDepthOrder)
                        .thenComparingInt(SchematicPlotLayout::groupContextOrder)
                        .thenComparing(SchematicPlotLayout::variantFamilyKey)
                        .thenComparingInt(r -> r.catalogueOrder)
                        .thenComparing(r -> safe(r.stableKey)))
                .toList();
        if (requests.isEmpty()) {
            throw new IllegalArgumentException("No source schematics were supplied for the PlotSquared plotworld");
        }

        List<int[]> sizes = new ArrayList<>(requests.size());
        long totalCells = 0L;
        int largestWidth = 1;
        int largestDepth = 1;
        Set<String> keys = new HashSet<>();
        for (Request request : requests) {
            if (!keys.add(request.stableKey)) {
                throw new IllegalArgumentException("Duplicate schematic key in plotworld plan: " + request.stableKey);
            }
            int cellsX = requiredCells(request.width);
            int cellsZ = requiredCells(request.length);
            sizes.add(new int[]{cellsX, cellsZ});
            totalCells = Math.addExact(totalCells, Math.multiplyExact((long) cellsX, cellsZ));
            largestWidth = Math.max(largestWidth, cellsX);
            largestDepth = Math.max(largestDepth, cellsZ);
        }

        // A near-square finite footprint keeps spare cells useful as normal
        // PlotSquared claims. The height used by the packer is only a search
        // bound; the final area is trimmed to the actual packed extent plus
        // the claimable-cell allowance.
        int width = Math.max(largestWidth,
                Math.max(1, (int) Math.ceil(Math.sqrt(totalCells / 0.70d))));
        long reserveDepth = Math.max(largestDepth,
                (long) Math.ceil((totalCells + 1L) / (width * 0.70d)));
        long searchDepth = Math.max((long) largestDepth + 1L, reserveDepth + largestDepth);
        if (searchDepth > 250_000L) {
            throw new IllegalArgumentException("The planned PlotSquared area is too large to pack safely");
        }

        List<Placement> placements = null;
        while (searchDepth <= 250_000L) {
            placements = pack(requests, sizes, width, Math.toIntExact(searchDepth));
            if (placements != null) break;
            searchDepth = Math.min(250_001L, searchDepth * 2L);
        }
        if (placements == null) {
            throw new IllegalArgumentException("Could not pack the schematic rectangles into the supported PlotSquared area");
        }

        int usedCells = 0;
        int packedDepth = 0;
        List<Slot> slots = new ArrayList<>(placements.size());
        for (Placement placement : placements) {
            Request request = placement.request;
            usedCells = Math.addExact(usedCells, Math.multiplyExact(placement.width, placement.depth));
            packedDepth = Math.max(packedDepth, Math.addExact(placement.z, placement.depth));
            slots.add(new Slot(request, placement.x + 1, placement.z + 1,
                    placement.width, placement.depth));
        }

        int depth = Math.max(packedDepth, Math.toIntExact(reserveDepth));
        long totalGridCells = Math.multiplyExact((long) width, depth);
        if (totalGridCells <= usedCells) {
            depth = Math.addExact(depth, 1);
            totalGridCells = Math.multiplyExact((long) width, depth);
        }
        if (totalGridCells > 250_000L) {
            throw new IllegalArgumentException("The planned PlotSquared area is too large (" + totalGridCells + " base plot cells)");
        }

        int minChunkX = Math.floorDiv(-1, 16);
        int maxChunkX = Math.floorDiv(Math.multiplyExact(width, PLOT_PERIOD_BLOCKS) - PLOT_WIDTH_BLOCKS, 16);
        int minChunkZ = Math.floorDiv(-1, 16);
        int maxChunkZ = Math.floorDiv(Math.multiplyExact(depth, PLOT_PERIOD_BLOCKS) - PLOT_WIDTH_BLOCKS, 16);
        return new Plan(slots, width, depth, usedCells, Math.toIntExact(totalGridCells - usedCells),
                minChunkX, maxChunkX, minChunkZ, maxChunkZ);
    }

    private static List<Placement> pack(List<Request> requests, List<int[]> sizes,
                                        int width, int depth) {
        List<FreeRect> free = new ArrayList<>();
        free.add(new FreeRect(0, 0, width, depth));
        List<Placement> placed = new ArrayList<>(requests.size());

        for (int i = 0; i < requests.size(); i++) {
            Request request = requests.get(i);
            int cellsX = sizes.get(i)[0];
            int cellsZ = sizes.get(i)[1];
            Candidate best = null;
            for (FreeRect rectangle : free) {
                if (cellsX > rectangle.width || cellsZ > rectangle.depth) continue;
                int remainingX = rectangle.width - cellsX;
                int remainingZ = rectangle.depth - cellsZ;
                int shortSide = Math.min(remainingX, remainingZ);
                long freeArea = (long) rectangle.width * rectangle.depth;
                long waste = freeArea - (long) cellsX * cellsZ;
                int affinity = adjacencyPenalty(request, rectangle.x, rectangle.z,
                        cellsX, cellsZ, placed);
                Candidate candidate = new Candidate(rectangle, shortSide, waste, affinity);
                if (best == null || candidate.compareTo(best) < 0) best = candidate;
            }
            if (best == null) return null;

            Placement allocation = new Placement(request, best.rectangle.x, best.rectangle.z,
                    cellsX, cellsZ);
            splitFreeRectangles(free, allocation);
            pruneFreeRectangles(free);
            placed.add(allocation);
        }
        return placed;
    }

    private static int adjacencyPenalty(Request request, int x, int z, int width, int depth,
                                        List<Placement> placed) {
        boolean sameGroup = false;
        boolean differentGroup = false;
        String group = groupingKey(request);
        for (Placement other : placed) {
            boolean overlapZ = z < other.z + other.depth && z + depth > other.z;
            boolean overlapX = x < other.x + other.width && x + width > other.x;
            boolean touches = (overlapZ && (x == other.x + other.width || x + width == other.x))
                    || (overlapX && (z == other.z + other.depth || z + depth == other.z));
            if (!touches) continue;
            if (group.equals(groupingKey(other.request))) sameGroup = true;
            else differentGroup = true;
        }
        // Category affinity is deliberately a tie-break preference after fit:
        // it clusters related assets when geometry offers equally good choices,
        // but never creates rigid category rows or wastes a better-fitting gap.
        if (sameGroup) return 0;
        return differentGroup ? 2 : 1;
    }

    private static void splitFreeRectangles(List<FreeRect> free, Placement used) {
        List<FreeRect> result = new ArrayList<>(free.size() + 4);
        for (FreeRect rectangle : free) {
            int right = rectangle.x + rectangle.width;
            int bottom = rectangle.z + rectangle.depth;
            int usedRight = used.x + used.width;
            int usedBottom = used.z + used.depth;
            boolean intersects = used.x < right && usedRight > rectangle.x
                    && used.z < bottom && usedBottom > rectangle.z;
            if (!intersects) {
                result.add(rectangle);
                continue;
            }
            if (used.x > rectangle.x) {
                result.add(new FreeRect(rectangle.x, rectangle.z,
                        used.x - rectangle.x, rectangle.depth));
            }
            if (usedRight < right) {
                result.add(new FreeRect(usedRight, rectangle.z,
                        right - usedRight, rectangle.depth));
            }
            if (used.z > rectangle.z) {
                result.add(new FreeRect(rectangle.x, rectangle.z,
                        rectangle.width, used.z - rectangle.z));
            }
            if (usedBottom < bottom) {
                result.add(new FreeRect(rectangle.x, usedBottom,
                        rectangle.width, bottom - usedBottom));
            }
        }
        free.clear();
        free.addAll(result);
    }

    private static void pruneFreeRectangles(List<FreeRect> rectangles) {
        for (int i = 0; i < rectangles.size(); i++) {
            FreeRect a = rectangles.get(i);
            if (a.width <= 0 || a.depth <= 0) {
                rectangles.remove(i--);
                continue;
            }
            boolean contained = false;
            for (int j = 0; j < rectangles.size(); j++) {
                if (i == j) continue;
                FreeRect b = rectangles.get(j);
                if (b.x <= a.x && b.z <= a.z
                        && b.x + b.width >= a.x + a.width
                        && b.z + b.depth >= a.z + a.depth) {
                    if (j < i || !sameRect(a, b)) {
                        contained = true;
                        break;
                    }
                }
            }
            if (contained) rectangles.remove(i--);
        }
    }

    private static boolean sameRect(FreeRect a, FreeRect b) {
        return a.x == b.x && a.z == b.z && a.width == b.width && a.depth == b.depth;
    }

    /**
     * A merged P2 rectangle is 16 + 32*(cells-1) blocks wide. Assets are
     * authored to exact 16-block chunk multiples; the additional 32 blocks
     * are exactly one 16-block floor margin on each side.
     */
    private static int requiredCells(int dimension) {
        if (dimension < 1) throw new IllegalArgumentException("Schematic dimensions must be positive");
        if (dimension % 16 != 0) {
            throw new IllegalArgumentException("PlotWorld schematic dimension must be an exact 16-block chunk multiple: " + dimension);
        }
        long cells = ((long) dimension + 48L + 31L) / PLOT_PERIOD_BLOCKS;
        return Math.max(2, Math.toIntExact(cells));
    }

    private static int typeOrder(Request request) {
        if (request.schematicType == SchematicType.BUILD && request.context == ContextType.OCEAN) return 4;
        if (request.schematicType == SchematicType.BUILD) return 0;
        if (request.schematicType == SchematicType.FILLER) return 1;
        if (request.schematicType == SchematicType.ROAD) return 2;
        if (request.schematicType == SchematicType.HIGHWAY) return 3;
        return request.schematicType == null ? Integer.MAX_VALUE : 5 + request.schematicType.ordinal();
    }

    private static int contextOrder(Request request) {
        if (request.schematicType != SchematicType.BUILD
                && request.schematicType != SchematicType.FILLER) return Integer.MIN_VALUE;
        return PlotworldContextPriority.rank(request.context);
    }

    private static int boatDepthOrder(Request request) {
        if (request.schematicType != SchematicType.BUILD || request.context != ContextType.OCEAN) {
            return Integer.MIN_VALUE;
        }
        ch.k42.metropolis.grid.urbanGrid.ocean.OceanDepthTier tier =
                ch.k42.metropolis.grid.urbanGrid.ocean.OceanDepthTier.getByString(request.depthTier);
        if (tier == null) return 3;
        return switch (tier) {
            case SHORE -> 0;
            case MID -> 1;
            case DEEP -> 2;
        };
    }

    private static int groupContextOrder(Request request) {
        return contextOrder(request);
    }

    private static String variantFamilyKey(Request request) {
        return request.variantKey == null || request.variantKey.isBlank()
                ? "S:" + safe(request.stableKey) : "V:" + request.variantKey;
    }

    private static String groupingKey(Request request) {
        return typeOrder(request) + ":" + groupContextOrder(request);
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private record FreeRect(int x, int z, int width, int depth) { }
    private record Placement(Request request, int x, int z, int width, int depth) { }

    private record Candidate(FreeRect rectangle, int shortSide, long areaWaste, int affinity)
            implements Comparable<Candidate> {
        @Override
        public int compareTo(Candidate other) {
            int compare = Integer.compare(shortSide, other.shortSide);
            if (compare != 0) return compare;
            compare = Long.compare(areaWaste, other.areaWaste);
            if (compare != 0) return compare;
            compare = Integer.compare(affinity, other.affinity);
            if (compare != 0) return compare;
            compare = Integer.compare(rectangle.z, other.rectangle.z);
            if (compare != 0) return compare;
            return Integer.compare(rectangle.x, other.rectangle.x);
        }
    }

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
        public final int widthPlots;
        public final int depthPlots;
        public final int occupiedPlotCells;
        public final int unclaimedPlotCells;
        public final int minChunkX;
        public final int maxChunkX;
        public final int minChunkZ;
        public final int maxChunkZ;

        private Plan(List<Slot> slots, int widthPlots, int depthPlots,
                     int occupiedPlotCells, int unclaimedPlotCells,
                     int minChunkX, int maxChunkX, int minChunkZ, int maxChunkZ) {
            this.slots = List.copyOf(slots);
            this.widthPlots = widthPlots;
            this.depthPlots = depthPlots;
            this.occupiedPlotCells = occupiedPlotCells;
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