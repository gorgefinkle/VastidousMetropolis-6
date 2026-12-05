package ch.k42.metropolis.commands;

import ch.k42.metropolis.grid.urbanGrid.enums.ContextType;
import ch.k42.metropolis.grid.urbanGrid.enums.SchematicType;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;

/**
 * Negotiated plotworld grid. Every schematic keeps its authored block
 * dimensions and receives a chunk-aligned origin. BUILD assets are grouped by
 * district context, then by CONFIG variant family; FILLER, ROAD, HIGHWAY and
 * other schematic types each get their own category group. Major groups have
 * a deliberate multi-chunk clear buffer between them, and variant families
 * receive a smaller internal separator. Empty future plots form their own
 * final group rather than being inserted into the district/category groups.
 *
 * The legacy next() shelf API remains only for isolated compatibility probes.
 */
public final class SchematicPlotLayout {
    public static final int GAP_BLOCKS = 16;
    public static final int BORDER_BLOCKS = 1;
    public static final int BORDER_CHUNKS = 1;
    public static final int BORDER_CHUNK_BLOCKS = 16;
    /** Sidewalk/street clearance between the side-by-side major group columns. */
    public static final int GROUP_GAP_CHUNKS = 3;
    /** Smaller local separator between variant-family clusters within a column. */
    public static final int VARIANT_GROUP_GAP_CHUNKS = 1;
    /** Complete one-chunk street/ground margin around the rectangular plan. */
    public static final int WORLD_MARGIN_CHUNKS = 1;
    public static final int MAX_ROW_WIDTH_BLOCKS = 512;

    private int x = BORDER_CHUNK_BLOCKS;
    private int z = BORDER_CHUNK_BLOCKS;
    private int rowDepth;

    /** Legacy deterministic shelf placement retained for existing probes. */
    public Slot next(int width, int height, int length) {
        validateDimensions(width, height, length);
        if (x > BORDER_CHUNK_BLOCKS && (long) x + width > BORDER_CHUNK_BLOCKS + MAX_ROW_WIDTH_BLOCKS) {
            z = Math.addExact(z, Math.addExact(rowDepth, GAP_BLOCKS));
            x = BORDER_CHUNK_BLOCKS;
            rowDepth = 0;
        }
        Slot slot = new Slot(x, z, width, height, length, null, false);
        x = Math.addExact(x, Math.addExact(width, GAP_BLOCKS));
        rowDepth = Math.max(rowDepth, length);
        return slot;
    }

    /**
     * First plans the complete rectangular plotworld as side-by-side
     * district/category columns. Each column contains compact CONFIG-variant
     * clusters, and each cluster receives bespoke chunk-aligned plots sized
     * to the exact source schematics. Unclaimed templates form a final column.
     */
    /** Compatibility view for small callers that only need plot placements. */
    public List<Slot> pack(List<Request> requests) {
        return plan(requests).slots;
    }

    /**
     * Produces a complete rectangular world plan first: the side-by-side
     * major columns, all of their family clusters, and a one-chunk outer
     * municipal margin. Bespoke asset plots are returned inside those bounds.
     */
    public Plan plan(List<Request> requests) {
        if (requests == null || requests.isEmpty()) {
            throw new IllegalArgumentException("At least one plot request is required");
        }

        List<Request> active = new ArrayList<>();
        List<Request> emptyTemplates = new ArrayList<>();
        for (Request request : requests) {
            if (request == null) throw new IllegalArgumentException("Null plot request");
            validateDimensions(request.width, request.height, request.length);
            if (request.unclaimed) emptyTemplates.add(request);
            else active.add(request);
        }
        if (active.isEmpty()) {
            throw new IllegalArgumentException("At least one populated schematic is required");
        }

        // Establish the complete set of district/category columns before
        // assigning any world coordinates. Each major group gets its own X
        // column; its CONFIG variant families form compact clusters down Z.
        // This makes the plotworld a deliberate rectangular field, not one
        // long shelf of groups appended beneath each other.
        active.sort(Comparator
                .comparingInt((Request r) -> typeOrder(r.schematicType))
                .thenComparingInt(SchematicPlotLayout::groupContextOrder)
                .thenComparingInt(r -> r.catalogueOrder)
                .thenComparing(r -> safe(r.stableKey)));

        List<List<Request>> groups = new ArrayList<>();
        List<Request> currentGroup = null;
        int currentType = Integer.MIN_VALUE;
        int currentContext = Integer.MIN_VALUE;
        for (Request request : active) {
            int typeKey = typeOrder(request.schematicType);
            int contextKey = groupContextOrder(request);
            if (currentGroup == null || typeKey != currentType || contextKey != currentContext) {
                currentGroup = new ArrayList<>();
                groups.add(currentGroup);
                currentType = typeKey;
                currentContext = contextKey;
            }
            currentGroup.add(request);
        }

        // Prepare all columns and all family clusters first. No world position
        // is assigned until the full plotworld width and height are known.
        List<ColumnPlan> columns = new ArrayList<>();
        for (List<Request> group : groups) {
            columns.add(planColumn(group, false));
        }
        if (!emptyTemplates.isEmpty()) {
            emptyTemplates.sort(Comparator
                    .comparingLong((Request r) ->
                            (long) allocationChunks(r.width) * allocationChunks(r.length)).reversed()
                    .thenComparing(r -> safe(r.stableKey)));
            columns.add(planColumn(emptyTemplates, true));
        }

        int worldWidthChunks = 0;
        int worldDepthChunks = 0;
        for (int i = 0; i < columns.size(); i++) {
            ColumnPlan column = columns.get(i);
            worldWidthChunks = Math.addExact(worldWidthChunks, column.widthChunks);
            worldDepthChunks = Math.max(worldDepthChunks, column.depthChunks);
            if (i + 1 < columns.size()) {
                worldWidthChunks = Math.addExact(worldWidthChunks, GROUP_GAP_CHUNKS);
            }
        }

        // Only now stamp the column plans into the completed rectangular
        // world grid. Every major group has its own X range; every variant
        // family remains a contiguous sub-region inside that range.
        List<Placement> placements = new ArrayList<>(requests.size());
        int columnOffsetX = 0;
        for (ColumnPlan column : columns) {
            for (FamilyPlan family : column.families) {
                for (LocalPlacement local : family.placements) {
                    placements.add(new Placement(local.request,
                            Math.addExact(columnOffsetX, local.chunkX),
                            Math.addExact(family.offsetZ, local.chunkZ),
                            local.allocationWidth, local.allocationLength));
                }
            }
            columnOffsetX = Math.addExact(columnOffsetX,
                    Math.addExact(column.widthChunks, GROUP_GAP_CHUNKS));
        }

        int maxX = worldWidthChunks;
        int maxZ = worldDepthChunks;
        // Center in integer chunk units. Multiplication by 16 happens only
        // after centering, so every returned plot origin remains chunk aligned.
        int shiftChunksX = -(maxX / 2);
        int shiftChunksZ = -(maxZ / 2);
        List<Slot> result = new ArrayList<>(placements.size());
        for (Placement placement : placements) {
            int blockX = Math.multiplyExact(Math.addExact(placement.chunkX, shiftChunksX), 16);
            int blockZ = Math.multiplyExact(Math.addExact(placement.chunkZ, shiftChunksZ), 16);
            Request request = placement.request;
            result.add(new Slot(blockX, blockZ,
                    request.width, request.height, request.length,
                    request, request.unclaimed));
        }
        int minChunkX = Math.subtractExact(shiftChunksX, WORLD_MARGIN_CHUNKS);
        int minChunkZ = Math.subtractExact(shiftChunksZ, WORLD_MARGIN_CHUNKS);
        int maxChunkX = Math.addExact(Math.addExact(shiftChunksX, worldWidthChunks - 1),
                WORLD_MARGIN_CHUNKS);
        int maxChunkZ = Math.addExact(Math.addExact(shiftChunksZ, worldDepthChunks - 1),
                WORLD_MARGIN_CHUNKS);
        return new Plan(result, minChunkX, maxChunkX, minChunkZ, maxChunkZ);
    }

    /**
     * Round a plot's extent plus its two one-block outline edges and a
     * 16-block clear gap to whole chunks. Rounding outward is intentional:
     * alignment takes priority over squeezing a plot between chunk boundaries.
     */
    private static int allocationChunks(int dimension) {
        return Math.toIntExact(((long) dimension + 2L * BORDER_BLOCKS + GAP_BLOCKS + 15L) / 16L);
    }

    /**
     * Builds one major group column. Each CONFIG variant family is packed as
     * its own local 2D cluster, then clusters are stacked down the column with
     * a one-chunk separator. Different district/category columns sit side by
     * side with the wider group separator.
     */
    private static ColumnPlan planColumn(List<Request> requests, boolean unclaimed) {
        LinkedHashMap<String, List<Request>> variantGroups = new LinkedHashMap<>();
        for (Request request : requests) {
            variantGroups.computeIfAbsent(variantFamilyKey(request), ignored -> new ArrayList<>())
                    .add(request);
        }

        List<FamilyPlan> families = new ArrayList<>();
        int columnWidth = 1;
        int columnDepth = 0;
        int familyIndex = 0;
        for (List<Request> variantGroup : variantGroups.values()) {
            long area = 0L;
            long depthBudget = 0L;
            int widest = 1;
            for (Request request : variantGroup) {
                int width = allocationChunks(request.width);
                int length = allocationChunks(request.length);
                widest = Math.max(widest, width);
                area = Math.addExact(area, Math.multiplyExact((long) width, length));
                depthBudget = Math.addExact(depthBudget, length);
            }

            int familyWidth = Math.max(widest,
                    Math.toIntExact((long) Math.ceil(Math.sqrt((double) area) * (unclaimed ? 1.10 : 1.15))));
            int familyDepth = Math.toIntExact(Math.min(Integer.MAX_VALUE - 1L, depthBudget));
            Set<Long> occupied = new HashSet<>();
            List<LocalPlacement> localPlacements = new ArrayList<>(variantGroup.size());
            int familyUsedDepth = 0;

            for (Request request : variantGroup) {
                int allocationWidth = allocationChunks(request.width);
                int allocationLength = allocationChunks(request.length);
                int[] position = findPlacement(occupied, familyWidth, Math.max(1, familyDepth),
                        allocationWidth, allocationLength);
                if (position == null) {
                    throw new IllegalStateException("Could not allocate CONFIG variant family for "
                            + request.stableKey + " (" + allocationWidth + "x" + allocationLength + ")");
                }
                localPlacements.add(new LocalPlacement(request, position[0], position[1],
                        allocationWidth, allocationLength));
                occupy(occupied, position[0], position[1], allocationWidth, allocationLength);
                familyUsedDepth = Math.max(familyUsedDepth,
                        Math.addExact(position[1], allocationLength));
            }

            families.add(new FamilyPlan(columnDepth, familyWidth, familyUsedDepth, localPlacements));
            columnWidth = Math.max(columnWidth, familyWidth);
            columnDepth = Math.addExact(columnDepth, familyUsedDepth);
            familyIndex++;
            if (familyIndex < variantGroups.size()) {
                columnDepth = Math.addExact(columnDepth, VARIANT_GROUP_GAP_CHUNKS);
            }
        }
        return new ColumnPlan(columnWidth, columnDepth, families);
    }

    private static int[] findPlacement(Set<Long> occupied, int width, int depth,
                                       int allocationWidth, int allocationLength) {
        if (allocationWidth > width || allocationLength > depth) return null;
        for (int chunkZ = 0; chunkZ <= depth - allocationLength; chunkZ++) {
            for (int chunkX = 0; chunkX <= width - allocationWidth; chunkX++) {
                if (occupied.contains(cellKey(chunkX, chunkZ))) continue;
                boolean clear = true;
                for (int dx = 0; dx < allocationWidth && clear; dx++) {
                    for (int dz = 0; dz < allocationLength; dz++) {
                        if (occupied.contains(cellKey(chunkX + dx, chunkZ + dz))) {
                            clear = false;
                            break;
                        }
                    }
                }
                if (clear) return new int[]{chunkX, chunkZ};
            }
        }
        return null;
    }

    private static void occupy(Set<Long> occupied, int x, int z, int width, int length) {
        for (int dx = 0; dx < width; dx++) {
            for (int dz = 0; dz < length; dz++) {
                occupied.add(cellKey(x + dx, z + dz));
            }
        }
    }

    private static long cellKey(int x, int z) {
        return ((long) x << 32) ^ (z & 0xffffffffL);
    }

    private static int typeOrder(SchematicType type) {
        if (type == SchematicType.BUILD) return 0;
        if (type == SchematicType.FILLER) return 1;
        if (type == SchematicType.ROAD) return 2;
        if (type == SchematicType.HIGHWAY) return 3;
        return type == null ? Integer.MAX_VALUE : 4 + type.ordinal();
    }

    private static int contextOrder(ContextType context) {
        if (context == null || context == ContextType.UNDEFINED
                || context == ContextType.DENSERESIDENTIAL_PRIMARY) {
            return Integer.MAX_VALUE;
        }
        return context.ordinal();
    }

    /** Only BUILD is split into per-district bands; support types stay whole by category. */
    private static int groupContextOrder(Request request) {
        return request.schematicType == SchematicType.BUILD
                ? contextOrder(request.context) : Integer.MIN_VALUE;
    }

    /**
     * Variants imported from the same CONFIG share variantKey. Missing keys
     * remain singletons instead of accidentally merging unrelated schematics.
     */
    private static String variantFamilyKey(Request request) {
        return request.variantKey == null || request.variantKey.isBlank()
                ? "S:" + safe(request.stableKey)
                : "V:" + request.variantKey;
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private static void validateDimensions(int width, int height, int length) {
        if (width < 1 || height < 1 || length < 1) {
            throw new IllegalArgumentException("Schematic dimensions must be positive");
        }
    }

    /** Metadata used only for deterministic packing; no clipboard is retained. */
    public static final class Request {
        public final String stableKey;
        public final String variantKey;
        public final ContextType context;
        public final SchematicType schematicType;
        public final int catalogueOrder;
        public final int width;
        public final int height;
        public final int length;
        public final boolean unclaimed;

        /** Compatibility constructor for isolated probes and reserved plots. */
        public Request(String stableKey, String variantKey, ContextType context,
                       int width, int height, int length, boolean unclaimed) {
            this(stableKey, variantKey, context, SchematicType.BUILD,
                    width, height, length, unclaimed, 0);
        }

        public Request(String stableKey, String variantKey, ContextType context,
                       SchematicType schematicType, int width, int height, int length,
                       boolean unclaimed, int catalogueOrder) {
            validateDimensions(width, height, length);
            this.stableKey = stableKey;
            this.variantKey = variantKey;
            this.context = context;
            this.schematicType = schematicType;
            this.catalogueOrder = catalogueOrder;
            this.width = width;
            this.height = height;
            this.length = length;
            this.unclaimed = unclaimed;
        }
    }

    private static final class ColumnPlan {
        final int widthChunks;
        final int depthChunks;
        final List<FamilyPlan> families;

        ColumnPlan(int widthChunks, int depthChunks, List<FamilyPlan> families) {
            this.widthChunks = widthChunks;
            this.depthChunks = depthChunks;
            this.families = List.copyOf(families);
        }
    }

    private static final class FamilyPlan {
        final int offsetZ;
        final int widthChunks;
        final int depthChunks;
        final List<LocalPlacement> placements;

        FamilyPlan(int offsetZ, int widthChunks, int depthChunks, List<LocalPlacement> placements) {
            this.offsetZ = offsetZ;
            this.widthChunks = widthChunks;
            this.depthChunks = depthChunks;
            this.placements = List.copyOf(placements);
        }
    }

    private static final class LocalPlacement {
        final Request request;
        final int chunkX;
        final int chunkZ;
        final int allocationWidth;
        final int allocationLength;

        LocalPlacement(Request request, int chunkX, int chunkZ,
                       int allocationWidth, int allocationLength) {
            this.request = request;
            this.chunkX = chunkX;
            this.chunkZ = chunkZ;
            this.allocationWidth = allocationWidth;
            this.allocationLength = allocationLength;
        }
    }

    private static final class Placement {
        final Request request;
        final int chunkX;
        final int chunkZ;
        final int allocationWidth;
        final int allocationLength;

        Placement(Request request, int chunkX, int chunkZ,
                  int allocationWidth, int allocationLength) {
            this.request = request;
            this.chunkX = chunkX;
            this.chunkZ = chunkZ;
            this.allocationWidth = allocationWidth;
            this.allocationLength = allocationLength;
        }
    }

    /** Immutable full rectangular plotworld, including its outer street margin. */
    public static final class Plan {
        public final List<Slot> slots;
        public final int minChunkX;
        public final int maxChunkX;
        public final int minChunkZ;
        public final int maxChunkZ;

        private Plan(List<Slot> slots, int minChunkX, int maxChunkX,
                     int minChunkZ, int maxChunkZ) {
            if (slots == null || slots.isEmpty()) {
                throw new IllegalArgumentException("A plotworld plan must contain at least one slot");
            }
            if (minChunkX > maxChunkX || minChunkZ > maxChunkZ) {
                throw new IllegalArgumentException("Invalid rectangular plotworld bounds");
            }
            this.slots = List.copyOf(slots);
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

        public boolean containsChunk(int chunkX, int chunkZ) {
            return chunkX >= minChunkX && chunkX <= maxChunkX
                    && chunkZ >= minChunkZ && chunkZ <= maxChunkZ;
        }
    }

    public static final class Slot {
        public final int x;
        public final int z;
        public final int width;
        public final int height;
        public final int length;
        public final Request request;
        public final boolean unclaimed;

        private Slot(int x, int z, int width, int height, int length,
                     Request request, boolean unclaimed) {
            this.x = x;
            this.z = z;
            this.width = width;
            this.height = height;
            this.length = length;
            this.request = request;
            this.unclaimed = unclaimed;
        }
    }
}
