package ch.k42.metropolis.commands;

import ch.k42.metropolis.grid.urbanGrid.enums.ContextType;
import ch.k42.metropolis.grid.urbanGrid.enums.SchematicType;
import java.util.ArrayList;
import java.util.List;
import java.util.Comparator;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Random;
import java.util.Set;

public final class SchematicPlotLayoutProbe {
    public static void main(String[] args) {
        SchematicPlotLayout layout = new SchematicPlotLayout();
        List<SchematicPlotLayout.Slot> legacy = new ArrayList<>();

        SchematicPlotLayout.Slot a = layout.next(20, 12, 30);
        SchematicPlotLayout.Slot b = layout.next(40, 18, 12);
        require(a.x == 16 && a.z == 16, "legacy shelf API starts inside its border");
        require(b.x - (a.x + a.width) == 16, "legacy shelf keeps its historical one-chunk gap");
        legacy.add(a);
        legacy.add(b);

        SchematicPlotLayout.Slot c = layout.next(480, 20, 24);
        SchematicPlotLayout.Slot d = layout.next(32, 10, 18);
        require(d.x == SchematicPlotLayout.BORDER_CHUNK_BLOCKS, "legacy wrapped row restarts at its historical origin");
        require(d.z - (c.z + c.length) == 16, "legacy rows keep one chunk between footprints");
        legacy.add(c);
        legacy.add(d);

        SchematicPlotLayout.Slot oversized = layout.next(900, 30, 70);
        SchematicPlotLayout.Slot afterOversized = layout.next(12, 8, 12);
        require(afterOversized.z - (oversized.z + oversized.length) == 16, "legacy oversized plots remain isolated");
        legacy.add(oversized);
        legacy.add(afterOversized);

        for (int i = 0; i < 160; i++) {
            int width = switch (i % 11) {
                case 0 -> 1;
                case 1 -> 16;
                case 2 -> 31;
                case 3 -> 64;
                case 4 -> 127;
                case 5 -> 256;
                case 6 -> 511;
                case 7 -> 512;
                case 8 -> 513;
                case 9 -> 900;
                default -> 17 + ((i * 73) % 430);
            };
            int length = 1 + ((i * 47) % 173);
            int height = 1 + ((i * 19) % 64);
            legacy.add(layout.next(width, height, length));
        }

        for (int i = 0; i < legacy.size(); i++) {
            SchematicPlotLayout.Slot left = legacy.get(i);
            require(left.x >= SchematicPlotLayout.BORDER_BLOCKS, "legacy plot stays inside west border");
            require(left.z >= SchematicPlotLayout.BORDER_BLOCKS, "legacy plot stays inside north border");
            require(left.width > 0 && left.length > 0, "legacy plot dimensions stay positive");
            for (int j = i + 1; j < legacy.size(); j++) {
                SchematicPlotLayout.Slot right = legacy.get(j);
                boolean clearInX = (long) left.x + left.width + SchematicPlotLayout.GAP_BLOCKS <= right.x
                        || (long) right.x + right.width + SchematicPlotLayout.GAP_BLOCKS <= left.x;
                boolean clearInZ = (long) left.z + left.length + SchematicPlotLayout.GAP_BLOCKS <= right.z
                        || (long) right.z + right.length + SchematicPlotLayout.GAP_BLOCKS <= left.z;
                require(clearInX || clearInZ, "legacy plots overlap or lose their clear gap");
            }
        }

        boolean overflowRejected = false;
        try {
            layout.next(Integer.MAX_VALUE, 1, 1);
        } catch (ArithmeticException expected) {
            overflowRejected = true;
        }
        require(overflowRejected, "legacy coordinate overflow is rejected");

        // BUILD districts are separate side-by-side columns. CONFIG variants
        // form compact clusters inside their district; FILLER, ROAD and
        // HIGHWAY each get their own additional column.
        List<SchematicPlotLayout.Request> requests = List.of(
                new SchematicPlotLayout.Request("filler-b", "family-b", ContextType.RESIDENTIAL,
                        SchematicType.FILLER, 16, 20, 16, false, 3),
                new SchematicPlotLayout.Request("build-b", "family-b", ContextType.RESIDENTIAL,
                        SchematicType.BUILD, 40, 20, 32, false, 2),
                new SchematicPlotLayout.Request("build-a", "family-a", ContextType.FARM,
                        SchematicType.BUILD, 64, 30, 48, false, 0),
                new SchematicPlotLayout.Request("open-small", "family-empty", null, 16, 1, 16, true),
                new SchematicPlotLayout.Request("filler-a", "family-a", ContextType.RESIDENTIAL,
                        SchematicType.FILLER, 16, 20, 16, false, 4),
                new SchematicPlotLayout.Request("build-c", "family-c", ContextType.PARK,
                        SchematicType.BUILD, 96, 30, 64, false, 1),
                new SchematicPlotLayout.Request("build-ocean-boat", "family-ocean", ContextType.OCEAN,
                        SchematicType.BUILD, 80, 24, 40, false, 5),
                new SchematicPlotLayout.Request("build-b-rotated", "family-b", ContextType.RESIDENTIAL,
                        SchematicType.BUILD, 40, 20, 32, false, 6),
                new SchematicPlotLayout.Request("build-b-other", "family-d", ContextType.RESIDENTIAL,
                        SchematicType.BUILD, 48, 20, 32, false, 4),
                new SchematicPlotLayout.Request("road-a", "road-family", ContextType.STREET,
                        SchematicType.ROAD, 32, 8, 16, false, 8),
                new SchematicPlotLayout.Request("road-b", "road-family", ContextType.FOREST,
                        SchematicType.ROAD, 32, 8, 16, false, 9),
                new SchematicPlotLayout.Request("highway-a", "highway-family", ContextType.HIGHWAY,
                        SchematicType.HIGHWAY, 64, 8, 16, false, 10),
                new SchematicPlotLayout.Request("highway-b", "highway-family", ContextType.PARK,
                        SchematicType.HIGHWAY, 64, 8, 16, false, 11),
                new SchematicPlotLayout.Request("open-large", "family-empty", null, 128, 1, 128, true));
        SchematicPlotLayout.Plan fullPlan = new SchematicPlotLayout().plan(requests);
        List<SchematicPlotLayout.Slot> packed = fullPlan.slots;
        require(packed.size() == requests.size(), "each populated plot and empty-lot template receives a slot");
        require(fullPlan.widthChunks() > 0 && fullPlan.depthChunks() > 0,
                "the full rectangular plotworld must have explicit positive chunk dimensions");

        int activeCount = (int) requests.stream().filter(r -> !r.unclaimed).count();
        String[] expectedOrder = {"build-b", "build-b-rotated", "build-b-other",
                "build-a", "build-c", "build-ocean-boat",
                "filler-b", "filler-a", "road-a", "road-b", "highway-a", "highway-b"};
        for (int i = 0; i < activeCount; i++) {
            SchematicPlotLayout.Slot slot = packed.get(i);
            require(!slot.unclaimed, "all populated plots are placed before empty plots");
            require(slot.request.stableKey.equals(expectedOrder[i]),
                    "district/category and variant-family order is stable");
        }
        require(packed.get(0).request.schematicType == SchematicType.BUILD
                && packed.get(6).request.schematicType == SchematicType.FILLER
                && packed.get(8).request.schematicType == SchematicType.ROAD
                && packed.get(10).request.schematicType == SchematicType.HIGHWAY,
                "BUILD districts, FILLER, ROAD and HIGHWAY each receive their own major group");
        require(packed.get(5).request.context == ContextType.OCEAN
                        && packed.get(5).request.stableKey.equals("build-ocean-boat"),
                "OCEAN builds remain in their own district group");
        assertMajorGroupColumns(packed, activeCount, "fixture");
        assertVariantFamiliesContiguous(packed, activeCount, "fixture");
        assertVariantFamilyClusters(packed, activeCount, "fixture");
        require(packed.get(0).x < packed.get(6).x
                        && packed.get(6).x < packed.get(8).x
                        && packed.get(8).x < packed.get(10).x,
                "BUILD districts, FILLER, ROAD and HIGHWAY must occupy separate columns across the world");

        int emptyCount = 0;
        int minX = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxZ = Integer.MIN_VALUE;
        for (int i = 0; i < packed.size(); i++) {
            SchematicPlotLayout.Slot left = packed.get(i);
            require(left.width > 0 && left.length > 0,
                    "block-space plot origins retain positive rectangular footprints");
            require(Math.floorMod(left.x, 16) == 0 && Math.floorMod(left.z, 16) == 0,
                    "every packed schematic origin must be aligned to the 16-block chunk grid");
            if (left.unclaimed) emptyCount++;
            minX = Math.min(minX, left.x - 1);
            maxX = Math.max(maxX, left.x + left.width);
            minZ = Math.min(minZ, left.z - 1);
            maxZ = Math.max(maxZ, left.z + left.length);
            for (int j = i + 1; j < packed.size(); j++) {
                SchematicPlotLayout.Slot right = packed.get(j);
                boolean clearX = (long) left.x + left.width + 18L <= right.x
                        || (long) right.x + right.width + 18L <= left.x;
                boolean clearZ = (long) left.z + left.length + 18L <= right.z
                        || (long) right.z + right.length + 18L <= left.z;
                require(clearX || clearZ,
                        "all plots must retain their one-block outlines plus a full 16-block street");
            }
        }
        require(emptyCount == 2, "both empty-lot templates are retained");
        require(minX < 0 && maxX > 0 && minZ < 0 && maxZ > 0,
                "the final populated-plus-empty layout is centered on whole chunk coordinates");
        int minPlotX = packed.stream().mapToInt(slot -> slot.x).min().orElseThrow();
        int maxPlotX = packed.stream().mapToInt(slot -> slot.x + slot.width).max().orElseThrow();
        int minPlotZ = packed.stream().mapToInt(slot -> slot.z).min().orElseThrow();
        int maxPlotZ = packed.stream().mapToInt(slot -> slot.z + slot.length).max().orElseThrow();
        int westMarginBlocks = minPlotX - fullPlan.minChunkX * 16;
        int eastMarginBlocks = (fullPlan.maxChunkX + 1) * 16 - maxPlotX;
        int northMarginBlocks = minPlotZ - fullPlan.minChunkZ * 16;
        int southMarginBlocks = (fullPlan.maxChunkZ + 1) * 16 - maxPlotZ;
        require(westMarginBlocks >= 16 && eastMarginBlocks >= 16
                        && northMarginBlocks >= 16 && southMarginBlocks >= 16,
                "the full municipal ground must extend at least one chunk beyond the outermost bespoke plot footprints");
        long fullChunkCount = (long) fullPlan.widthChunks() * fullPlan.depthChunks();
        require(fullChunkCount == (long) (fullPlan.maxChunkX - fullPlan.minChunkX + 1)
                        * (fullPlan.maxChunkZ - fullPlan.minChunkZ + 1),
                "full plotworld bounds must describe one continuous rectangle with no missing chunks");
        for (SchematicPlotLayout.Slot slot : packed) {
            require(fullPlan.containsChunk(Math.floorDiv(slot.x, 16), Math.floorDiv(slot.z, 16))
                            && fullPlan.containsChunk(Math.floorDiv(slot.x + slot.width - 1, 16),
                                    Math.floorDiv(slot.z + slot.length - 1, 16)),
                    "the full rectangle of every bespoke asset plot must be inside the established municipal grid");
        }

        // Future lots form their own final column after populated district
        // and support-category columns, rather than filling their gaps.
        List<SchematicPlotLayout.Request> vacancyRequests = List.of(
                new SchematicPlotLayout.Request("a-thin-tall", "a-family", ContextType.RESIDENTIAL,
                        16, 20, 80, false),
                new SchematicPlotLayout.Request("b-wide-short", "b-family", ContextType.RESIDENTIAL,
                        32, 20, 32, false),
                new SchematicPlotLayout.Request("fill-pocket", "empty", null,
                        32, 1, 16, true));
        List<SchematicPlotLayout.Slot> vacancyPacked = new SchematicPlotLayout().pack(vacancyRequests);
        SchematicPlotLayout.Slot pocket = vacancyPacked.stream()
                .filter(slot -> slot.unclaimed).findFirst().orElseThrow();
        int populatedEnd = vacancyPacked.stream().filter(slot -> !slot.unclaimed)
                .mapToInt(slot -> slot.x + slot.width + 1)
                .max().orElseThrow();
        require(pocket.x - 1 - populatedEnd >= SchematicPlotLayout.GROUP_GAP_CHUNKS * 16 - 1,
                "unclaimed plots must remain in a separate final column beyond populated districts");
        require(pocket.width > 0 && pocket.length > 0,
                "isolated empty lots retain valid block-space footprints");

        testNegotiatedGridStress();
        System.out.println("PASS GridRectangles Iteration 2: full rectangular grid first, side-by-side district/category columns, bespoke asset plots and clustered CONFIG variants");
        System.out.println("PASS GridRectangles Iteration 2: deterministic randomized rectangular-grid stress (5 seeds × 96 schematic templates)");
        System.out.println("PASS legacy plot shelf probe (" + legacy.size() + " plots)");
    }

    private static void testNegotiatedGridStress() {
        for (int seed = 0; seed < 5; seed++) {
            Random random = new Random(0x53A11L + seed);
            List<SchematicPlotLayout.Request> requests = new ArrayList<>();
            List<SchematicPlotLayout.Request> expected = new ArrayList<>();
            for (int i = 0; i < 96; i++) {
                SchematicType type = i < 64 ? SchematicType.BUILD
                        : i < 84 ? SchematicType.FILLER
                        : i < 91 ? SchematicType.ROAD : SchematicType.HIGHWAY;
                int width = 1 + random.nextInt(480);
                int length = 1 + random.nextInt(480);
                int height = 1 + random.nextInt(96);
                ContextType context = ContextType.values()[random.nextInt(ContextType.values().length)];
                SchematicPlotLayout.Request request = new SchematicPlotLayout.Request(
                        "stress-" + seed + "-" + i,
                        "md5-family-" + random.nextInt(12),
                        context, type, width, height, length, false, i);
                requests.add(request);
                expected.add(request);
            }
            for (int i = 0; i < 12; i++) {
                int widthChunks = 1 + random.nextInt(5);
                int lengthChunks = 1 + random.nextInt(5);
                requests.add(new SchematicPlotLayout.Request(
                        "stress-open-" + seed + "-" + i, "OPEN", null,
                        widthChunks * 16, 1, lengthChunks * 16, true));
            }

            // Deliberately scramble the incoming list. The explicit type/order
            // fields, not the cache hash or collection insertion accident,
            // must determine catalogue placement.
            Collections.shuffle(requests, random);
            Map<String, Integer> firstVariantOrder = new HashMap<>();
            for (SchematicPlotLayout.Request request : expected) {
                String familyKey = majorGroupKey(request) + "/" + variantFamilyKey(request);
                firstVariantOrder.merge(familyKey, request.catalogueOrder, Math::min);
            }
            expected.sort(Comparator
                    .comparingInt((SchematicPlotLayout.Request r) -> typeOrder(r.schematicType))
                    .thenComparingInt(SchematicPlotLayoutProbe::groupContextOrder)
                    .thenComparingInt(r -> firstVariantOrder.get(majorGroupKey(r) + "/" + variantFamilyKey(r)))
                    .thenComparingInt(r -> r.catalogueOrder)
                    .thenComparing(r -> r.stableKey));

            SchematicPlotLayout.Plan stressPlan = new SchematicPlotLayout().plan(requests);
            List<SchematicPlotLayout.Slot> slots = stressPlan.slots;
            require(slots.size() == requests.size(), "every stress schematic and reserved plot receives a slot");
            require(stressPlan.widthChunks() > 0 && stressPlan.depthChunks() > 0,
                    "each randomized layout must expose complete rectangular world bounds");
            for (int i = 0; i < expected.size(); i++) {
                require(slots.get(i).request == expected.get(i),
                        "stress catalogue group/order is stable despite scrambled input, seed=" + seed + " index=" + i);
            }
            for (int i = expected.size(); i < slots.size(); i++) {
                require(slots.get(i).unclaimed, "all stress future-build plots follow every populated schematic");
            }
            assertMajorGroupColumns(slots, expected.size(), "stress seed=" + seed);
            assertVariantFamiliesContiguous(slots, expected.size(), "stress seed=" + seed);
            assertVariantFamilyClusters(slots, expected.size(), "stress seed=" + seed);
            for (SchematicPlotLayout.Slot slot : slots) {
                require(stressPlan.containsChunk(Math.floorDiv(slot.x, 16), Math.floorDiv(slot.z, 16))
                                && stressPlan.containsChunk(Math.floorDiv(slot.x + slot.width - 1, 16),
                                        Math.floorDiv(slot.z + slot.length - 1, 16)),
                        "every randomized plot footprint must be placed inside the predefined full grid");
            }

            for (int i = 0; i < slots.size(); i++) {
                SchematicPlotLayout.Slot a = slots.get(i);
                require(a.width > 0 && a.length > 0,
                        "stress plot origins remain valid block-space coordinates");
                require(Math.floorMod(a.x, 16) == 0 && Math.floorMod(a.z, 16) == 0,
                        "stress schematic origins must remain chunk aligned, seed=" + seed);
                for (int j = i + 1; j < slots.size(); j++) {
                    SchematicPlotLayout.Slot b = slots.get(j);
                    boolean clearX = (long) a.x + a.width + 18L <= b.x
                            || (long) b.x + b.width + 18L <= a.x;
                    boolean clearZ = (long) a.z + a.length + 18L <= b.z
                            || (long) b.z + b.length + 18L <= a.z;
                    require(clearX || clearZ,
                            "randomized plot rectangles overlap or violate the one-chunk-plus-outline clearance");
                }
            }
        }
    }

    /**
     * Each BUILD district and each non-BUILD category occupies its own X
     * column. The column ranges must be ordered and separated by three chunks.
     */
    private static void assertMajorGroupColumns(List<SchematicPlotLayout.Slot> slots,
                                                int activeCount, String label) {
        Map<String, int[]> bounds = new LinkedHashMap<>();
        for (int i = 0; i < activeCount; i++) {
            SchematicPlotLayout.Slot slot = slots.get(i);
            String key = majorGroupKey(slot.request);
            int minX = slot.x - SchematicPlotLayout.BORDER_BLOCKS;
            int maxX = slot.x + slot.width + SchematicPlotLayout.BORDER_BLOCKS;
            int[] range = bounds.get(key);
            if (range == null) bounds.put(key, new int[]{minX, maxX});
            else {
                range[0] = Math.min(range[0], minX);
                range[1] = Math.max(range[1], maxX);
            }
        }

        int previousEnd = Integer.MIN_VALUE;
        for (Map.Entry<String, int[]> entry : bounds.entrySet()) {
            int[] range = entry.getValue();
            if (previousEnd != Integer.MIN_VALUE) {
                require(range[0] - previousEnd >= SchematicPlotLayout.GROUP_GAP_CHUNKS * 16 - 1,
                        label + " major groups are not separate side-by-side columns: " + entry.getKey());
            }
            previousEnd = range[1];
        }
    }

    /** Members sharing one CONFIG variant key must form one continuous sub-group. */
    private static void assertVariantFamiliesContiguous(List<SchematicPlotLayout.Slot> slots,
                                                        int activeCount, String label) {
        Map<String, Set<String>> closedFamilies = new HashMap<>();
        String previousMajor = null;
        String previousFamily = null;
        for (int i = 0; i < activeCount; i++) {
            SchematicPlotLayout.Request request = slots.get(i).request;
            String major = majorGroupKey(request);
            String family = variantFamilyKey(request);
            if (!major.equals(previousMajor)) {
                previousMajor = major;
                previousFamily = family;
                continue;
            }
            if (!family.equals(previousFamily)) {
                closedFamilies.computeIfAbsent(major, ignored -> new HashSet<>()).add(previousFamily);
                require(!closedFamilies.get(major).contains(family),
                        label + " variant family was split into multiple sub-groups: " + family);
                previousFamily = family;
            }
        }
    }

    /** Variant families share one Z cluster and remain separated from adjacent families. */
    private static void assertVariantFamilyClusters(List<SchematicPlotLayout.Slot> slots,
                                                    int activeCount, String label) {
        Map<String, int[]> bounds = new LinkedHashMap<>();
        Map<String, String> majorByFamily = new LinkedHashMap<>();
        for (int i = 0; i < activeCount; i++) {
            SchematicPlotLayout.Slot slot = slots.get(i);
            String major = majorGroupKey(slot.request);
            String family = major + "/" + variantFamilyKey(slot.request);
            int minZ = slot.z - SchematicPlotLayout.BORDER_BLOCKS;
            int maxZ = slot.z + slot.length + SchematicPlotLayout.BORDER_BLOCKS;
            int[] range = bounds.get(family);
            if (range == null) {
                bounds.put(family, new int[]{minZ, maxZ});
                majorByFamily.put(family, major);
            } else {
                range[0] = Math.min(range[0], minZ);
                range[1] = Math.max(range[1], maxZ);
            }
        }

        Map<String, Integer> previousFamily = new HashMap<>();
        for (Map.Entry<String, int[]> entry : bounds.entrySet()) {
            String major = majorByFamily.get(entry.getKey());
            Integer previousEnd = previousFamily.put(major, entry.getValue()[1]);
            if (previousEnd != null) {
                require(entry.getValue()[0] - previousEnd >= SchematicPlotLayout.VARIANT_GROUP_GAP_CHUNKS * 16 - 1,
                        label + " CONFIG variant families are not separate local clusters: " + entry.getKey());
            }
        }
    }

    private static String majorGroupKey(SchematicPlotLayout.Request request) {
        int context = request.schematicType == SchematicType.BUILD ? contextOrder(request.context) : Integer.MIN_VALUE;
        return request.schematicType.name() + "/" + context;
    }

    private static String variantFamilyKey(SchematicPlotLayout.Request request) {
        return request.variantKey == null || request.variantKey.isBlank()
                ? "S:" + request.stableKey : "V:" + request.variantKey;
    }

    private static int typeOrder(SchematicType type) {
        if (type == SchematicType.BUILD) return 0;
        if (type == SchematicType.FILLER) return 1;
        if (type == SchematicType.ROAD) return 2;
        if (type == SchematicType.HIGHWAY) return 3;
        return type == null ? Integer.MAX_VALUE : 4 + type.ordinal();
    }

    private static int groupContextOrder(SchematicPlotLayout.Request request) {
        return request.schematicType == SchematicType.BUILD ? contextOrder(request.context) : Integer.MIN_VALUE;
    }

    private static int contextOrder(ContextType context) {
        if (context == null || context == ContextType.UNDEFINED
                || context == ContextType.DENSERESIDENTIAL_PRIMARY) {
            return Integer.MAX_VALUE;
        }
        return context.ordinal();
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
