package ch.k42.metropolis.grid.urbanGrid.provider;

/**
 * Finite geometry envelope for one parcel's branch-growth pass.
 *
 * The source parcel is only where seeds originate; it is not the boundary
 * of the resulting branch network. When branchConstrainToOwnLot is false,
 * the envelope must contain every legal ground-chain hop plus sag, hanging
 * leaves, and the smaller slime trails attached to branch anchors.
 *
 * This is a coordinate bound only. DecayProviderNormal.withinBounds still
 * requires every non-source chunk touched by the actual geometry to be
 * naturally loaded and fully population-complete. Nothing here requests,
 * generates, or tickets a chunk.
 */
final class BranchGrowthBoundsPolicy {
    private static final int MIN_CHAIN_LENGTH = 10;
    private static final int MAX_COORDINATE_REACH = 30_000_000;

    private BranchGrowthBoundsPolicy() { }

    record Margins(int horizontal, int vertical) { }

    static Margins calculate(
            boolean constrainToOwnLot,
            int configuredMargin,
            int branchMinSpan,
            int branchMaxHorizontalSpan,
            double verticalToHorizontalRatio,
            int branchMaxHeight,
            int branchMaxChainLength,
            double sagRatio,
            int branchHangMaxLength,
            int slimeMaxLength,
            int slimeMaxClimbHeight,
            int branchMaxThickness,
            int slimeMaxThicknessHorizontal,
            int slimeMaxThicknessVertical) {

        int pad = Math.max(0, configuredMargin);
        if (constrainToOwnLot) {
            int boundedPad = Math.min(pad, MAX_COORDINATE_REACH);
            return new Margins(boundedPad, boundedPad);
        }

        int hops = Math.max(MIN_CHAIN_LENGTH, Math.max(0, branchMaxChainLength));
        double ratio = finiteNonNegative(verticalToHorizontalRatio);
        double minimumHorizontal = ratio > 0.0
                ? Math.max(0, branchMinSpan) / ratio
                : 0.0;
        double horizontalPerHop = Math.max(minimumHorizontal + 1.0,
                Math.max(1, branchMaxHorizontalSpan));
        double verticalDropPerHop = Math.max(1, branchMaxHeight)
                + horizontalPerHop * finiteNonNegative(sagRatio);

        // Each chain path can take at most 'hops' segments. Slime can then
        // travel from any accepted branch anchor; thickness adds its widest
        // possible offset. The configured margin remains a small extra pad,
        // not the cap that truncates the chain at the source parcel edge.
        double horizontal = horizontalPerHop * hops
                + Math.max(0, slimeMaxLength)
                + Math.max(0, branchMaxThickness)
                + Math.max(0, slimeMaxThicknessHorizontal)
                + pad + 1.0;
        double vertical = verticalDropPerHop * hops
                + Math.max(0, branchHangMaxLength)
                + Math.max(0, slimeMaxLength)
                + Math.max(0, slimeMaxClimbHeight)
                + Math.max(0, branchMaxThickness)
                + Math.max(0, slimeMaxThicknessVertical)
                + pad + 1.0;

        return new Margins(toReach(horizontal), toReach(vertical));
    }

    private static double finiteNonNegative(double value) {
        return Double.isFinite(value) ? Math.max(0.0, value) : MAX_COORDINATE_REACH;
    }

    private static int toReach(double value) {
        if (!Double.isFinite(value)) return MAX_COORDINATE_REACH;
        return (int) Math.max(0L, Math.min(MAX_COORDINATE_REACH, (long) Math.ceil(value)));
    }
}
