package ch.k42.metropolis.grid.urbanGrid.signs;

import ch.k42.metropolis.grid.urbanGrid.enums.RoadType;
import ch.k42.metropolis.grid.urbanGrid.highway.HighwayNetwork;

/** Regression checks for joining-road half signs and missing TIN signage. */
public final class HighwaySignCorrectionProbe {
    private HighwaySignCorrectionProbe() { }

    public static void main(String[] args) {
        require(HighwayOverheadSignPolicy.isCandidate(
                RoadType.HIGHWAY_TIN_N, true, HighwayNetwork.Shape.T),
                "north TIN piece must receive T-junction signs");
        require(HighwayOverheadSignPolicy.isCandidate(
                RoadType.HIGHWAY_TIN_E, true, HighwayNetwork.Shape.T),
                "east TIN piece must receive T-junction signs");
        require(HighwayOverheadSignPolicy.isCandidate(
                RoadType.HIGHWAY_TINM_S, true, HighwayNetwork.Shape.T),
                "mirrored south TIN piece must receive T-junction signs");
        require(HighwayOverheadSignPolicy.isCandidate(
                RoadType.HIGHWAY_TINM_W, true, HighwayNetwork.Shape.T),
                "mirrored west TIN piece must receive T-junction signs");

        int[][] expectedRightSide = {
            {10, 14}, // approaching north: driver's right is east
            {1, 10},  // approaching east: driver's right is south
            {5, 1},   // approaching south: driver's right is west
            {14, 5}   // approaching west: driver's right is north
        };
        for (int incoming = 0; incoming < 4; incoming++) {
            var half = HighwaySignpostLayout.rightHalfCells();
            require(!half.isEmpty(), "right-half support must not be empty");
            for (var cell : half) {
                require(cell.lateral() >= 7,
                        "joining-road support must not include the driver's-left half");
            }
            require(HighwaySignpostLayout.rightHalfSignLateral() == 10,
                    "joining-road sign must use the driver's-right board position");
            var position = HighwaySignpostLayout.map(
                    incoming, HighwaySignpostLayout.rightHalfSignLateral());
            require(position.x() == expectedRightSide[incoming][0]
                            && position.z() == expectedRightSide[incoming][1],
                    "right-side sign anchor is wrong for incoming direction " + incoming);
        }

        // The known-good X path remains a full sign assembly, not a half sign.
        require(HighwayOverheadSignPolicy.isCandidate(
                RoadType.HIGHWAY_C_NW, false, HighwayNetwork.Shape.X),
                "existing X crossing candidate must remain enabled");
        System.out.println("PASS HighwaySignCorrectionProbe: TIN/TINM T coverage and driver's-right half-sign anchors.");
    }

    private static void require(boolean ok, String message) {
        if (!ok) throw new IllegalStateException(message);
    }
}
