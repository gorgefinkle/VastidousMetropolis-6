package ch.k42.metropolis.commands;

import ch.k42.metropolis.grid.urbanGrid.enums.ContextType;
import ch.k42.metropolis.grid.urbanGrid.enums.SchematicType;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Plans asset allocation in PlotSquared plot IDs, not in bespoke block-space
 * rectangles. PlotSquared supplies every floor cell and street; any cell not
 * allocated to a schematic remains an ordinary claimable plot in the same
 * finite area.
 *
 * A base PlotSquared cell has a 16-block grass floor and a 16-block road
 * interval. Merging adjacent cells removes the road between them. The
 * resulting rectangular region is large enough for the schematic plus a
 * complete 16-block plot-floor margin on every side.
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
                .sorted(Comparator
                        .comparingInt(SchematicPlotLayout::typeOrder)
                        .thenComparingInt(SchematicPlotLayout::boatDepthOrder)
                        .thenComparingInt(r -> groupContextOrder(r))
                        .thenComparing(r -> variantFamilyKey(r))
                        .thenComparing(Comparator.comparingLong(Request::area).reversed())
                        .thenComparingInt(r -> r.catalogueOrder)
                        .thenComparing(r -> safe(r.stableKey)))
                .toList();
        if (requests.isEmpty()) {
            throw new IllegalArgumentException("No source schematics were supplied for the PlotSquared plotworld");
        }

        long totalCells = 0L;
        int largestWidth = 1;
        int largestDepth = 1;
        List<int[]> sizes = new ArrayList<>(requests.size());
        for (Request request : requests) {
            int cellsX = requiredCells(request.width);
            int cellsZ = requiredCells(request.length);
            sizes.add(new int[]{cellsX, cellsZ});
            totalCells = Math.addExact(totalCells, (long) cellsX * cellsZ);
            largestWidth = Math.max(largestWidth, cellsX);
            largestDepth = Math.max(largestDepth, cellsZ);
        }

        // A compact, near-square shelf plan. It deliberately does not make
        // district/category columns or a dedicated empty-plot reserve column.
        // Unassigned cells are naturally distributed through the same grid.
        // Leave a useful share of cells vacant within the same rectangular
        // grid. They are not a separate reserve band: PlotSquared creates them
        // as ordinary claimable plots in the same area and same 32-block grid.
        int targetWidth = Math.max(largestWidth,
                Math.max(1, (int) Math.ceil(Math.sqrt(totalCells / 0.70d))));
        List<Slot> slots = new ArrayList<>(requests.size());
        int x = 0;
        int z = 0;
        int rowDepth = 0;
        int usedCells = 0;
        Set<String> keys = new HashSet<>();

        for (int i = 0; i < requests.size(); i++) {
            Request request = requests.get(i);
            if (!keys.add(request.stableKey)) {
                throw new IllegalArgumentException("Duplicate schematic key in plotworld plan: " + request.stableKey);
            }
            int cellsX = sizes.get(i)[0];
            int cellsZ = sizes.get(i)[1];
            if (x + cellsX > targetWidth) {
                z = Math.addExact(z, rowDepth);
                x = 0;
                rowDepth = 0;
            }
            if (cellsX > targetWidth) {
                throw new IllegalStateException("A schematic footprint exceeds the planned PlotSquared row width: " + request.stableKey);
            }
            slots.add(new Slot(request, x + 1, z + 1, cellsX, cellsZ));
            x = Math.addExact(x, cellsX);
            rowDepth = Math.max(rowDepth, cellsZ);
            usedCells = Math.addExact(usedCells, Math.multiplyExact(cellsX, cellsZ));
        }

        int depth = Math.addExact(z, rowDepth);
        int width = targetWidth;
        if (width < 1 || depth < 1) throw new IllegalStateException("Invalid PlotSquared grid dimensions");
        long totalGridCells = Math.multiplyExact((long) width, depth);
        if (totalGridCells <= usedCells) {
            // This is only a safety fallback for pathological shelf shapes;
            // add one more row to retain claimable cells within the same grid.
            depth = Math.addExact(depth, 1);
            totalGridCells = Math.multiplyExact((long) width, depth);
        }
        if (totalGridCells > 250_000L) {
            throw new IllegalArgumentException("The planned PlotSquared area is too large (" + totalGridCells + " base plot cells)");
        }

        // PlotSquared's base cell #1 starts at block 0 when the road offsets
        // are -8. IDs are 1-based and the area is finite at [1..width]x[1..depth].
        int minChunkX = Math.floorDiv(-1, 16);
        int maxChunkX = Math.floorDiv(Math.multiplyExact(width, PLOT_PERIOD_BLOCKS) - PLOT_WIDTH_BLOCKS, 16);
        int minChunkZ = Math.floorDiv(-1, 16);
        int maxChunkZ = Math.floorDiv(Math.multiplyExact(depth, PLOT_PERIOD_BLOCKS) - PLOT_WIDTH_BLOCKS, 16);
        return new Plan(slots, width, depth, usedCells, Math.toIntExact(totalGridCells - usedCells),
                minChunkX, maxChunkX, minChunkZ, maxChunkZ);
    }

    /**
     * Each merged region has 16 + 32*(cells-1) blocks on an axis. Reserve
     * enough cells for the schematic plus 16 full blocks of grass floor on
     * both sides.
     */
    private static int requiredCells(int dimension) {
        if (dimension < 1) throw new IllegalArgumentException("Schematic dimensions must be positive");
        return Math.max(2, Math.floorDiv(Math.addExact(dimension, 48) + 31, PLOT_PERIOD_BLOCKS));
    }

    private static int typeOrder(Request request) {
        // Ocean BUILD schematics are boats, not part of the zoning/building
        // catalogue. Keep that dedicated catalogue after roads and highways.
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

    /** Boats are grouped shallow-to-deep, matching the ocean's depth profile. */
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
                ? "S:" + safe(request.stableKey)
                : "V:" + request.variantKey;
    }

    private static String safe(String value) {
        return value == null ? "" : value;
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
            if (stableKey == null || stableKey.isBlank()) {
                throw new IllegalArgumentException("A stable asset key is required");
            }
            if (width < 1 || height < 1 || length < 1) {
                throw new IllegalArgumentException("Schematic dimensions must be positive");
            }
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

        long area() {
            return (long) width * length;
        }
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

        public int widthChunks() {
            return Math.addExact(Math.subtractExact(maxChunkX, minChunkX), 1);
        }

        public int depthChunks() {
            return Math.addExact(Math.subtractExact(maxChunkZ, minChunkZ), 1);
        }
    }

    public static final class Slot {
        public final Request request;
        public final boolean unclaimed = false;
        public final int plotX;
        public final int plotZ;
        public final int plotWidth;
        public final int plotLength;

        // Filled from the merged PlotSquared region before any paste occurs.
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
