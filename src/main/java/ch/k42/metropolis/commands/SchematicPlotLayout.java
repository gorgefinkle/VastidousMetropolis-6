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
    /** Additional clear buffer between district/category groups. */
    public static final int GROUP_GAP_CHUNKS = 3;
    /** Smaller buffer between variant families inside one district/category group. */
    public static final int VARIANT_GROUP_GAP_CHUNKS = 1;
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
     * Packs populated schematics into district/category groups, then places
     * unclaimed templates in their own final group. Coordinates are calculated
     * in chunk units throughout; centering is also performed in whole chunks.
     */
    public List<Slot> pack(List<Request> requests) {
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

        // Catalogue order determines the order of groups and the order of
        // variant families within each group. Variant hashes are used only to
        // keep members of one imported CONFIG family together, never as a
        // display-order key.
        active.sort(Comparator
                .comparingInt((Request r) -> typeOrder(r.schematicType))
                .thenComparingInt(SchematicPlotLayout::groupContextOrder)
                .thenComparingInt(r -> r.catalogueOrder)
                .thenComparing(r -> safe(r.stableKey)));

        List<Placement> placements = new ArrayList<>(requests.size());
        int maxX = 0;
        int maxZ = 0;
        int groupOffsetZ = 0;

        // BUILD groups are district-context bands. Non-BUILD schematic types
        // deliberately ignore context so every FILLER, ROAD and HIGHWAY asset
        // stays in one category group even if its CONFIG carries a context tag.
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

        for (int groupIndex = 0; groupIndex < groups.size(); groupIndex++) {
            List<Request> group = groups.get(groupIndex);
            long groupArea = 0L;
            int groupWidest = 1;
            for (Request request : group) {
                int width = allocationChunks(request.width);
                int length = allocationChunks(request.length);
                groupWidest = Math.max(groupWidest, width);
                groupArea = Math.addExact(groupArea, Math.multiplyExact((long) width, length));
            }
            int groupWidth = Math.max(groupWidest,
                    Math.toIntExact((long) Math.ceil(Math.sqrt((double) groupArea) * 1.15)));

            // LinkedHashMap preserves the first appearance of each family in
            // catalogue order while pulling all rotations/variants of that
            // CONFIG together into one compact sub-band.
            LinkedHashMap<String, List<Request>> variantGroups = new LinkedHashMap<>();
            for (Request request : group) {
                variantGroups.computeIfAbsent(variantFamilyKey(request), ignored -> new ArrayList<>())
                        .add(request);
            }

            int groupUsedDepth = 0;
            int variantIndex = 0;
            for (List<Request> variantGroup : variantGroups.values()) {
                long variantDepth = 0L;
                for (Request request : variantGroup) {
                    variantDepth = Math.addExact(variantDepth, allocationChunks(request.length));
                }
                int variantHeight = Math.toIntExact(Math.min(Integer.MAX_VALUE - 1L, variantDepth));
                Set<Long> variantOccupied = new HashSet<>();
                int variantUsedDepth = 0;

                for (Request request : variantGroup) {
                    int allocationWidth = allocationChunks(request.width);
                    int allocationLength = allocationChunks(request.length);
                    int[] position = findPlacement(variantOccupied, groupWidth,
                            Math.max(1, variantHeight), allocationWidth, allocationLength);
                    if (position == null) {
                        throw new IllegalStateException("Could not allocate variant family for "
                                + request.stableKey + " (" + allocationWidth + "x" + allocationLength + ")");
                    }

                    int globalZ = Math.addExact(groupOffsetZ,
                            Math.addExact(groupUsedDepth, position[1]));
                    placements.add(new Placement(request, position[0], globalZ,
                            allocationWidth, allocationLength));
                    occupy(variantOccupied, position[0], position[1], allocationWidth, allocationLength);
                    maxX = Math.max(maxX, Math.addExact(position[0], allocationWidth));
                    variantUsedDepth = Math.max(variantUsedDepth,
                            Math.addExact(position[1], allocationLength));
                }

                groupUsedDepth = Math.addExact(groupUsedDepth, variantUsedDepth);
                variantIndex++;
                if (variantIndex < variantGroups.size()) {
                    groupUsedDepth = Math.addExact(groupUsedDepth, VARIANT_GROUP_GAP_CHUNKS);
                }
            }

            groupOffsetZ = Math.addExact(groupOffsetZ, groupUsedDepth);
            maxZ = groupOffsetZ;
            if (groupIndex + 1 < groups.size()) {
                groupOffsetZ = Math.addExact(groupOffsetZ, GROUP_GAP_CHUNKS);
            }
        }

        // Empty future-build plots are a distinct final group. They do not
        // occupy vacancies inside a district, road, highway or filler group.
        emptyTemplates.sort(Comparator
                .comparingLong((Request r) ->
                        (long) allocationChunks(r.width) * allocationChunks(r.length)).reversed()
                .thenComparing(r -> safe(r.stableKey)));

        if (!emptyTemplates.isEmpty()) {
            int emptyGroupOffsetZ = Math.addExact(groupOffsetZ, GROUP_GAP_CHUNKS);
            long emptyArea = 0L;
            long emptyDepth = 0L;
            int emptyWidest = 1;
            for (Request template : emptyTemplates) {
                int width = allocationChunks(template.width);
                int length = allocationChunks(template.length);
                emptyWidest = Math.max(emptyWidest, width);
                emptyArea = Math.addExact(emptyArea, Math.multiplyExact((long) width, length));
                emptyDepth = Math.addExact(emptyDepth, length);
            }
            int emptyGroupWidth = Math.max(emptyWidest,
                    Math.toIntExact((long) Math.ceil(Math.sqrt((double) emptyArea) * 1.10)));
            int emptyGroupHeight = Math.toIntExact(Math.min(Integer.MAX_VALUE - 1L, emptyDepth));
            Set<Long> emptyOccupied = new HashSet<>();
            int emptyUsedDepth = 0;

            for (Request template : emptyTemplates) {
                int allocationWidth = allocationChunks(template.width);
                int allocationLength = allocationChunks(template.length);
                int[] position = findPlacement(emptyOccupied, emptyGroupWidth,
                        Math.max(1, emptyGroupHeight), allocationWidth, allocationLength);
                if (position == null) {
                    throw new IllegalStateException("Could not allocate unclaimed plot "
                            + template.stableKey + " (" + allocationWidth + "x" + allocationLength + ")");
                }
                int globalZ = Math.addExact(emptyGroupOffsetZ, position[1]);
                placements.add(new Placement(template, position[0], globalZ,
                        allocationWidth, allocationLength));
                occupy(emptyOccupied, position[0], position[1], allocationWidth, allocationLength);
                maxX = Math.max(maxX, Math.addExact(position[0], allocationWidth));
                emptyUsedDepth = Math.max(emptyUsedDepth,
                        Math.addExact(position[1], allocationLength));
            }
            maxZ = Math.max(maxZ, Math.addExact(emptyGroupOffsetZ, emptyUsedDepth));
        }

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
        return List.copyOf(result);
    }

    /**
     * Round a plot's extent plus its two one-block outline edges and a
     * 16-block clear gap to whole chunks. Rounding outward is intentional:
     * alignment takes priority over squeezing a plot between chunk boundaries.
     */
    private static int allocationChunks(int dimension) {
        return Math.toIntExact(((long) dimension + 2L * BORDER_BLOCKS + GAP_BLOCKS + 15L) / 16L);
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
