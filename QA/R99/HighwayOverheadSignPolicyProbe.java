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

        RoadType[] tees = {RoadType.HIGHWAY_T_N, RoadType.HIGHWAY_T_E,
                RoadType.HIGHWAY_T_S, RoadType.HIGHWAY_T_W};
        int[][] expectedTIncoming = {
            {HighwaySignpostLayout.WEST, HighwaySignpostLayout.SOUTH},
            {HighwaySignpostLayout.NORTH, HighwaySignpostLayout.WEST},
            {HighwaySignpostLayout.EAST, HighwaySignpostLayout.NORTH},
            {HighwaySignpostLayout.SOUTH, HighwaySignpostLayout.EAST}
        };
        int[][] expectedFaces = {
            {HighwaySignpostLayout.EAST, HighwaySignpostLayout.NORTH},
            {HighwaySignpostLayout.SOUTH, HighwaySignpostLayout.EAST},
            {HighwaySignpostLayout.WEST, HighwaySignpostLayout.SOUTH},
            {HighwaySignpostLayout.NORTH, HighwaySignpostLayout.WEST}
        };
        for (int i = 0; i < tees.length; i++) {
            HighwayOverheadSignPolicy.Axis teeAxis =
                    HighwayOverheadSignPolicy.axis(mask, x, z, tees[i], HighwayNetwork.Shape.T);
            java.util.List<Integer> approaches = HighwayOverheadSignPolicy.incomingTrafficDirections(
                    tees[i], teeAxis, true);
            require(approaches.equals(java.util.List.of(expectedTIncoming[i][0], expectedTIncoming[i][1])),
                    tees[i] + " must own through and joining-road approaches, got " + approaches);
            require(HighwayOverheadSignPolicy.facingDirection(approaches.get(0)) == expectedFaces[i][0],
                    tees[i] + " through sign face is incorrect");
            require(HighwayOverheadSignPolicy.facingDirection(approaches.get(1)) == expectedFaces[i][1],
                    tees[i] + " road-facing sign face is incorrect");
            require(HighwayOverheadSignPolicy.incomingTrafficDirections(tees[i], teeAxis, false)
                    .equals(java.util.List.of(expectedTIncoming[i][0])),
                    tees[i] + " without a joining road must not get a second gantry");
        }
        for (RoadType tee : tees) {
            HighwayOverheadSignPolicy.Axis teeAxis =
                    HighwayOverheadSignPolicy.axis(mask, x, z, tee, HighwayNetwork.Shape.T);
            java.util.Set<String> occupied = new java.util.HashSet<>();
            java.util.List<Integer> approaches =
                    HighwayOverheadSignPolicy.incomingTrafficDirections(tee, teeAxis, true);
            for (int approachIndex = 0; approachIndex < approaches.size(); approachIndex++) {
                int incoming = approaches.get(approachIndex);
                java.util.List<HighwaySignpostLayout.Cell> support =
                        approachIndex == 0 ? HighwaySignpostLayout.cells() : HighwaySignpostLayout.rightHalfCells();
                int[] laterals = approachIndex == 0 ? HighwaySignpostLayout.signLaterals()
                        : new int[]{HighwaySignpostLayout.rightHalfSignLateral()};
                for (HighwaySignpostLayout.Cell cell : support) {
                    HighwaySignpostLayout.LocalPosition local =
                            HighwaySignpostLayout.map(incoming, cell.lateral());
                    require(occupied.add(local.x() + ":" + cell.row() + ":" + local.z()),
                            tee + " approach supports overlap");
                }
                int face = HighwayOverheadSignPolicy.facingDirection(incoming);
                int dx = face == HighwaySignpostLayout.EAST ? 1 : face == HighwaySignpostLayout.WEST ? -1 : 0;
                int dz = face == HighwaySignpostLayout.SOUTH ? 1 : face == HighwaySignpostLayout.NORTH ? -1 : 0;
                for (int lateral : laterals) {
                    HighwaySignpostLayout.LocalPosition mount = HighwaySignpostLayout.map(incoming, lateral);
                    require(occupied.add((mount.x()+dx) + ":" + HighwaySignpostLayout.SIGN_ROW + ":" + (mount.z()+dz)),
                            tee + " sign target overlaps another approach support or board");
                }
            }
        }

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
