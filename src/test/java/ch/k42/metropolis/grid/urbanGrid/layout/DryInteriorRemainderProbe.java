package ch.k42.metropolis.grid.urbanGrid.layout;

/** Regression: a geometrically unfillable dry pocket is not automatically shoreline. */
public final class DryInteriorRemainderProbe {
    private DryInteriorRemainderProbe() { }

    public static void main(String[] args) {
        WorldLayout.Domain domain = new WorldLayout.Domain(1, 0, 0, 8, 8, 1);
        boolean[][] closed = new boolean[9][9];
        closed[4][4] = true;

        WorldLayout.Mask dry = (x, z) -> false;
        check(!CandidateRoadFrames.closedCellsHaveLegitimateOwner(domain, closed, dry),
                "an isolated dry interior remainder must reject the candidate");
        check(!CandidateRoadFrames.closedCellsHaveLegitimateOwner(domain, closed, dry,
                        (x,z) -> x == domain.minX || x == domain.maxX
                                || z == domain.minZ || z == domain.maxZ),
                "the outer-edge allowance must not accept an enclosed interior gap");

        closed[0][4] = true;
        check(CandidateRoadFrames.closedCellsHaveLegitimateOwner(domain, closed, dry,
                        (x,z) -> x == domain.minX || x == domain.maxX
                                || z == domain.minZ || z == domain.maxZ),
                "a dry remainder touching the genuine domain edge may be forest-owned");
        closed[0][4] = false;

        WorldLayout.Mask actualShore = (x, z) -> x == 4 && z == 4;
        check(CandidateRoadFrames.closedCellsHaveLegitimateOwner(domain, closed, actualShore),
                "a remainder explicitly owned by the shore mask may remain closed");

        closed[4][4] = false;
        check(CandidateRoadFrames.closedCellsHaveLegitimateOwner(domain, closed, dry),
                "a candidate with no closed remainders remains eligible");
        System.out.println("DryInteriorRemainderProbe: PASS");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
