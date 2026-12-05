package ch.k42.metropolis.commands;

import ch.k42.metropolis.grid.urbanGrid.enums.ContextType;
import ch.k42.metropolis.grid.urbanGrid.enums.SchematicType;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Negotiated plotworld grid. The layout starts as a blank lattice of 16x16
 * block cells. BUILD schematics claim rectangular groups of those cells in
 * source catalogue order; FILLER and other schematic types follow in separate
 * groups. Each claim reserves its outline and clear separation, while genuine
 * vacancies remain available to later rectangles and empty future plots.
 *
 * The legacy next() shelf API remains only for isolated compatibility probes.
 */
public final class SchematicPlotLayout {
    public static final int GAP_BLOCKS = 16;
    public static final int BORDER_BLOCKS = 1;
    public static final int BORDER_CHUNKS = 1;
    public static final int BORDER_CHUNK_BLOCKS = 16;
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
     * Packs populated builds first, then places empty-lot templates in the
     * remaining cells. Coordinates are calculated in chunk units throughout;
     * centering is also performed in whole chunks, never half-block offsets.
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

        // Keep the source catalogue order inside each schematic-type group.
        // CONFIG variant keys are content hashes, not display-order keys;
        // sorting by them scrambled the catalogue and interleaved FILLER with
        // BUILD. Build schematics always claim grid rectangles first, then
        // filler/road/highway pools, with source order preserved within each.
        active.sort(Comparator
                .comparingInt((Request r) -> typeOrder(r.schematicType))
                .thenComparingInt(r -> contextOrder(r.context))
                .thenComparingInt(r -> r.catalogueOrder));

        long paddedArea = 0L;
        int widestActive = 1;
        for (Request request : active) {
            int allocationWidth = allocationChunks(request.width);
            int allocationLength = allocationChunks(request.length);
            widestActive = Math.max(widestActive, allocationWidth);
            paddedArea = Math.addExact(paddedArea,
                    Math.multiplyExact((long) allocationWidth, allocationLength));
        }

        int rowWidth = Math.max(widestActive,
                Math.toIntExact((long) Math.ceil(Math.sqrt((double) paddedArea) * 1.15)));

        List<Placement> placements = new ArrayList<>(requests.size());
        int maxX = 0;
        int maxZ = 0;

        // Pack each schematic-type/context family into its own physical Z band.
        // Each band's internal coordinates remain whole chunk cells; later
        // families cannot occupy a vacancy left by an earlier family.
        List<List<Request>> groups = new ArrayList<>();
        List<Request> currentGroup = null;
        int currentType = Integer.MIN_VALUE;
        int currentContext = Integer.MIN_VALUE;
        for (Request request : active) {
            int typeKey = typeOrder(request.schematicType);
            int contextKey = contextOrder(request.context);
            if (currentGroup == null || typeKey != currentType || contextKey != currentContext) {
                currentGroup = new ArrayList<>();
                groups.add(currentGroup);
                currentType = typeKey;
                currentContext = contextKey;
            }
            currentGroup.add(request);
        }

        Set<Long> occupied = new HashSet<>();
        int groupOffsetZ = 0;
        for (List<Request> group : groups) {
            long groupArea = 0L;
            long groupDepth = 0L;
            int groupWidest = 1;
            for (Request request : group) {
                int w = allocationChunks(request.width);
                int h = allocationChunks(request.length);
                groupWidest = Math.max(groupWidest, w);
                groupArea = Math.addExact(groupArea, Math.multiplyExact((long) w, h));
                groupDepth = Math.addExact(groupDepth, h);
            }
            int groupWidth = Math.max(groupWidest,
                    Math.toIntExact((long) Math.ceil(Math.sqrt((double) groupArea) * 1.15)));
            int groupHeight = Math.toIntExact(Math.min(Integer.MAX_VALUE - 1L, groupDepth));
            Set<Long> groupOccupied = new HashSet<>();
            int usedDepth = 0;
            for (Request request : group) {
                int allocationWidth = allocationChunks(request.width);
                int allocationLength = allocationChunks(request.length);
                int[] position = findPlacement(groupOccupied, groupWidth,
                        Math.max(1, groupHeight), allocationWidth, allocationLength);
                if (position == null) {
                    throw new IllegalStateException("Could not allocate rectangular plot cells for "
                            + request.stableKey + " (" + allocationWidth + "x" + allocationLength + ")");
                }
                int globalZ = Math.addExact(groupOffsetZ, position[1]);
                Placement placement = new Placement(request, position[0], globalZ,
                        allocationWidth, allocationLength);
                placements.add(placement);
                occupy(groupOccupied, position[0], position[1], allocationWidth, allocationLength);
                occupy(occupied, position[0], globalZ, allocationWidth, allocationLength);
                maxX = Math.max(maxX, Math.addExact(position[0], allocationWidth));
                usedDepth = Math.max(usedDepth, Math.addExact(position[1], allocationLength));
            }
            groupOffsetZ = Math.addExact(groupOffsetZ, usedDepth);
            maxZ = groupOffsetZ;
        }
        int activeMaxZ = maxZ;

        // Keepout cells represent the schematic footprint, its one-block
        // outline, and the required inter-plot chunk. Empty plots may occupy
        // genuine holes, but never any active plot's keepout.
        emptyTemplates.sort(Comparator
                .comparingLong((Request r) ->
                        (long) allocationChunks(r.width) * allocationChunks(r.length)).reversed()
                .thenComparing(r -> safe(r.stableKey)));

        // First exhaust the active layout's true vacancies. This catches
        // under-height rectangles beside short schematics and partial row ends
        // before creating any additional reserved-lot area.
        List<Request> remainingTemplates = new ArrayList<>();
        for (Request template : emptyTemplates) {
            int allocationWidth = allocationChunks(template.width);
            int allocationLength = allocationChunks(template.length);
            int[] position = findPlacement(occupied, rowWidth, activeMaxZ,
                    allocationWidth, allocationLength);
            if (position == null) {
                remainingTemplates.add(template);
                continue;
            }
            Placement placement = new Placement(template, position[0], position[1],
                    allocationWidth, allocationLength);
            placements.add(placement);
            occupy(occupied, placement.chunkX, placement.chunkZ,
                    placement.allocationWidth, placement.allocationLength);
            maxX = Math.max(maxX, Math.addExact(placement.chunkX, allocationWidth));
            maxZ = Math.max(maxZ, Math.addExact(placement.chunkZ, allocationLength));
        }

        // Only templates that cannot fit inside the populated footprint take
        // part in the expansion calculation. The resulting fill area is
        // near-square, so empty plots form a compact district rather than one
        // long strip. Existing populated coordinates are never changed.
        int fillWidth = rowWidth;
        int maxTemplateLength = 1;
        int widestTemplate = 1;
        long combinedArea = paddedArea;
        for (Request template : remainingTemplates) {
            int allocationWidth = allocationChunks(template.width);
            int allocationLength = allocationChunks(template.length);
            combinedArea = Math.addExact(combinedArea,
                    Math.multiplyExact((long) allocationWidth, allocationLength));
            widestTemplate = Math.max(widestTemplate, allocationWidth);
            maxTemplateLength = Math.max(maxTemplateLength, allocationLength);
        }
        if (!remainingTemplates.isEmpty()) {
            fillWidth = Math.max(Math.max(rowWidth, widestTemplate),
                    Math.toIntExact((long) Math.ceil(Math.sqrt((double) combinedArea) * 1.10)));
            long searchDepthLong = (long) maxZ
                    + (long) (remainingTemplates.size() + 1) * (maxTemplateLength + 1L);
            int searchDepth = Math.toIntExact(Math.min(Integer.MAX_VALUE - 1L, searchDepthLong));
            for (Request template : remainingTemplates) {
                int allocationWidth = allocationChunks(template.width);
                int allocationLength = allocationChunks(template.length);
                int[] position = findPlacement(occupied, fillWidth, searchDepth,
                        allocationWidth, allocationLength);
                if (position == null) continue;

                Placement placement = new Placement(template, position[0], position[1],
                        allocationWidth, allocationLength);
                placements.add(placement);
                occupy(occupied, placement.chunkX, placement.chunkZ,
                        placement.allocationWidth, placement.allocationLength);
                maxX = Math.max(maxX, Math.addExact(placement.chunkX, allocationWidth));
                maxZ = Math.max(maxZ, Math.addExact(placement.chunkZ, allocationLength));
            }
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
