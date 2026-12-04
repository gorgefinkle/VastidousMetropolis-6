package ch.k42.metropolis.commands;

import java.util.ArrayList;
import java.util.List;

public final class SchematicPlotLayoutProbe {
    public static void main(String[] args) {
        SchematicPlotLayout layout = new SchematicPlotLayout();
        List<SchematicPlotLayout.Slot> slots = new ArrayList<>();

        SchematicPlotLayout.Slot a = layout.next(20, 12, 30);
        SchematicPlotLayout.Slot b = layout.next(40, 18, 12);
        require(a.x == 16 && a.z == 16, "first plot starts inside the border");
        require(b.x - (a.x + a.width) == 16, "same-row plots have exactly one chunk between them");
        slots.add(a);
        slots.add(b);

        SchematicPlotLayout.Slot c = layout.next(480, 20, 24);
        SchematicPlotLayout.Slot d = layout.next(32, 10, 18);
        require(d.x == SchematicPlotLayout.BORDER_BLOCKS, "wrapped row restarts at border");
        require(d.z - (c.z + c.length) == 16, "rows keep one chunk between their deepest footprints");
        slots.add(c);
        slots.add(d);

        SchematicPlotLayout.Slot oversized = layout.next(900, 30, 70);
        SchematicPlotLayout.Slot afterOversized = layout.next(12, 8, 12);
        require(afterOversized.z - (oversized.z + oversized.length) == 16, "oversized plots remain isolated");
        slots.add(oversized);
        slots.add(afterOversized);

        // Exercise many irregular footprints, including single-chunk and
        // wider-than-row-limit schematics. Every pair must retain at least
        // the configured clear gap in X or Z; no pair may overlap.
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
            slots.add(layout.next(width, height, length));
        }

        for (int i = 0; i < slots.size(); i++) {
            SchematicPlotLayout.Slot left = slots.get(i);
            require(left.x >= SchematicPlotLayout.BORDER_BLOCKS, "plot stays inside west border");
            require(left.z >= SchematicPlotLayout.BORDER_BLOCKS, "plot stays inside north border");
            require(left.width > 0 && left.length > 0, "plot dimensions stay positive");
            for (int j = i + 1; j < slots.size(); j++) {
                SchematicPlotLayout.Slot right = slots.get(j);
                boolean clearInX = (long) left.x + left.width + SchematicPlotLayout.GAP_BLOCKS <= right.x
                        || (long) right.x + right.width + SchematicPlotLayout.GAP_BLOCKS <= left.x;
                boolean clearInZ = (long) left.z + left.length + SchematicPlotLayout.GAP_BLOCKS <= right.z
                        || (long) right.z + right.length + SchematicPlotLayout.GAP_BLOCKS <= left.z;
                require(clearInX || clearInZ, "plots " + i + " and " + j + " overlap or lose the 16-block gap");
            }
        }

        boolean overflowRejected = false;
        try {
            layout.next(Integer.MAX_VALUE, 1, 1);
        } catch (ArithmeticException expected) {
            overflowRejected = true;
        }

        require(overflowRejected, "coordinate overflow is rejected instead of wrapping into existing plots");

        // R52: context first, exact CONFIG-family key second. This keeps
        // directional/size variants of one authored family together.
        List<SchematicPlotLayout.Request> requests = List.of(
                new SchematicPlotLayout.Request("res-b", "family-b", ch.k42.metropolis.grid.urbanGrid.enums.ContextType.RESIDENTIAL, 40, 20, 32, false),
                new SchematicPlotLayout.Request("farm-a", "family-farm", ch.k42.metropolis.grid.urbanGrid.enums.ContextType.FARM, 64, 30, 48, false),
                new SchematicPlotLayout.Request("res-a-large", "family-a", ch.k42.metropolis.grid.urbanGrid.enums.ContextType.RESIDENTIAL, 64, 24, 48, false),
                new SchematicPlotLayout.Request("open-small", "UNCLAIMED", null, 16, 1, 16, true),
                new SchematicPlotLayout.Request("res-a-small", "family-a", ch.k42.metropolis.grid.urbanGrid.enums.ContextType.RESIDENTIAL, 16, 20, 16, false),
                new SchematicPlotLayout.Request("park-a", "family-park", ch.k42.metropolis.grid.urbanGrid.enums.ContextType.PARK, 96, 30, 64, false),
                new SchematicPlotLayout.Request("open-large", "UNCLAIMED", null, 128, 1, 128, true),
                new SchematicPlotLayout.Request("res-c", "family-c", ch.k42.metropolis.grid.urbanGrid.enums.ContextType.RESIDENTIAL, 32, 24, 16, false));
        List<SchematicPlotLayout.Slot> packed = new SchematicPlotLayout().pack(requests);
        require(packed.size() == requests.size(), "every active and reserved plot receives one slot");

        int priorContext = -1;
        int familyAFirst = -1;
        int familyALast = -1;
        for (int i = 0; i < packed.size(); i++) {
            SchematicPlotLayout.Slot slot = packed.get(i);
            require(slot.x < 0 || slot.x + slot.width > 0, "centered layout spans negative and positive X");
            require(slot.z < 0 || slot.z + slot.length > 0, "centered layout spans negative and positive Z");
            int context = slot.unclaimed || slot.request.context == null
                    ? Integer.MAX_VALUE : slot.request.context.ordinal();
            require(context >= priorContext, "context groups are packed contiguously in enum order");
            priorContext = context;
            if (!slot.unclaimed && "family-a".equals(slot.request.variantKey)) {
                if (familyAFirst < 0) familyAFirst = i;
                familyALast = i;
            }
        }
        require(familyAFirst >= 0 && familyALast - familyAFirst == 1,
                "same-context variants of one CONFIG family are adjacent");

        for (int i = 0; i < packed.size(); i++) {
            SchematicPlotLayout.Slot left = packed.get(i);
            for (int j = i + 1; j < packed.size(); j++) {
                SchematicPlotLayout.Slot right = packed.get(j);
                boolean clearX = (long) left.x + left.width + 18L <= right.x
                        || (long) right.x + right.width + 18L <= left.x;
                boolean clearZ = (long) left.z + left.length + 18L <= right.z
                        || (long) right.z + right.length + 18L <= left.z;
                require(clearX || clearZ, "plot outlines retain exactly at least 16 clear blocks between their slab rings");
            }
        }

        int minX = packed.stream().mapToInt(s -> s.x - 1).min().orElseThrow();
        int maxX = packed.stream().mapToInt(s -> s.x + s.width).max().orElseThrow();
        int minZ = packed.stream().mapToInt(s -> s.z - 1).min().orElseThrow();
        int maxZ = packed.stream().mapToInt(s -> s.z + s.length).max().orElseThrow();
        require(minX < 0 && maxX > 0 && minZ < 0 && maxZ > 0,
                "catalogue must be centered around spawn and spread into all four directions");
        require(packed.stream().anyMatch(s -> s.unclaimed), "mixed-size future-build lots are retained as unclaimed plots");
        System.out.println("R52 centered context-grouped plot layout probe passed");
        System.out.println("R50 schematic plot layout probe passed (" + slots.size() + " non-overlapping plots)");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
