package ch.k42.metropolis.commands;

/** Pure geometry policy for the ordinary PlotWorld foundation. */
final class PlotworldStoneDepth {
    static final int MAX_DEPTH = 32;

    private PlotworldStoneDepth() { }

    /** Stone layers below three dirt blocks, clipped to the dimension's available vertical space. */
    static int effectiveStoneDepth(int floorY, int minY) {
        long stoneTopExclusive = (long) floorY - 3L;
        long available = stoneTopExclusive - (long) minY;
        return (int) Math.max(0L, Math.min((long) MAX_DEPTH, available));
    }
}
