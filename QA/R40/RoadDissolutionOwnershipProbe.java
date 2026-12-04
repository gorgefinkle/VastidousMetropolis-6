package ch.k42.metropolis.grid.urbanGrid;

import ch.k42.metropolis.grid.urbanGrid.layout.WorldLayout;

/** R40 regression for creek ownership attempting to override Morphomos decisions. */
public final class RoadDissolutionOwnershipProbe {
    private static int checks;
    private static void check(boolean ok, String message) {
        checks++;
        if (!ok) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        int street = WorldLayout.STREET;
        int lane = WorldLayout.LANE;
        int block = WorldLayout.BLOCK;

        check(!CreekRoadOwnership.preservesCreekOwnedBlock(street, true),
                "creek ownership must not resurrect a dissolved STREET");
        check(!CreekRoadOwnership.preservesCreekOwnedBlock(street, false),
                "uncommitted STREET must not be preserved");
        check(CreekRoadOwnership.preservesCreekOwnedBlock(block, true),
                "an accepted creek ring may replace its original BLOCK cell");
        check(!CreekRoadOwnership.preservesCreekOwnedBlock(block, false),
                "unaccepted BLOCK must not be protected as a creek road");

        check(!CreekFrameCapacity.allows(street, false, false),
                "dissolved street cannot be reused by a creek ring");
        check(CreekFrameCapacity.allows(street, false, true),
                "surviving planned street remains valid capacity");
        check(CreekFrameCapacity.allows(lane, false, false),
                "highway lane remains protected");
        check(CreekFrameCapacity.allows(block, true, false),
                "same original city block may donate its own footprint");
        check(!CreekFrameCapacity.allows(block, false, true),
                "foreign city block cannot be claimed");

        check(!CreekRoadOwnership.protectsFromPrune(street, false, false),
                "raw STREET classification must not stop pruning when dissolved");
        check(CreekRoadOwnership.protectsFromPrune(street, true, false),
                "surviving planned street must stop creek pruning");
        check(CreekRoadOwnership.protectsFromPrune(street, false, true),
                "actually accepted creek road still stops creek pruning");
        check(CreekRoadOwnership.protectsFromPrune(lane, false, false),
                "highway lane stops creek pruning");

        System.out.println("RoadDissolutionOwnershipProbe PASS checks=" + checks);
    }
}
