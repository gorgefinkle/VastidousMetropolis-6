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

        WorldLayout.Mask actualShore = (x, z) -> x == 4 && z == 4;
        check(CandidateRoadFrames.closedCellsHaveLegitimateOwner(domain, closed, actualShore),
                "a remainder explicitly owned by the shore mask may remain closed");

        closed[4][4] = false;
        check(CandidateRoadFrames.closedCellsHaveLegitimateOwner(domain, closed, dry),
                "a candidate with no closed remainders remains eligible");

        // The final handoff may naturalize genuinely rural dry ground, but a
        // dry remainder inside a generated city must remain visibly unclaimed
        // and count as a layout failure rather than becoming a FOREST parcel.
        domain.owned[4][4] = true;
        domain.owned[3][3] = true;
        domain.kind[4][4] = WorldLayout.UNCLAIMED;
        domain.kind[3][3] = WorldLayout.UNCLAIMED;
        PlannedShoreOwnership.Prepared prepared =
                new PlannedShoreOwnership.Prepared(dry, domain.minX, domain.minZ,
                        domain.maxX, domain.maxZ);
        DryRemainderOwnership.Result ownership = DryRemainderOwnership.commit(
                domain, dry, prepared, (x, z) -> x == 4 && z == 4);
        check(domain.kind[4][4] == WorldLayout.UNCLAIMED,
                "dry city-interior remainder must not be assigned to forest");
        check(domain.kind[3][3] == WorldLayout.NATURAL,
                "genuinely rural dry remainder retains the forest fallback");
        check(ownership.unresolved == 1 && ownership.woodland == 1,
                "city gap is unresolved while only the rural cell becomes woodland");

        System.out.println("DryInteriorRemainderProbe: PASS");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
