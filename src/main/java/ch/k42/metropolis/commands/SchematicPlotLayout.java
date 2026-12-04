package ch.k42.metropolis.commands;

import ch.k42.metropolis.grid.urbanGrid.enums.ContextType;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Two-dimensional, near-square plot catalogue layout. Active plots are grouped
 * by primary context and then by CONFIG identity so a schematic family and its
 * authored variants stay adjacent. Every plot has a one-block slab border and
 * exactly one chunk of clear space between neighbouring border rings.
 *
 * The legacy next() shelf API remains for the older isolated layout probe;
 * catalogue generation uses pack() so it is centered around the world origin
 * and occupies both positive and negative X/Z coordinates.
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
     * Packs a complete catalogue into a centered, approximately square
     * footprint. The request order is intentionally not trusted: context,
     * variant-family and stable source identity determine the placement order.
     */
    public List<Slot> pack(List<Request> requests) {
        if (requests == null || requests.isEmpty()) {
            throw new IllegalArgumentException("At least one plot request is required");
        }
        List<Request> ordered = new ArrayList<>(requests);
        for (Request request : ordered) {
            if (request == null) throw new IllegalArgumentException("Null plot request");
            validateDimensions(request.width, request.height, request.length);
        }
        ordered.sort(Comparator
                .comparingInt((Request r) -> r.unclaimed || r.context == null
                        ? Integer.MAX_VALUE : r.context.ordinal())
                .thenComparing(r -> r.unclaimed ? "~~UNCLAIMED~~" : safe(r.variantKey))
                .thenComparingLong(r -> (long) r.width * r.length)
                .thenComparing(r -> safe(r.stableKey)));

        long area = 0L;
        long widestOuterPlot = 0L;
        for (Request request : ordered) {
            long outerWidth = Math.addExact((long) request.width, 2L * BORDER_BLOCKS);
            long outerLength = Math.addExact((long) request.length, 2L * BORDER_BLOCKS);
            widestOuterPlot = Math.max(widestOuterPlot, outerWidth);
            long contribution = Math.multiplyExact(
                    Math.addExact(outerWidth, GAP_BLOCKS),
                    Math.addExact(outerLength, GAP_BLOCKS));
            area = Math.addExact(area, contribution);
        }
        long suggested = (long) Math.ceil(Math.sqrt((double) area) * 1.20);
        // Let the catalogue size decide the row width. A fixed wide minimum
        // made small catalogues collapse into one east-west strip; fitting
        // roughly sqrt(total area) naturally creates rows in both axes.
        int rowWidth = roundUp16((int) Math.min(Integer.MAX_VALUE - 32L,
                Math.max(widestOuterPlot, suggested)));

        List<Slot> result = new ArrayList<>(ordered.size());
        int cursorX = 0;
        int cursorZ = 0;
        int rowDepth = 0;
        int maxX = 0;
        int maxZ = 0;
        for (Request request : ordered) {
            int outerWidth = Math.addExact(request.width, 2 * BORDER_BLOCKS);
            int outerLength = Math.addExact(request.length, 2 * BORDER_BLOCKS);
            if (cursorX > 0 && (long) cursorX + outerWidth > rowWidth) {
                cursorZ = Math.addExact(cursorZ, Math.addExact(rowDepth, GAP_BLOCKS));
                cursorX = 0;
                rowDepth = 0;
            }

            int outerX = cursorX;
            int outerZ = cursorZ;
            result.add(new Slot(
                    Math.addExact(outerX, BORDER_BLOCKS),
                    Math.addExact(outerZ, BORDER_BLOCKS),
                    request.width, request.height, request.length, request, request.unclaimed));

            cursorX = Math.addExact(cursorX, Math.addExact(outerWidth, GAP_BLOCKS));
            rowDepth = Math.max(rowDepth, outerLength);
            maxX = Math.max(maxX, Math.addExact(outerX, outerWidth));
            maxZ = Math.max(maxZ, Math.addExact(outerZ, outerLength));
        }

        // Center both axes so the completed catalogue occupies all four
        // quadrants around spawn instead of growing away in one direction.
        int shiftX = -(maxX / 2);
        int shiftZ = -(maxZ / 2);
        List<Slot> centered = new ArrayList<>(result.size());
        for (Slot slot : result) {
            centered.add(new Slot(
                    Math.addExact(slot.x, shiftX),
                    Math.addExact(slot.z, shiftZ),
                    slot.width, slot.height, slot.length,
                    slot.request, slot.unclaimed));
        }
        return List.copyOf(centered);
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private static int roundUp16(int value) {
        return Math.multiplyExact(Math.floorDiv(Math.addExact(value, 15), 16), 16);
    }

    private static void validateDimensions(int width, int height, int length) {
        if (width < 1 || height < 1 || length < 1) {
            throw new IllegalArgumentException("Schematic dimensions must be positive");
        }
    }

    /** Metadata used only for deterministic packing; it does not retain a clipboard. */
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
