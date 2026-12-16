package ch.k42.metropolis.grid.urbanGrid.layout;

/** Regression: a geometrically unfillable dry pocket is not automatically shoreline. */
public final class DryInteriorRemainderProbe {
    private DryInteriorRemainderProbe() { }

    public static void main(String[] args) {
        WorldLayout.Domain interfluve = new WorldLayout.Domain(0,0,0,3,3,1);
        WorldLayout.markNatural(interfluve,1,1,WorldLayout.NATURAL_ORIGIN_PRE_CARVE_INTERFLUVE);
        check(WorldLayout.naturalOriginLabel(interfluve,1,1).equals("PRE_CARVE_INTERFLUVE"),
                "intentional pre-carve natural terrain retains its distinct ownership source");
        WorldLayout.Domain domain = new WorldLayout.Domain(1, 0, 0, 8, 8, 1);
        boolean[][] closed = new boolean[9][9];
        closed[4][4] = true;

        WorldLayout.Mask dry = (x, z) -> false;
        check(!CandidateRoadFrames.closedCellsHaveLegitimateOwner(domain, closed, dry),
                "an isolated dry interior remainder must reject the candidate");
        check(!WorldLayout.dryOuterRemainderAt(domain,4,4),
                "a fully enclosed interior cell is not an outer remainder");
        domain.kind[4][3]=(byte)WorldLayout.NATURAL;
        check(!WorldLayout.dryOuterRemainderAt(domain,4,4),
                "an interior gap beside a planned NATURAL cell is still not outside");
        domain.kind[4][3]=(byte)WorldLayout.UNCLAIMED;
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

        // The district-frame validator must not convert a cell inside the
        // bounding box but owned by another super-cell domain into a road.
        WorldLayout.Domain framedDomain = new WorldLayout.Domain(2,0,0,15,15,1);
        framedDomain.owned[3][3] = false; // northwest ring corner is foreign
        WorldLayout.Rect framedBlock = new WorldLayout.Rect(4,4,10,10);
        LayoutSearch.Result framedCandidate = new LayoutSearch.Result(
                java.util.List.of(framedBlock), new boolean[16][16], new boolean[16][16]);
        check(CandidateRoadFrames.reserve(framedDomain,framedCandidate,dry,7,14,
                        (x,z) -> false, (x,z) -> false, null) == null,
                "a frame corner in a foreign-owned super-cell must not be paved");
        check(CandidateRoadFrames.reserve(framedDomain,framedCandidate,dry,7,14,
                        (x,z) -> x == 3 && z == 3, (x,z) -> false, null) != null,
                "a foreign-owned frame cell may only be reused when it is an existing external road");

        // Isolate the outer-edge case from the still-closed interior cell
        // exercised above; the helper validates every closed cell at once.
        closed[4][4] = false;
        closed[0][4] = true;
        check(CandidateRoadFrames.closedCellsHaveLegitimateOwner(domain, closed, dry,
                        (x,z) -> WorldLayout.dryOuterRemainderAt(domain,x,z)),
                "a dry remainder touching the rectangular outer edge may be forest-owned");
        closed[0][4] = false;
        closed[4][4] = true;

        // The final forest handoff audit must also catch an isolated
        // interior ZONE cell bordered only by roads. It used to evade the
        // old touchesCity test because no cardinal neighbour was a BLOCK.
        WorldLayout.Domain streetRing=new WorldLayout.Domain(3,0,0,4,4,1);
        for(int x=0;x<5;x++)for(int z=0;z<5;z++)
            streetRing.kind[x][z]=(byte)WorldLayout.STREET;
        streetRing.kind[2][2]=(byte)WorldLayout.ZONE;
        DryRemainderOwnership.Result innerFallback=
                DryRemainderOwnership.commit(streetRing,(x,z)->false);
        check(innerFallback.woodland==0 && innerFallback.unresolved==1,
                "a dry interior handoff surrounded only by streets must fail without forest ownership");
        check(streetRing.kindAt(2,2)==WorldLayout.UNCLAIMED,
                "an unresolved interior strip remains unclaimed instead of becoming NATURAL forest");

        WorldLayout.Domain edgeRing=new WorldLayout.Domain(4,0,0,4,4,1);
        for(int x=0;x<5;x++)for(int z=0;z<5;z++)
            edgeRing.kind[x][z]=(byte)WorldLayout.STREET;
        edgeRing.kind[0][2]=(byte)WorldLayout.ZONE;
        DryRemainderOwnership.Result edgeFallback=
                DryRemainderOwnership.commit(edgeRing,(x,z)->false);
        check(edgeFallback.woodland==1 && edgeFallback.unresolved==0,
                "a dry remainder on the true domain exterior may be forest-owned");
        check(edgeRing.kindAt(0,2)==WorldLayout.NATURAL,
                "only the legitimate outer remainder receives NATURAL woodland ownership");
        check(WorldLayout.naturalOriginLabel(edgeRing,0,2).equals("OUTER_DRY_REMAINDER"),
                "outer dry woodland records the exact handoff that claimed it");

        WorldLayout.Domain unclaimedInner=new WorldLayout.Domain(5,0,0,4,4,1);
        for(int x=0;x<5;x++)for(int z=0;z<5;z++)
            unclaimedInner.kind[x][z]=(byte)WorldLayout.STREET;
        unclaimedInner.kind[2][2]=(byte)WorldLayout.UNCLAIMED;
        DryRemainderOwnership.Result unclaimedFallback=
                DryRemainderOwnership.commit(unclaimedInner,(x,z)->false);
        check(unclaimedFallback.woodland==0 && unclaimedFallback.unresolved==1
                        && unclaimedInner.kindAt(2,2)==WorldLayout.UNCLAIMED,
                "an initially unclaimed interior cell also remains unclaimed, not forest-owned");

        WorldLayout.Mask actualShore = (x, z) -> x == 5 && z == 4;
        check(CandidateRoadFrames.closedCellsHaveLegitimateOwner(domain, closed, actualShore),
                "a remainder explicitly owned by the shore mask may remain closed");
        WorldLayout.Domain trueShore=new WorldLayout.Domain(6,0,0,4,4,1);
        trueShore.kind[4][4]=(byte)WorldLayout.ZONE;
        WorldLayout.Mask trueShoreMask = (x,z) -> x == 4 && z == 4;
        DryRemainderOwnership.Result shoreFallback=
                DryRemainderOwnership.commit(trueShore,trueShoreMask);
        System.out.println("DEBUG shore=" + shoreFallback.shore + " woodland=" + shoreFallback.woodland
                + " unresolved=" + shoreFallback.unresolved + " kind=" + trueShore.kindAt(4,4)
                + " mask=" + trueShoreMask.at(4,4) + " prepared="
                + new PlannedShoreOwnership.Prepared(trueShoreMask,0,0,4,4).owns(4,4));
        check(shoreFallback.shore==1 && trueShore.kindAt(4,4)==WorldLayout.ZONE,
                "actual painter-owned shore stays ZONE and is not converted to forest or UNCLAIMED");

        closed[4][4] = false;
        check(CandidateRoadFrames.closedCellsHaveLegitimateOwner(domain, closed, dry),
                "a candidate with no closed remainders remains eligible");
        System.out.println("DryInteriorRemainderProbe: PASS");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
