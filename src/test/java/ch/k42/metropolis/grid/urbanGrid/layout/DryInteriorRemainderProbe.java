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
        check(!WorldLayout.dryOuterRemainderAt(domain,4,4),
                "a fully enclosed interior cell is not an outer remainder");
        check(!CandidateRoadFrames.closedCellsHaveLegitimateOwner(domain, closed, dry,
                        (x,z) -> WorldLayout.dryOuterRemainderAt(domain,x,z)),
                "the production outer-edge rule must reject an enclosed interior gap");

        // A domain can have an irregular ownership mask inside its bounding
        // box. A cardinal edge against a foreign super-cell is true exterior.
        domain.owned[3][3] = false;
        check(!WorldLayout.dryOuterRemainderAt(domain,4,4),
                "a diagonal foreign super-cell alone is not an outer edge");
        domain.owned[3][3] = true;
        domain.owned[3][4] = false;
        check(WorldLayout.dryOuterRemainderAt(domain,4,4),
                "a cardinal edge against a non-owned super-cell is forest exterior");
        check(CandidateRoadFrames.closedCellsHaveLegitimateOwner(domain, closed, dry,
                        (x,z) -> WorldLayout.dryOuterRemainderAt(domain,x,z)),
                "a dry remainder on an irregular domain ownership edge may be forest-owned");
        domain.owned[3][4] = true;

        closed[0][4] = true;
        check(CandidateRoadFrames.closedCellsHaveLegitimateOwner(domain, closed, dry,
                        (x,z) -> WorldLayout.dryOuterRemainderAt(domain,x,z)),
                "a dry remainder touching the rectangular outer edge may be forest-owned");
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
