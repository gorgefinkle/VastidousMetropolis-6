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
        System.out.println("R50 schematic plot layout probe passed (" + slots.size() + " non-overlapping plots)");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
