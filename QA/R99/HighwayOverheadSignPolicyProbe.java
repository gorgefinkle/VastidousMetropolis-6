package ch.k42.metropolis.grid.urbanGrid.signs;

import ch.k42.metropolis.grid.urbanGrid.enums.PieceOpenness;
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

        // A straight highway plus its parallel buddy and a joining city road
        // remains on the established T-sign path, not the bend path.
        boolean[][] straightCells = new boolean[9][9];
        straightCells[4][4] = true; // current lane cell
        straightCells[4][3] = straightCells[4][5] = true; // north/south continuation
        straightCells[5][4] = true;                       // adjacent parallel lane
        // Keep the neighbouring lane cells straight too, so the centre is
        // part of a real two-lane highway rather than a malformed 4-way blob.
        straightCells[4][2] = straightCells[4][6] = true;
        straightCells[5][3] = straightCells[5][5] = true;
        HighwayNetwork.Mask straightMask = (a,b) ->
                a < 0 || b < 0 || a >= 9 || b >= 9 ? false : straightCells[b][a];
        require(HighwayNetwork.bendInfo(straightMask,4,4)==null,
                "ordinary straight-through highway T must not be reclassified as a bend");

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
                HighwayNetwork.Shape.STRAIGHT),
                "street-joined TIN must retain its sign even when the pure highway mask reports STRAIGHT");
        require(HighwayOverheadSignPolicy.isCandidate(RoadType.HIGHWAY_TINM_S, true,
                HighwayNetwork.Shape.STRAIGHT),
                "mirrored street-joined TIN must retain its sign on the straight-mask lane");
        require(!HighwayOverheadSignPolicy.isCandidate(RoadType.HIGHWAY_TIN_N, false,
                HighwayNetwork.Shape.STRAIGHT),
                "unjoined TIN must not invent a highway T sign");
        require(!HighwayOverheadSignPolicy.isCandidate(RoadType.HIGHWAY_TIN_N, true,
                HighwayNetwork.Shape.BEND), "bend TIN schematic alone must not own a phantom sign");

        // A bend straight arm gets its highway approach independent of its
        // resolved TIN schematic, and only an actual physical street join adds
        // the extra approach. This is deliberately separate from straight-T.
        java.util.List<HighwayOverheadSignPolicy.Approach> bendStraight =
                HighwayOverheadSignPolicy.bendApproaches(
                        new int[]{HighwayNetwork.BEND_STRAIGHT, 10, 10, 0, 1},
                        10, 9, 1 << 1);
        require(bendStraight.equals(java.util.List.of(
                new HighwayOverheadSignPolicy.Approach(HighwaySignpostLayout.SOUTH, false),
                new HighwayOverheadSignPolicy.Approach(HighwaySignpostLayout.WEST, true))),
                "bend arm must own one highway approach and its real side-street approach");

        java.util.List<HighwayOverheadSignPolicy.Approach> bendWithoutStreet =
                HighwayOverheadSignPolicy.bendApproaches(
                        new int[]{HighwayNetwork.BEND_STRAIGHT, 10, 10, 0, 1},
                        10, 9, 0);
        require(bendWithoutStreet.equals(java.util.List.of(
                new HighwayOverheadSignPolicy.Approach(HighwaySignpostLayout.SOUTH, false))),
                "ordinary bend arm must not invent a street approach");

        java.util.List<HighwayOverheadSignPolicy.Approach> outerTurn =
                HighwayOverheadSignPolicy.bendApproaches(
                        new int[]{HighwayNetwork.BEND_OUTER, 10, 10, 0, 1},
                        10, 10, (1 << 2) | (1 << 3));
        require(outerTurn.equals(java.util.List.of(
                new HighwayOverheadSignPolicy.Approach(HighwaySignpostLayout.NORTH, true),
                new HighwayOverheadSignPolicy.Approach(HighwaySignpostLayout.EAST, true))),
                "outer bend must own only its two actual outward street approaches");

        require(HighwayOverheadSignPolicy.bendApproaches(
                new int[]{HighwayNetwork.BEND_INNER, 10, 10, 0, 1},
                11, 11, PieceOpenness.ALL).isEmpty(),
                "inner bend must not add duplicate overhead gantries");

        java.util.List<HighwayOverheadSignPolicy.Approach> otherBendArm =
                HighwayOverheadSignPolicy.bendApproaches(
                        new int[]{HighwayNetwork.BEND_STRAIGHT, 10, 10, 0, 1},
                        11, 10, 0);
        java.util.List<HighwayOverheadSignPolicy.Approach> singleOuterStreet =
                HighwayOverheadSignPolicy.bendApproaches(
                        new int[]{HighwayNetwork.BEND_OUTER, 10, 10, 0, 1},
                        10, 10, 1 << 2);
        require(bendWithoutStreet.size() + otherBendArm.size() + singleOuterStreet.size() == 3,
                "a bend with one adjoining road must own exactly three separate approach gantries");
        require(otherBendArm.equals(java.util.List.of(
                new HighwayOverheadSignPolicy.Approach(HighwaySignpostLayout.WEST, false))),
                "the second bend arm must face its incoming traffic");
        require(singleOuterStreet.equals(java.util.List.of(
                new HighwayOverheadSignPolicy.Approach(HighwaySignpostLayout.NORTH, true))),
                "the outer bend street approach must face back toward its road");
        requireNoApproachOverlap(bendStraight, "bend straight arm");
        requireNoApproachOverlap(outerTurn, "outer turn");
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
            for (int incoming : HighwayOverheadSignPolicy.incomingTrafficDirections(tee, teeAxis, true)) {
                for (HighwaySignpostLayout.Cell cell : HighwaySignpostLayout.cells()) {
                    HighwaySignpostLayout.LocalPosition local =
                            HighwaySignpostLayout.map(incoming, cell.lateral());
                    require(occupied.add(local.x() + ":" + cell.row() + ":" + local.z()),
                            tee + " approach supports overlap");
                }
                int face = HighwayOverheadSignPolicy.facingDirection(incoming);
                int dx = face == HighwaySignpostLayout.EAST ? 1 : face == HighwaySignpostLayout.WEST ? -1 : 0;
                int dz = face == HighwaySignpostLayout.SOUTH ? 1 : face == HighwaySignpostLayout.NORTH ? -1 : 0;
                for (int lateral : HighwaySignpostLayout.signLaterals()) {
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

    private static void requireNoApproachOverlap(
            java.util.List<HighwayOverheadSignPolicy.Approach> approaches, String label) {
        java.util.Set<String> occupied = new java.util.HashSet<>();
        for (HighwayOverheadSignPolicy.Approach approach : approaches) {
            int incoming = approach.incomingDirection();
            for (HighwaySignpostLayout.Cell cell : HighwaySignpostLayout.cells()) {
                HighwaySignpostLayout.LocalPosition local =
                        HighwaySignpostLayout.map(incoming, cell.lateral());
                require(occupied.add(local.x() + ":" + cell.row() + ":" + local.z()),
                        label + " approach supports overlap");
            }
            int face = HighwayOverheadSignPolicy.facingDirection(incoming);
            int dx = face == HighwaySignpostLayout.EAST ? 1
                    : face == HighwaySignpostLayout.WEST ? -1 : 0;
            int dz = face == HighwaySignpostLayout.SOUTH ? 1
                    : face == HighwaySignpostLayout.NORTH ? -1 : 0;
            for (int lateral : HighwaySignpostLayout.signLaterals()) {
                HighwaySignpostLayout.LocalPosition mount =
                        HighwaySignpostLayout.map(incoming, lateral);
                require(occupied.add((mount.x() + dx) + ":" + HighwaySignpostLayout.SIGN_ROW
                                + ":" + (mount.z() + dz)),
                        label + " sign targets overlap another approach support or board");
            }
        }
    }

    private static void require(boolean ok, String message) {
        if (!ok) throw new IllegalStateException(message);
    }
}
