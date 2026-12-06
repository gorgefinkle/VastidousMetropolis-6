package ch.k42.metropolis.commands;

/** Deterministic substrate probe for the R73 PlotWorld foundation depth. */
public final class PlotworldStoneDepthProbe {
    public static void main(String[] args) {
        require(PlotworldChunkGenerator.STONE_DEPTH == 32, "stone substrate is intentionally 32 layers");
        require(PlotworldChunkGenerator.effectiveStoneDepth(65, -64) == 32,
                "the normal -64..319 dimension receives all 32 requested stone layers");
        require(PlotworldChunkGenerator.effectiveStoneDepth(65, 50) == 12,
                "a higher dimension minimum clips only to the available space");
        require(PlotworldChunkGenerator.effectiveStoneDepth(65, 62) == 0,
                "no stone is placed when the minimum height reaches the top of the foundation");
        require(PlotworldChunkGenerator.effectiveStoneDepth(139, -64) == 32,
                "a taller dimension does not silently expand the configured substrate");
        int stoneBottom = 65 - 3 - PlotworldChunkGenerator.effectiveStoneDepth(65, -64);
        require(stoneBottom == 30, "at floor Y=65 stone occupies Y=30..61 beneath three dirt layers");
        System.out.println("PlotworldStoneDepthProbe PASS: 32-layer cap and world-minimum clipping verified.");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
