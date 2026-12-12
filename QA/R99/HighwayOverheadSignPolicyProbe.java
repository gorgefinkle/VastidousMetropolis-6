package ch.k42.metropolis.grid.urbanGrid.signs;

import ch.k42.metropolis.grid.urbanGrid.enums.RoadType;
import ch.k42.metropolis.grid.urbanGrid.highway.HighwayNetwork;

public final class HighwayOverheadSignPolicyProbe {
    private HighwayOverheadSignPolicyProbe() { }

    public static void main(String[] args) {
        boolean[][] cells = new boolean[9][9];
        int x = 4, z = 4;
        cells[3][4] = cells[5][4] = cells[4][3] = cells[4][5] = true;
        HighwayNetwork.Mask mask = (a, b) ->
                a < 0 || b < 0 || a >= 9 || b >= 9 ? false : cells[b][a];

        // Full X: each C quadrant has one, and only one, incoming lane.
        RoadType[] quadrants = {
            RoadType.HIGHWAY_C_NW, RoadType.HIGHWAY_C_NE,
            RoadType.HIGHWAY_C_SW, RoadType.HIGHWAY_C_SE
        };
        int[] expectedIncoming = {
            HighwaySignpostLayout.SOUTH, HighwaySignpostLayout.WEST,
            HighwaySignpostLayout.EAST, HighwaySignpostLayout.NORTH
        };
        int[] expectedFacing = {
            HighwaySignpostLayout.NORTH, HighwaySignpostLayout.EAST,
            HighwaySignpostLayout.WEST, HighwaySignpostLayout.SOUTH
        };
        HighwayOverheadSignPolicy.Axis[] expectedAxes = {
            HighwayOverheadSignPolicy.Axis.NORTH_SOUTH,
            HighwayOverheadSignPolicy.Axis.EAST_WEST,
            HighwayOverheadSignPolicy.Axis.EAST_WEST,
            HighwayOverheadSignPolicy.Axis.NORTH_SOUTH
        };
        for (int i = 0; i < quadrants.length; i++) {
            RoadType piece = quadrants[i];
            require(HighwayOverheadSignPolicy.isCandidate(piece, false, HighwayNetwork.Shape.X),
                    piece + " must own its X-crossing signpost");
            require(!HighwayOverheadSignPolicy.isCandidate(piece, false, HighwayNetwork.Shape.T),
                    piece + " must not create an X signpost when it is only a T shoulder");
            HighwayOverheadSignPolicy.Axis axis =
                    HighwayOverheadSignPolicy.axis(mask, x, z, piece, HighwayNetwork.Shape.X);
            require(axis == expectedAxes[i], piece + " axis was " + axis);
            int incoming = HighwayOverheadSignPolicy.incomingTrafficDirection(piece, axis);
            require(incoming == expectedIncoming[i], piece + " incoming lane was " + incoming);
            require(HighwayOverheadSignPolicy.facingDirection(incoming) == expectedFacing[i],
                    piece + " face direction was wrong");
        }

        // T: only its incoming directional lane receives the highway gantry.
        require(HighwayOverheadSignPolicy.isCandidate(RoadType.HIGHWAY_T_N, true,
                HighwayNetwork.Shape.STRAIGHT), "incoming T lane owns its highway sign");
        require(!HighwayOverheadSignPolicy.isCandidate(RoadType.HIGHWAY_TIN_N, false,
                HighwayNetwork.Shape.T), "parallel TIN lane must not receive a duplicate T gantry");
        require(HighwayOverheadSignPolicy.isCandidate(RoadType.HIGHWAY_TIN_N, true,
                HighwayNetwork.Shape.BEND), "road-joined outer highway bend remains supported");
        require(HighwayOverheadSignPolicy.incomingTrafficDirection(
                RoadType.HIGHWAY_T_E, HighwayOverheadSignPolicy.Axis.NORTH_SOUTH)
                == HighwaySignpostLayout.NORTH, "east-side T lane is northbound");
        require(HighwayOverheadSignPolicy.incomingTrafficDirection(
                RoadType.HIGHWAY_T_W, HighwayOverheadSignPolicy.Axis.NORTH_SOUTH)
                == HighwaySignpostLayout.SOUTH, "west-side T lane is southbound");
        require(HighwayOverheadSignPolicy.incomingTrafficDirection(
                RoadType.HIGHWAY_T_N, HighwayOverheadSignPolicy.Axis.EAST_WEST)
                == HighwaySignpostLayout.WEST, "north-side T lane is westbound");
        require(HighwayOverheadSignPolicy.incomingTrafficDirection(
                RoadType.HIGHWAY_T_S, HighwayOverheadSignPolicy.Axis.EAST_WEST)
                == HighwaySignpostLayout.EAST, "south-side T lane is eastbound");

        require(HighwaySignpostLayout.map(HighwaySignpostLayout.SOUTH, 4).z() == 1,
                "NW X signpost must occupy its incoming edge");
        require(HighwaySignpostLayout.map(HighwaySignpostLayout.WEST, 4).x() == 14,
                "NE X signpost must occupy its incoming edge");
        require(HighwaySignpostLayout.map(HighwaySignpostLayout.EAST, 4).x() == 1,
                "SW X signpost must occupy its incoming edge");
        require(HighwaySignpostLayout.map(HighwaySignpostLayout.NORTH, 4).z() == 14,
                "SE X signpost must occupy its incoming edge");

        System.out.println("PASS HighwayOverheadSignPolicy: independent NW/NE/SW/SE incoming approaches, T-lane ownership and signpost edges.");
    }

    private static void require(boolean ok, String message) {
        if (!ok) throw new IllegalStateException(message);
    }
}
