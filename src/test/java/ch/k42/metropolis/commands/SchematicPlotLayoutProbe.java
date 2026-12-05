package ch.k42.metropolis.commands;

import ch.k42.metropolis.grid.urbanGrid.enums.ContextType;
import ch.k42.metropolis.grid.urbanGrid.enums.SchematicType;
import java.util.ArrayList;
import java.util.List;
import java.util.Comparator;
import java.util.Collections;
import java.util.Random;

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

        // Populated assets are grouped by schematic type, then primary
        // context. The original catalogue iteration order is retained inside
        // every group, and all FILLER assets remain after BUILD assets.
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
                new SchematicPlotLayout.Request("open-large", "family-empty", null, 128, 1, 128, true));
        List<SchematicPlotLayout.Slot> packed = new SchematicPlotLayout().pack(requests);
        require(packed.size() == requests.size(), "each populated plot and empty-lot template receives a slot");

        int activeCount = (int) requests.stream().filter(r -> !r.unclaimed).count();
        String[] expectedOrder = {"build-b", "build-a", "build-c", "build-ocean-boat",
                "filler-b", "filler-a"};
        for (int i = 0; i < activeCount; i++) {
            SchematicPlotLayout.Slot slot = packed.get(i);
            require(!slot.unclaimed, "all populated plots are placed before empty plots");
            require(slot.request.stableKey.equals(expectedOrder[i]),
                    "BUILD catalogue order comes first, followed by FILLER catalogue order");
        }
        require(packed.get(0).request.schematicType == SchematicType.BUILD
                && packed.get(4).request.schematicType == SchematicType.FILLER,
                "FILLER schematics form a separate group after BUILD");
        require(packed.get(3).request.context == ContextType.OCEAN
                        && packed.get(3).request.stableKey.equals("build-ocean-boat"),
                "OCEAN boats stay together after the urban BUILD context groups");
        assertContextBands(packed, activeCount, "fixture");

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

        // A short plot beside a taller plot leaves a real rectangle beneath
        // it. The empty plot must be fitted into that vacancy, not appended as
        // a separate faraway row.
        List<SchematicPlotLayout.Request> vacancyRequests = List.of(
                new SchematicPlotLayout.Request("a-thin-tall", "a-family", ContextType.RESIDENTIAL,
                        16, 20, 80, false),
                new SchematicPlotLayout.Request("b-wide-short", "b-family", ContextType.RESIDENTIAL,
                        32, 20, 32, false),
                new SchematicPlotLayout.Request("fill-pocket", "empty", null,
                        32, 1, 16, true));
        List<SchematicPlotLayout.Slot> vacancyPacked = new SchematicPlotLayout().pack(vacancyRequests);
        SchematicPlotLayout.Slot shortPlot = vacancyPacked.stream()
                .filter(slot -> "b-wide-short".equals(slot.request.stableKey)).findFirst().orElseThrow();
        SchematicPlotLayout.Slot pocket = vacancyPacked.stream()
                .filter(slot -> slot.unclaimed).findFirst().orElseThrow();
        int rowBottom = vacancyPacked.stream().filter(slot -> !slot.unclaimed)
                .mapToInt(slot -> slot.z + slot.length + 18)
                .max().orElseThrow();
        require(pocket.x >= shortPlot.x && pocket.z > shortPlot.z && pocket.z < rowBottom,
                "empty lot must occupy the under-height vacancy in the populated row");
        require(pocket.width > 0 && pocket.length > 0,
                "vacancy-filled empty lots retain valid block-space footprints");

        testNegotiatedGridStress();
        System.out.println("PASS GridRectangles Iteration 2: exact rectangles, type/context grouping, stable iteration order, one-chunk gaps and empty-lot vacancy fill");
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
            expected.sort(Comparator
                    .comparingInt((SchematicPlotLayout.Request r) -> r.schematicType == SchematicType.BUILD ? 0
                            : r.schematicType == SchematicType.FILLER ? 1
                            : r.schematicType == SchematicType.ROAD ? 2 : 3)
                    .thenComparingInt(r -> contextOrder(r.context))
                    .thenComparingInt(r -> r.catalogueOrder));

            List<SchematicPlotLayout.Slot> slots = new SchematicPlotLayout().pack(requests);
            require(slots.size() == requests.size(), "every stress schematic and reserved plot receives a slot");
            for (int i = 0; i < expected.size(); i++) {
                require(slots.get(i).request == expected.get(i),
                        "stress catalogue group/order is stable despite scrambled input, seed=" + seed + " index=" + i);
            }
            for (int i = expected.size(); i < slots.size(); i++) {
                require(slots.get(i).unclaimed, "all stress future-build plots follow every populated schematic");
            }
            assertContextBands(slots, expected.size(), "stress seed=" + seed);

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
     * Different schematic type/context families occupy separate Z bands.
     * This catches a small OCEAN boat being fitted into an earlier family's
     * leftover rectangle, which a sort-only test would miss.
     */
    private static void assertContextBands(List<SchematicPlotLayout.Slot> slots,
                                           int activeCount, String label) {
        List<String> keys = new ArrayList<>();
        List<int[]> bounds = new ArrayList<>();
        for (int i = 0; i < activeCount; i++) {
            SchematicPlotLayout.Slot slot = slots.get(i);
            String key = slot.request.schematicType.name() + "/" + contextOrder(slot.request.context);
            int index = keys.indexOf(key);
            int minZ = slot.z - SchematicPlotLayout.BORDER_BLOCKS;
            int maxZ = slot.z + slot.length + SchematicPlotLayout.BORDER_BLOCKS
                    + SchematicPlotLayout.GAP_BLOCKS;
            if (index < 0) {
                keys.add(key);
                bounds.add(new int[]{minZ, maxZ});
            } else {
                int[] range = bounds.get(index);
                range[0] = Math.min(range[0], minZ);
                range[1] = Math.max(range[1], maxZ);
            }
        }

        int previousEnd = Integer.MIN_VALUE;
        for (int i = 0; i < bounds.size(); i++) {
            int[] range = bounds.get(i);
            require(previousEnd <= range[0],
                    label + " type/context bands overlap: " + keys.get(i));
            previousEnd = range[1];
        }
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
