package ch.k42.metropolis.commands;

import ch.k42.metropolis.grid.urbanGrid.enums.ContextType;
import ch.k42.metropolis.grid.urbanGrid.enums.SchematicType;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Exact block-space plot layout.
 *
 * Every claim reserves its own one-block outline plus exactly one 16-block
 * street clearance on each side. Plot origins are deliberately not rounded
 * to chunk boundaries: doing so added up to another chunk of unwanted street
 * after the clearance had already been reserved. Schematic placement itself
 * is chunk-sliced, so arbitrary block origins are safe.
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

    /** Legacy shelf API retained for compatibility probes. */
    public Slot next(int width, int height, int length) {
        validateDimensions(width, height, length);
        if (x > BORDER_CHUNK_BLOCKS
                && (long) x + width > BORDER_CHUNK_BLOCKS + MAX_ROW_WIDTH_BLOCKS) {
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
     * Pack plots into a compact rectangular field. Allocation rectangles are
     * measured in blocks, not rounded chunk counts:
     *
     *   allocation = schematic footprint + 1-block outline on both sides
     *                + 16-block street on the outside
     *
     * Therefore two neighboring outline edges have exactly 16 clear blocks
     * between them when their allocation rectangles touch. Larger gaps occur
     * only where the geometry of dissimilar rectangles leaves genuine space.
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

        // Keep the broad schematic role first, but keep separate land-use
        // families together within that role. In particular, OCEAN boats and
        // yachts must not be interspersed through ordinary BUILD assets.
        // catalogueOrder is retained as the stable iteration order inside
        // each type/context group; no random placement or re-numbering occurs.
        active.sort(Comparator
                .comparingInt((Request r) -> typeOrder(r.schematicType))
                .thenComparingInt(r -> contextOrder(r.context))
                .thenComparingInt(r -> r.catalogueOrder));

        long paddedArea = 0L;
        int widestActive = 1;
        for (Request request : active) {
            int allocationWidth = allocationExtent(request.width);
            int allocationLength = allocationExtent(request.length);
            widestActive = Math.max(widestActive, allocationWidth);
            paddedArea = Math.addExact(paddedArea,
                    Math.multiplyExact((long) allocationWidth, allocationLength));
        }

        /*
         * Keep every type/context family in its own rectangular band. A
         * single global MaxRects instance can fill a small vacancy left by
         * an earlier family with a later boat/build, which puts that asset
         * physically between unrelated groups even when the input list is
         * sorted. Each family is now packed independently, then its whole
         * used rectangle is moved as one contiguous band along Z.
         *
         * The allocation already contains the outline and the 16-block
         * road-clearance allowance, so adjacent group bands still retain the
         * same exact 16-block clear street between their outer outlines.
         */
        List<List<Request>> groups = new ArrayList<>();
        List<Request> currentGroup = null;
        int currentTypeOrder = Integer.MIN_VALUE;
        int currentContextOrder = Integer.MIN_VALUE;
        for (Request request : active) {
            int typeKey = typeOrder(request.schematicType);
            int contextKey = contextOrder(request.context);
            if (currentGroup == null || typeKey != currentTypeOrder || contextKey != currentContextOrder) {
                currentGroup = new ArrayList<>();
                groups.add(currentGroup);
                currentTypeOrder = typeKey;
                currentContextOrder = contextKey;
            }
            currentGroup.add(request);
        }

        List<Placement> placements = new ArrayList<>(requests.size());
        int maxX = 0;
        int groupOffsetZ = 0;
        for (List<Request> group : groups) {
            long groupArea = 0L;
            long groupHeight = 0L;
            int groupWidest = 1;
            for (Request request : group) {
                int allocationWidth = allocationExtent(request.width);
                int allocationLength = allocationExtent(request.length);
                groupWidest = Math.max(groupWidest, allocationWidth);
                groupArea = Math.addExact(groupArea,
                        Math.multiplyExact((long) allocationWidth, allocationLength));
                groupHeight = Math.addExact(groupHeight, allocationLength);
            }

            int groupWidth = Math.max(groupWidest,
                    Math.toIntExact((long) Math.ceil(Math.sqrt((double) groupArea) * 1.15)));
            int safeGroupHeight = Math.toIntExact(Math.min(Integer.MAX_VALUE - 1L, groupHeight));
            MaxRectsPacker groupPacker = new MaxRectsPacker(groupWidth, Math.max(1, safeGroupHeight));
            int usedGroupDepth = 0;

            for (Request request : group) {
                int allocationWidth = allocationExtent(request.width);
                int allocationLength = allocationExtent(request.length);
                int[] position = groupPacker.place(allocationWidth, allocationLength);
                if (position == null) {
                    throw new IllegalStateException("Could not allocate rectangular plot for "
                            + request.stableKey + " (" + allocationWidth + "x" + allocationLength + ")");
                }
                placements.add(new Placement(request, position[0],
                        Math.addExact(groupOffsetZ, position[1]),
                        allocationWidth, allocationLength));
                maxX = Math.max(maxX, position[0] + allocationWidth);
                usedGroupDepth = Math.max(usedGroupDepth, position[1] + allocationLength);
            }
            groupOffsetZ = Math.addExact(groupOffsetZ, usedGroupDepth);
        }

        int rowWidth = Math.max(widestActive,
                Math.toIntExact((long) Math.ceil(Math.sqrt((double) paddedArea) * 1.15)));
        int activeMaxX = maxX;
        int activeMaxZ = groupOffsetZ;
        // Reserved-plot vacancy/expansion stages update the overall maximum
        // extent after all populated type/context bands have been placed.
        int maxZ = activeMaxZ;

        emptyTemplates.sort(Comparator
                .comparingLong((Request r) ->
                        (long) allocationExtent(r.width) * allocationExtent(r.length)).reversed()
                .thenComparing(r -> safe(r.stableKey)));

        // First fit empty future-build plots into real vacancies in the
        // populated footprint. This does not widen any street clearance.
        MaxRectsPacker vacancyPacker = new MaxRectsPacker(
                Math.max(1, activeMaxX), Math.max(1, activeMaxZ));
        for (Placement placement : placements) {
            vacancyPacker.placeAt(placement.x, placement.z,
                    placement.allocationWidth, placement.allocationLength);
        }

        List<Request> remainingTemplates = new ArrayList<>();
        for (Request template : emptyTemplates) {
            int allocationWidth = allocationExtent(template.width);
            int allocationLength = allocationExtent(template.length);
            int[] position = vacancyPacker.place(allocationWidth, allocationLength);
            if (position == null) {
                remainingTemplates.add(template);
                continue;
            }
            placements.add(new Placement(template, position[0], position[1],
                    allocationWidth, allocationLength));
            maxX = Math.max(maxX, position[0] + allocationWidth);
            maxZ = Math.max(maxZ, position[1] + allocationLength);
        }

        // Expand only for the future-build plots that did not fit in genuine
        // vacancies. Rebuild the free-rectangle map with all existing claims
        // fixed in place, then append the remaining claims.
        if (!remainingTemplates.isEmpty()) {
            long combinedArea = paddedArea;
            int widestTemplate = 1;
            long remainingHeight = 0L;
            for (Request template : remainingTemplates) {
                int w = allocationExtent(template.width);
                int h = allocationExtent(template.length);
                widestTemplate = Math.max(widestTemplate, w);
                combinedArea = Math.addExact(combinedArea, Math.multiplyExact((long) w, h));
                remainingHeight = Math.addExact(remainingHeight, h);
            }
            int fillWidth = Math.max(Math.max(rowWidth, widestTemplate),
                    Math.toIntExact((long) Math.ceil(Math.sqrt((double) combinedArea) * 1.10)));
            long totalHeight = Math.addExact((long) activeMaxZ, remainingHeight);
            int fillHeight = Math.toIntExact(Math.min(Integer.MAX_VALUE - 1L, totalHeight));
            MaxRectsPacker expandedPacker = new MaxRectsPacker(fillWidth, Math.max(1, fillHeight));
            for (Placement placement : placements) {
                expandedPacker.placeAt(placement.x, placement.z,
                        placement.allocationWidth, placement.allocationLength);
            }
            for (Request template : remainingTemplates) {
                int allocationWidth = allocationExtent(template.width);
                int allocationLength = allocationExtent(template.length);
                int[] position = expandedPacker.place(allocationWidth, allocationLength);
                if (position == null) {
                    throw new IllegalStateException("Could not allocate reserved future plot "
                            + template.stableKey + " (" + allocationWidth + "x" + allocationLength + ")");
                }
                placements.add(new Placement(template, position[0], position[1],
                        allocationWidth, allocationLength));
                maxX = Math.max(maxX, position[0] + allocationWidth);
                maxZ = Math.max(maxZ, position[1] + allocationLength);
            }
        }

        int shiftX = -(maxX / 2);
        int shiftZ = -(maxZ / 2);
        List<Slot> result = new ArrayList<>(placements.size());
        for (Placement placement : placements) {
            Request request = placement.request;
            int blockX = Math.addExact(Math.addExact(placement.x, BORDER_BLOCKS), shiftX);
            int blockZ = Math.addExact(Math.addExact(placement.z, BORDER_BLOCKS), shiftZ);
            result.add(new Slot(blockX, blockZ,
                    request.width, request.height, request.length,
                    request, request.unclaimed));
        }
        return List.copyOf(result);
    }

    /** One-block plot outline on both sides plus one 16-block street. */
    private static int allocationExtent(int dimension) {
        return Math.addExact(dimension, Math.addExact(2 * BORDER_BLOCKS, GAP_BLOCKS));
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

    private static final class MaxRectsPacker {
        private final int width;
        private final int height;
        private final List<FreeRect> free = new ArrayList<>();

        MaxRectsPacker(int width, int height) {
            if (width < 1 || height < 1) throw new IllegalArgumentException("Invalid packing bounds");
            this.width = width;
            this.height = height;
            free.add(new FreeRect(0, 0, width, height));
        }

        int[] place(int rectWidth, int rectHeight) {
            FreeRect best = null;
            int bestShort = Integer.MAX_VALUE;
            int bestLong = Integer.MAX_VALUE;
            for (FreeRect candidate : free) {
                if (rectWidth > candidate.width || rectHeight > candidate.height) continue;
                int leftoverX = candidate.width - rectWidth;
                int leftoverZ = candidate.height - rectHeight;
                int shortSide = Math.min(leftoverX, leftoverZ);
                int longSide = Math.max(leftoverX, leftoverZ);
                // Bottom-left placement preserves row-local vacancies
                // under shorter plots for later empty-lot templates. Fit
                // scores only break ties at the same lower-left position.
                if (best == null || candidate.z < best.z
                        || candidate.z == best.z && candidate.x < best.x
                        || candidate.z == best.z && candidate.x == best.x && shortSide < bestShort
                        || candidate.z == best.z && candidate.x == best.x
                                && shortSide == bestShort && longSide < bestLong) {
                    best = candidate;
                    bestShort = shortSide;
                    bestLong = longSide;
                }
            }
            if (best == null) return null;
            int x = best.x;
            int z = best.z;
            placeAt(x, z, rectWidth, rectHeight);
            return new int[]{x, z};
        }

        void placeAt(int x, int z, int rectWidth, int rectHeight) {
            if (x < 0 || z < 0 || rectWidth < 1 || rectHeight < 1
                    || (long) x + rectWidth > width || (long) z + rectHeight > height) {
                throw new IllegalArgumentException("Placed rectangle is outside packing bounds");
            }
            FreeRect used = new FreeRect(x, z, rectWidth, rectHeight);
            List<FreeRect> split = new ArrayList<>(free.size() + 4);
            for (FreeRect candidate : free) {
                if (!candidate.intersects(used)) {
                    split.add(candidate);
                    continue;
                }
                if (used.x < candidate.right() && used.right() > candidate.x) {
                    if (used.z > candidate.z && used.z < candidate.bottom()) {
                        split.add(new FreeRect(candidate.x, candidate.z,
                                candidate.width, used.z - candidate.z));
                    }
                    if (used.bottom() < candidate.bottom()) {
                        split.add(new FreeRect(candidate.x, used.bottom(),
                                candidate.width, candidate.bottom() - used.bottom()));
                    }
                }
                if (used.z < candidate.bottom() && used.bottom() > candidate.z) {
                    if (used.x > candidate.x && used.x < candidate.right()) {
                        split.add(new FreeRect(candidate.x, candidate.z,
                                used.x - candidate.x, candidate.height));
                    }
                    if (used.right() < candidate.right()) {
                        split.add(new FreeRect(used.right(), candidate.z,
                                candidate.right() - used.right(), candidate.height));
                    }
                }
            }
            free.clear();
            free.addAll(split);
            pruneContained();
        }

        private void pruneContained() {
            boolean[] remove = new boolean[free.size()];
            for (int i = 0; i < free.size(); i++) {
                if (remove[i]) continue;
                for (int j = i + 1; j < free.size(); j++) {
                    if (remove[j]) continue;
                    FreeRect a = free.get(i);
                    FreeRect b = free.get(j);
                    if (a.contains(b)) {
                        remove[j] = true;
                    } else if (b.contains(a)) {
                        remove[i] = true;
                        break;
                    }
                }
            }
            for (int i = free.size() - 1; i >= 0; i--) {
                if (remove[i]) free.remove(i);
            }
        }
    }

    private static final class FreeRect {
        final int x;
        final int z;
        final int width;
        final int height;

        FreeRect(int x, int z, int width, int height) {
            this.x = x;
            this.z = z;
            this.width = width;
            this.height = height;
        }

        int right() { return x + width; }
        int bottom() { return z + height; }
        boolean intersects(FreeRect other) {
            return other.x < right() && other.right() > x
                    && other.z < bottom() && other.bottom() > z;
        }
        boolean contains(FreeRect other) {
            return other.x >= x && other.z >= z
                    && other.right() <= right() && other.bottom() <= bottom();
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
        final int x;
        final int z;
        final int allocationWidth;
        final int allocationLength;

        Placement(Request request, int x, int z, int allocationWidth, int allocationLength) {
            this.request = request;
            this.x = x;
            this.z = z;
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
