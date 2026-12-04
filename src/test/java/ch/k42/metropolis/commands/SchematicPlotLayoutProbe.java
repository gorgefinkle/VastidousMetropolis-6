package ch.k42.metropolis.commands;

public final class SchematicPlotLayoutProbe {
    public static void main(String[] args) {
        SchematicPlotLayout layout = new SchematicPlotLayout();
        SchematicPlotLayout.Slot a = layout.next(20, 12, 30);
        SchematicPlotLayout.Slot b = layout.next(40, 18, 12);
        require(a.x == 16 && a.z == 16, "first plot starts inside the border");
        require(b.x - (a.x + a.width) == 16, "same-row plots have exactly one chunk between them");

        SchematicPlotLayout.Slot c = layout.next(480, 20, 24);
        SchematicPlotLayout.Slot d = layout.next(32, 10, 18);
        require(d.x == SchematicPlotLayout.BORDER_BLOCKS, "wrapped row restarts at border");
        require(d.z - (c.z + c.length) == 16, "rows keep one chunk between their deepest footprints");

        SchematicPlotLayout.Slot oversized = layout.next(900, 30, 70);
        SchematicPlotLayout.Slot afterOversized = layout.next(12, 8, 12);
        require(afterOversized.z - (oversized.z + oversized.length) == 16, "oversized plots remain isolated");
        System.out.println("R47 schematic plot layout probe passed");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
