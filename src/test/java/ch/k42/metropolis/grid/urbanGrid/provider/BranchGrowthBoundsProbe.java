package ch.k42.metropolis.grid.urbanGrid.provider;

/** Regression probe for parcel-local seeds with cross-lot/district branch chains. */
public final class BranchGrowthBoundsProbe {
    private BranchGrowthBoundsProbe() { }

    public static void main(String[] args) {
        ownLotModeKeepsItsConfiguredCap();
        unrestrictedModeContainsTheConfiguredChain();
        reachScalesWithChainLengthAndHorizontalFloor();
        invalidOrExtremeConfigurationStaysBounded();
        System.out.println("BranchGrowthBoundsProbe PASS: false lot constraint permits full configured chain reach; true preserves the local cap.");
    }

    private static void ownLotModeKeepsItsConfiguredCap() {
        BranchGrowthBoundsPolicy.Margins margins = defaults(true, 10);
        require(margins.horizontal() == 10 && margins.vertical() == 10,
                "branchConstrainToOwnLot=true must preserve the configured local margin");
    }

    private static void unrestrictedModeContainsTheConfiguredChain() {
        BranchGrowthBoundsPolicy.Margins margins = defaults(false, 10);
        // Ten 50-block hops, plus the terminal slime trail and thickness.
        require(margins.horizontal() >= 50 * 10 + 33 + 4 + 3 + 10,
                "unrestricted horizontal bounds must not stop a ten-hop chain at the source parcel edge");
        // Ten 50-block drops plus the maximum sag on every 50-block segment,
        // then the hanging/slime/thickness tails.
        require(margins.vertical() >= (int) Math.ceil((50 + 50 * 0.45) * 10)
                        + 5 + 33 + 12 + 4 + 1 + 10,
                "unrestricted vertical bounds must contain repeated sag, hanging leaves and slime growth");
    }

    private static void reachScalesWithChainLengthAndHorizontalFloor() {
        BranchGrowthBoundsPolicy.Margins tenHops = defaults(false, 10);
        BranchGrowthBoundsPolicy.Margins twentyHops = calculate(false, 10, 10, 50, 3.0,
                50, 20, 0.45, 5, 33, 12, 4, 3, 1);
        require(twentyHops.horizontal() > tenHops.horizontal()
                        && twentyHops.vertical() > tenHops.vertical(),
                "bounds must scale with the configured maximum chain length");

        BranchGrowthBoundsPolicy.Margins ratioFloor = calculate(false, 0, 30, 1, 1.0,
                20, 10, 0.0, 0, 0, 0, 1, 1, 1);
        require(ratioFloor.horizontal() >= 31 * 10,
                "the minimum-horizontal-span/ratio floor must be included even when max horizontal span is smaller");
    }

    private static void invalidOrExtremeConfigurationStaysBounded() {
        BranchGrowthBoundsPolicy.Margins zero = calculate(true, -5, 10, 50, 3.0,
                50, 10, 0.45, 5, 33, 12, 4, 3, 1);
        require(zero.horizontal() == 0 && zero.vertical() == 0,
                "negative margins must clamp to zero");

        BranchGrowthBoundsPolicy.Margins extreme = calculate(false, 10, 10, 50, 3.0,
                50, Integer.MAX_VALUE, 0.45, 5, 33, 12, 4, 3, 1);
        require(extreme.horizontal() == 30_000_000 && extreme.vertical() == 30_000_000,
                "extreme settings must saturate at the supported horizontal world-coordinate range");
    }

    private static BranchGrowthBoundsPolicy.Margins defaults(boolean ownLot, int margin) {
        return calculate(ownLot, margin, 10, 50, 3.0,
                50, 10, 0.45, 5, 33, 12, 4, 3, 1);
    }

    private static BranchGrowthBoundsPolicy.Margins calculate(
            boolean ownLot, int margin, int minSpan, int maxHorizontal,
            double ratio, int maxHeight, int maxChain, double sag,
            int hang, int slimeLength, int slimeClimb,
            int branchThickness, int slimeHorizontalThickness, int slimeVerticalThickness) {
        return BranchGrowthBoundsPolicy.calculate(ownLot, margin, minSpan, maxHorizontal,
                ratio, maxHeight, maxChain, sag, hang, slimeLength, slimeClimb,
                branchThickness, slimeHorizontalThickness, slimeVerticalThickness);
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
