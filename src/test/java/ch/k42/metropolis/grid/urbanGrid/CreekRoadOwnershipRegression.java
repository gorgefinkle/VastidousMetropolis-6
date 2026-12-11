package ch.k42.metropolis.grid.urbanGrid;

/** Regression for creek-prune endpoints that lose every surviving road connection. */
public final class CreekRoadOwnershipRegression {
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        check(CreekRoadOwnership.shouldReclaimRetiredAnchor(false, false, false),
                "an unowned endpoint with no route edge or resolved road piece must be reclaimed");
        check(!CreekRoadOwnership.shouldReclaimRetiredAnchor(true, false, false),
                "an immutable city/road-plan endpoint must survive");
        check(!CreekRoadOwnership.shouldReclaimRetiredAnchor(false, true, false),
                "an endpoint required by an accepted creek route edge must survive");
        check(!CreekRoadOwnership.shouldReclaimRetiredAnchor(false, false, true),
                "an endpoint that still resolves to a real road piece must survive");
        System.out.println("PASS: retired creek branch anchors are reclaimed only when no road owner or connection remains");
    }
}
