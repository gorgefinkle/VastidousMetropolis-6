import ch.k42.metropolis.grid.urbanGrid.enums.PieceOpenness;
import ch.k42.metropolis.grid.urbanGrid.enums.RoadType;
import ch.k42.metropolis.grid.urbanGrid.layout.CreekApproachTopology;

/**
 * Seed-locked regression fixture from seed 6506752079435209008,
 * tile root (-320,-192), local row 53:
 *   west approach local (40,53): STREET_I_EW
 *   east approach local (44,53): STREET_C_NW
 *
 * These are creek-local RoadParcel shapes, not cells in the immutable
 * WorldLayout road grid. Test the exact masks and the same pure reciprocal
 * landing rule used by both creek approach selection and bridge pruning.
 */
public final class CreekRoadLandingProbe {
    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        int westMask = PieceOpenness.sides(RoadType.STREET_I_EW);
        int eastMask = PieceOpenness.sides(RoadType.STREET_C_NW);

        require((westMask & PieceOpenness.E) != 0 && (westMask & PieceOpenness.W) != 0,
                "west approach fixture must be straight east-west");
        require((eastMask & PieceOpenness.W) != 0 && (eastMask & PieceOpenness.N) != 0,
                "east approach fixture must be the north-west corner");

        // Neighbours are ordered N,E,S,W. The east/west deck sides are excluded;
        // the remaining reciprocal sides are the actual landward connections.
        int[] westNeighbours = {0, PieceOpenness.W, 0, PieceOpenness.E};
        int[] eastNeighbours = {PieceOpenness.S, 0, 0, PieceOpenness.E};
        require(CreekApproachTopology.hasReciprocalRoadNeighbour(
                        westMask, westNeighbours, PieceOpenness.E),
                "west approach must be accepted through its reciprocal west road");
        require(CreekApproachTopology.hasReciprocalRoadNeighbour(
                        eastMask, eastNeighbours, PieceOpenness.W),
                "east approach must be accepted through its reciprocal north road");

        // Bridge pruning must not accept the bridge deck itself as the road
        // continuation; a landing with no other reciprocal road is invalid.
        int[] deckOnlyWest = {0, PieceOpenness.W, 0, 0};
        int[] deckOnlyEast = {0, 0, 0, PieceOpenness.E};
        require(!CreekApproachTopology.hasReciprocalRoadNeighbour(
                        westMask, deckOnlyWest, PieceOpenness.E),
                "west deck alone must not validate a shore landing");
        require(!CreekApproachTopology.hasReciprocalRoadNeighbour(
                        eastMask, deckOnlyEast, PieceOpenness.W),
                "east deck alone must not validate a shore landing");

        System.out.println("PASS seed=6506752079435209008 tileRoot=(-320,-192)"
                + " local=(40,53)/(44,53) west=STREET_I_EW east=STREET_C_NW"
                + " reciprocalLandings=2 deckExcluded=true");
    }
}
