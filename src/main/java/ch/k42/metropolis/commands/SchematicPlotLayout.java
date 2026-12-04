package ch.k42.metropolis.commands;

/** Deterministic shelf layout with exactly one chunk (16 blocks) between plots. */
public final class SchematicPlotLayout {
    public static final int GAP_BLOCKS = 16;
    public static final int BORDER_BLOCKS = 16;
    public static final int MAX_ROW_WIDTH_BLOCKS = 512;

    private int x = BORDER_BLOCKS;
    private int z = BORDER_BLOCKS;
    private int rowDepth;

    public Slot next(int width, int height, int length) {
        if (width < 1 || height < 1 || length < 1) {
            throw new IllegalArgumentException("Schematic dimensions must be positive");
        }
        if (x > BORDER_BLOCKS && (long) x + width > BORDER_BLOCKS + MAX_ROW_WIDTH_BLOCKS) {
            z = Math.addExact(z, Math.addExact(rowDepth, GAP_BLOCKS));
            x = BORDER_BLOCKS;
            rowDepth = 0;
        }
        Slot slot = new Slot(x, z, width, height, length);
        x = Math.addExact(x, Math.addExact(width, GAP_BLOCKS));
        rowDepth = Math.max(rowDepth, length);
        return slot;
    }

    public static final class Slot {
        public final int x;
        public final int z;
        public final int width;
        public final int height;
        public final int length;

        private Slot(int x, int z, int width, int height, int length) {
            this.x = x;
            this.z = z;
            this.width = width;
            this.height = height;
            this.length = length;
        }
    }
}
