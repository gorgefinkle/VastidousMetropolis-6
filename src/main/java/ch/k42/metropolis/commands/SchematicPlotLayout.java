package ch.k42.metropolis.commands;

import ch.k42.metropolis.grid.urbanGrid.enums.ContextType;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Chunk-grid plot layout. Populated schematics are packed first, in context
 * and CONFIG-family order. Their origins are always chunk aligned. Empty
 * reserved plots are then fitted into unused spaces without moving populated
 * plots. Every allocation includes its outline and at least one chunk of clear
 * separation from the next allocation.
 *
 * The legacy next() shelf API remains for older isolated layout probes.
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

        // Context and CONFIG family are the primary ordering keys. Larger
        // members go first within a family to reduce holes without splitting
        // that family into scattered islands.
        active.sort(Comparator
                .comparingInt((Request r) -> r.context == null ? Integer.MAX_VALUE : r.context.ordinal())
                .thenComparing(r -> safe(r.variantKey))
                .thenComparing(Comparator.comparingLong(
                        (Request r) -> (long) r.width * r.length).reversed())
                .thenComparing(r -> safe(r.stableKey)));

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
        int cursorX = 0;
        int cursorZ = 0;
        int rowDepth = 0;
        int maxX = 0;
        int maxZ = 0;

        // Shelf-pack only the existing schematics. Each allocation is rounded
        // up to chunk dimensions and includes the outline plus a full chunk of
        // clearance, so each schematic's X/Z origin is exactly chunk aligned.
        for (Request request : active) {
            int allocationWidth = allocationChunks(request.width);
            int allocationLength = allocationChunks(request.length);
            if (cursorX > 0 && (long) cursorX + allocationWidth > rowWidth) {
                cursorZ = Math.addExact(cursorZ, rowDepth);
                cursorX = 0;
                rowDepth = 0;
            }

            placements.add(new Placement(request, cursorX, cursorZ,
                    allocationWidth, allocationLength));
            cursorX = Math.addExact(cursorX, allocationWidth);
            rowDepth = Math.max(rowDepth, allocationLength);
            maxX = Math.max(maxX, cursorX);
            maxZ = Math.max(maxZ, Math.addExact(cursorZ, allocationLength));
        }
        int activeMaxZ = maxZ;

        // Keepout cells represent the schematic footprint, its one-block
        // outline, and the required inter-plot chunk. Empty plots may occupy
        // genuine holes, but never any active plot's keepout.
        Set<Long> occupied = new HashSet<>();
        for (Placement placement : placements) {
            occupy(occupied, placement.chunkX, placement.chunkZ,
                    placement.allocationWidth, placement.allocationLength);
        }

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
        public final int width;
        public final int height;
        public final int length;
        public final boolean unclaimed;

        public Request(String stableKey, String variantKey, ContextType context,
                       int width, int height, int length, boolean unclaimed) {
            validateDimensions(width, height, length);
            this.stableKey = stableKey;
            this.variantKey = variantKey;
            this.context = context;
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
