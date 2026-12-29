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
                    piece + " T-core cells are owned by the upstream approach chunks, not the core");
            HighwayOverheadSignPolicy.Axis axis =
                    HighwayOverheadSignPolicy.axis(mask, x, z, piece, HighwayNetwork.Shape.X);
            require(axis == expectedAxes[i], piece + " axis was " + axis);
            int incoming = HighwayOverheadSignPolicy.incomingTrafficDirection(piece, axis);
            require(incoming == expectedIncoming[i], piece + " incoming lane was " + incoming);
            require(HighwayOverheadSignPolicy.facingDirection(incoming) == expectedFacing[i],
                    piece + " face direction was wrong");
        }

        // True highway T intersections: only their two incoming C lanes own signs.
        // The other two HIGHWAY_SIDE_* cells are the exiting lanes and must stay unsigned.
        verifyTIntersectionCores();
        verifyHighwayRoadTRightArrow();
        // Highway T offshoots remain on the established T/TIN/TINM path.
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

        verifyBendEntryLaneOrientations();

        // The outer turn owns both two-way highway approaches. Straight-arm
        // parcels only own any genuine adjoining-street post.
        java.util.List<HighwayOverheadSignPolicy.Approach> bendStraight =
                HighwayOverheadSignPolicy.bendApproaches(
                        new int[]{HighwayNetwork.BEND_STRAIGHT, 10, 10, 0, 1},
                        10, 9, 1 << 1);
        require(bendStraight.equals(java.util.List.of(
                new HighwayOverheadSignPolicy.Approach(
                        HighwaySignpostLayout.WEST, true,
                        HighwayOverheadSignPolicy.SignStyle.HALF_RIGHT, 1, 0))),
                "BEND_STRAIGHT retains the genuine street approach but does not own highway through-posts");

        java.util.List<HighwayOverheadSignPolicy.Approach> bendWithoutStreet =
                HighwayOverheadSignPolicy.bendApproaches(
                        new int[]{HighwayNetwork.BEND_STRAIGHT, 10, 10, 0, 1},
                        10, 9, 0);
        require(bendWithoutStreet.isEmpty(),
                "the outer corner, not an individual straight arm, owns both highway approach posts");

        java.util.List<HighwayOverheadSignPolicy.Approach> outerTurn =
                HighwayOverheadSignPolicy.bendApproaches(
                        new int[]{HighwayNetwork.BEND_OUTER, 10, 10, 0, 1},
                        10, 10, (1 << 2) | (1 << 3));
        require(outerTurn.equals(java.util.List.of(
                new HighwayOverheadSignPolicy.Approach(HighwaySignpostLayout.SOUTH, false,
                        HighwayOverheadSignPolicy.SignStyle.FULL, 0, -1),
                new HighwayOverheadSignPolicy.Approach(HighwaySignpostLayout.WEST, false,
                        HighwayOverheadSignPolicy.SignStyle.FULL, 1, 0),
                new HighwayOverheadSignPolicy.Approach(HighwaySignpostLayout.NORTH, true,
                        HighwayOverheadSignPolicy.SignStyle.HALF_RIGHT, 0, 1),
                new HighwayOverheadSignPolicy.Approach(HighwaySignpostLayout.EAST, true,
                        HighwayOverheadSignPolicy.SignStyle.HALF_RIGHT, -1, 0))),
                "outer bend must own two through approaches plus its two actual outward street approaches");

        require(HighwayOverheadSignPolicy.bendApproaches(
                new int[]{HighwayNetwork.BEND_INNER, 10, 10, 0, 1},
                11, 11, PieceOpenness.ALL).isEmpty(),
                "inner bend must not add duplicate overhead gantries");

        java.util.List<HighwayOverheadSignPolicy.Approach> exitingBendArm =
                HighwayOverheadSignPolicy.bendApproaches(
                        new int[]{HighwayNetwork.BEND_STRAIGHT, 10, 10, 0, 1},
                        11, 10, 0);
        require(exitingBendArm.isEmpty(),
                "the opposing bend chunk is the exit lane in this direction and must not get an entry sign");

        java.util.List<HighwayOverheadSignPolicy.Approach> streetOnExitLane =
                HighwayOverheadSignPolicy.bendApproaches(
                        new int[]{HighwayNetwork.BEND_STRAIGHT, 10, 10, 0, 1},
                        11, 10, 1 << 0);
        require(streetOnExitLane.equals(java.util.List.of(
                new HighwayOverheadSignPolicy.Approach(HighwaySignpostLayout.SOUTH, true,
                        HighwayOverheadSignPolicy.SignStyle.HALF_RIGHT, 0, -1))),
                "preserve a real side-street approach even when the highway lane exits the bend");

        java.util.List<HighwayOverheadSignPolicy.Approach> singleOuterStreet =
                HighwayOverheadSignPolicy.bendApproaches(
                        new int[]{HighwayNetwork.BEND_OUTER, 10, 10, 0, 1},
                        10, 10, 1 << 2);
        require(bendWithoutStreet.isEmpty() && exitingBendArm.isEmpty()
                        && singleOuterStreet.size() == 3,
                "two mandatory highway approaches remain owned by BEND_OUTER, plus actual street joins");
        requireNoApproachOverlap(bendStraight, "bend straight arm");
        requireNoApproachOverlap(outerTurn, "outer turn");

        // Exercise bendInfo() on an actual 2x2 highway-bend mask, not only
        // synthetic role arrays. Classify both straight chunks by their
        // opposing lane directions and sign only the entering chunk.
        boolean[][] bendCells = new boolean[9][9];
        bendCells[4][4] = true; // outer turn
        bendCells[5][5] = true; // inner turn
        bendCells[4][5] = true; // east straight arm
        bendCells[5][4] = true; // south straight arm
        bendCells[4][6] = true; // east-arm continuation
        bendCells[6][4] = true; // south-arm continuation
        bendCells[3][6] = true; // keep the east continuation a straight, not a false turn
        bendCells[5][6] = true; // inner east neighbour
        bendCells[6][5] = true; // inner south neighbour
        HighwayNetwork.Mask actualBend = (a,b) ->
                a < 0 || b < 0 || a >= 9 || b >= 9 ? false : bendCells[b][a];
        int[] outerInfo = HighwayNetwork.bendInfo(actualBend,4,4);
        int[] innerInfo = HighwayNetwork.bendInfo(actualBend,5,5);
        int[] eastArmInfo = HighwayNetwork.bendInfo(actualBend,5,4);
        int[] southArmInfo = HighwayNetwork.bendInfo(actualBend,4,5);
        require(outerInfo != null && outerInfo[0] == HighwayNetwork.BEND_OUTER,
                "actual outer turn must be classified as BEND_OUTER");
        require(innerInfo != null && innerInfo[0] == HighwayNetwork.BEND_INNER,
                "actual inner turn must be classified as BEND_INNER");
        require(eastArmInfo != null && eastArmInfo[0] == HighwayNetwork.BEND_STRAIGHT,
                "actual east straight arm must be classified as BEND_STRAIGHT");
        require(southArmInfo != null && southArmInfo[0] == HighwayNetwork.BEND_STRAIGHT,
                "actual south straight arm must be classified as BEND_STRAIGHT");
        RoadType eastBase = HighwayNetwork.pieceOrFallback(actualBend,5,4);
        RoadType southBase = HighwayNetwork.pieceOrFallback(actualBend,4,5);
        require(eastBase == RoadType.HIGHWAY_SIDE_N && southBase == RoadType.HIGHWAY_SIDE_W,
                "actual bend's base pieces must identify its opposing lane directions");
        java.util.List<HighwayOverheadSignPolicy.Approach> actualCornerPosts =
                HighwayOverheadSignPolicy.bendApproaches(outerInfo,4,4,0);
        require(actualCornerPosts.equals(java.util.List.of(
                        new HighwayOverheadSignPolicy.Approach(
                                HighwaySignpostLayout.WEST,false,
                                HighwayOverheadSignPolicy.SignStyle.FULL,1,0),
                        new HighwayOverheadSignPolicy.Approach(
                                HighwaySignpostLayout.NORTH,false,
                                HighwayOverheadSignPolicy.SignStyle.FULL,0,1))),
                "actual generated 2x2 bend must own both directional highway posts");
        require(HighwayOverheadSignPolicy.bendApproaches(eastArmInfo,5,4,0).isEmpty()
                        && HighwayOverheadSignPolicy.bendApproaches(southArmInfo,4,5,0).isEmpty(),
                "neither straight arm may independently omit or duplicate the outer corner's two posts");
        require(HighwayOverheadSignPolicy.bendApproaches(eastArmInfo,5,4,1).equals(
                        java.util.List.of(
                                new HighwayOverheadSignPolicy.Approach(
                                        HighwaySignpostLayout.SOUTH, true,
                                        HighwayOverheadSignPolicy.SignStyle.HALF_RIGHT, 0, -1))),
                "the BEND_STRAIGHT arm adds its real street post; the outer-corner owner retains the highway through post");
        require(HighwayOverheadSignPolicy.mainHighwayApproachStyle(
                        HighwaySignpostLayout.WEST, 1 << 0)
                        == HighwayOverheadSignPolicy.SignStyle.HALF_RIGHT,
                "the separate east-arm road join must still choose the highway post's correct physical half");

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



    /** Every pure highway corner has two incoming highway approaches, for all rotations. */
    private static void verifyBendEntryLaneOrientations() {
        int[] dx = {0, 1, 0, -1};
        int[] dz = {-1, 0, 1, 0};
        for (int firstArm = 0; firstArm < 4; firstArm++) {
            int secondArm = (firstArm + 1) & 3;
            int[] bend = {
                HighwayNetwork.BEND_OUTER, 10, 10, firstArm, secondArm
            };
            java.util.List<HighwayOverheadSignPolicy.Approach> approaches =
                    HighwayOverheadSignPolicy.bendApproaches(bend, 10, 10, 0);
            require(approaches.size() == 2,
                    "pure two-way highway corner must always own exactly two approach posts");
            require(approaches.get(0).equals(new HighwayOverheadSignPolicy.Approach(
                            (firstArm + 2) & 3, false,
                            HighwayOverheadSignPolicy.SignStyle.FULL,
                            dx[firstArm], dz[firstArm])),
                    "first bend arm must own its incoming highway post");
            require(approaches.get(1).equals(new HighwayOverheadSignPolicy.Approach(
                            (secondArm + 2) & 3, false,
                            HighwayOverheadSignPolicy.SignStyle.FULL,
                            dx[secondArm], dz[secondArm])),
                    "second bend arm must own its incoming highway post");
            for (HighwayOverheadSignPolicy.Approach approach : approaches) {
                int facing = HighwayOverheadSignPolicy.facingDirection(approach.incomingDirection());
                require(facing == ((approach.incomingDirection() + 2) & 3),
                        "bend sign must face back toward its incoming traffic");
                require(approach.anchorOffsetX() != 0 || approach.anchorOffsetZ() != 0,
                        "both bend posts must be anchored in their actual approach chunks");
            }
        }

        for (int incoming = HighwaySignpostLayout.NORTH;
             incoming <= HighwaySignpostLayout.WEST; incoming++) {
            int rightJoin = (incoming + 1) & 3;
            int leftJoin = (incoming + 3) & 3;
            require(HighwayOverheadSignPolicy.mainHighwayApproachStyle(
                            incoming, 1 << rightJoin)
                            == HighwayOverheadSignPolicy.SignStyle.HALF_RIGHT,
                    "a street joined on driver's right must preserve the right highway half");
            require(HighwayOverheadSignPolicy.mainHighwayApproachStyle(
                            incoming, 1 << leftJoin)
                            == HighwayOverheadSignPolicy.SignStyle.HALF_LEFT,
                    "a street joined on driver's left must preserve the left highway half");
            require(HighwayOverheadSignPolicy.mainHighwayApproachStyle(incoming, 0)
                            == HighwayOverheadSignPolicy.SignStyle.FULL,
                    "a pure bend highway approach must retain a full sign");
        }

        // The two adjacent straight-arm parcels no longer independently
        // decide whether a highway post exists; BEND_OUTER owns both.
        java.util.List<HighwayOverheadSignPolicy.Approach> straight =
                HighwayOverheadSignPolicy.bendApproaches(
                        new int[]{HighwayNetwork.BEND_STRAIGHT, 10, 10, 0, 1},
                        10, 9, 0);
        require(straight.isEmpty(),
                "BEND_STRAIGHT must not independently suppress the second corner approach");
    }


    /**
     * Build each cardinal two-chunk-wide T intersection. Exactly three full
     * sign assemblies are owned by the outside approach chunks. No sign
     * support or board may be owned by any of the four core cells.
     */
    /** Highway-road T approaches must always receive the right-arrow text blade. */
    private static void verifyHighwayRoadTRightArrow() {
        String[] labels = {"← WEST HIGHWAY", "→ EAST HIGHWAY"};
        for (int incoming = HighwaySignpostLayout.NORTH;
             incoming <= HighwaySignpostLayout.WEST; incoming++) {
            int[] selected = HighwayOverheadSignPolicy.labelIndexesForApproach(
                    true, HighwayOverheadSignPolicy.SignStyle.HALF_RIGHT);
            require(java.util.Arrays.equals(selected, new int[]{1}),
                    "highway-road T incoming=" + incoming
                            + " must select the right-arrow text, not the left-arrow text");
            require(labels[selected[0]].startsWith("→"),
                    "highway-road T must visibly direct traffic right for incoming=" + incoming);

            // The text rule is independent of which physical half is needed
            // by the through-highway approach at the same T.
            require(java.util.Arrays.equals(
                            HighwayOverheadSignPolicy.labelIndexesForApproach(
                                    true, HighwayOverheadSignPolicy.SignStyle.HALF_LEFT),
                            new int[]{1}),
                    "a left-side highway join must not turn the joining-road arrow left");
        }
        require(java.util.Arrays.equals(
                        HighwayOverheadSignPolicy.labelIndexesForApproach(
                                false, HighwayOverheadSignPolicy.SignStyle.HALF_LEFT),
                        new int[]{0}),
                "through-highway left-half label selection remains tied to its physical board");
        require(java.util.Arrays.equals(
                        HighwayOverheadSignPolicy.labelIndexesForApproach(
                                false, HighwayOverheadSignPolicy.SignStyle.HALF_RIGHT),
                        new int[]{1}),
                "through-highway right-half label selection remains tied to its physical board");
    }

    private static void verifyTIntersectionCores() {
        int[][] anchors = {
            {7, 6, HighwaySignpostLayout.SOUTH}, // north arm: west/right lane
            {9, 7, HighwaySignpostLayout.WEST},  // east arm: north/right lane
            {8, 9, HighwaySignpostLayout.NORTH}, // south arm: east/right lane
            {6, 8, HighwaySignpostLayout.EAST}   // west arm: south/right lane
        };
        for (char missing : new char[]{'N','E','S','W'}) {
            boolean[][] cells = new boolean[15][15];
            if (missing == 'N' || missing == 'S') {
                for (int x = 1; x <= 13; x++) {
                    cells[7][x] = true;
                    cells[8][x] = true;
                }
                int first = missing == 'N' ? 9 : 1;
                int last = missing == 'N' ? 13 : 6;
                for (int z = first; z <= last; z++) {
                    cells[z][7] = true;
                    cells[z][8] = true;
                }
            } else {
                for (int z = 1; z <= 13; z++) {
                    cells[z][7] = true;
                    cells[z][8] = true;
                }
                int first = missing == 'E' ? 1 : 9;
                int last = missing == 'E' ? 6 : 13;
                for (int x = first; x <= last; x++) {
                    cells[7][x] = true;
                    cells[8][x] = true;
                }
            }
            HighwayNetwork.Mask mask = (x,z) ->
                    x < 0 || z < 0 || x >= 15 || z >= 15 ? false : cells[z][x];

            for (int z = 7; z <= 8; z++) {
                for (int x = 7; x <= 8; x++) {
                    require(HighwayOverheadSignPolicy.isPureHighwayTCoreCell(mask, x, z),
                            "all four T core cells must be explicitly suppressed: " + x + "," + z);
                    require(HighwayOverheadSignPolicy.pureHighwayTApproachForChunk(mask, x, z) == null,
                            "T core cell must not own an approach sign: " + x + "," + z);
                }
            }

            int missingSide = switch (missing) {
                case 'N' -> 0;
                case 'E' -> 1;
                case 'S' -> 2;
                default -> 3;
            };
            int approachCount = 0;
            for (int arm = 0; arm < 4; arm++) {
                int[] anchor = anchors[arm];
                HighwayOverheadSignPolicy.TApproach approach =
                        HighwayOverheadSignPolicy.pureHighwayTApproachForChunk(
                                mask, anchor[0], anchor[1]);
                if (arm == missingSide) {
                    require(approach == null,
                            "missing highway arm must not own a sign for T " + missing);
                    continue;
                }
                require(approach != null,
                        "each present T arm must own its upstream approach chunk for T " + missing
                                + " arm=" + arm);
                require(approach.incomingDirection() == anchor[2],
                        "wrong incoming direction for T " + missing + " arm=" + arm
                                + ": " + approach);
                require(approach.missingArm() == missingSide && approach.armSide() == arm,
                        "T approach metadata does not match the physical arm: " + approach);

                java.util.List<HighwayOverheadSignPolicy.Approach> signs =
                        HighwayOverheadSignPolicy.tCoreApproaches(approach.incomingDirection(), 0);
                require(signs.size() == 1,
                        "one pure-T approach chunk must own exactly one full sign assembly");
                require(signs.get(0).signStyle() == HighwayOverheadSignPolicy.SignStyle.FULL,
                        "pure highway T approaches must be full signs, never halves");

                int incoming = approach.incomingDirection();
                int facing = HighwayOverheadSignPolicy.facingDirection(incoming);
                require(facing == ((incoming + 2) & 3),
                        "T approach sign must face the entering traffic");
                HighwaySignpostLayout.LocalPosition mount =
                        HighwaySignpostLayout.mapAtIntersectionEdge(
                                incoming, HighwaySignpostLayout.signLaterals()[0]);
                HighwaySignpostLayout.LocalPosition board =
                        new HighwaySignpostLayout.LocalPosition(
                                mount.x() + (facing == HighwaySignpostLayout.EAST ? 1
                                        : facing == HighwaySignpostLayout.WEST ? -1 : 0),
                                mount.z() + (facing == HighwaySignpostLayout.SOUTH ? 1
                                        : facing == HighwaySignpostLayout.NORTH ? -1 : 0));
                require(board.x() >= 0 && board.x() < 16 && board.z() >= 0 && board.z() < 16,
                        "T sign board must remain in its approach chunk, outside the 2x2 intersection core");
                switch (incoming) {
                    case HighwaySignpostLayout.NORTH -> require(mount.z() == 1, "northbound approach sign belongs on the core-facing north edge");
                    case HighwaySignpostLayout.EAST -> require(mount.x() == 14, "eastbound approach sign belongs on the core-facing east edge");
                    case HighwaySignpostLayout.SOUTH -> require(mount.z() == 14, "southbound approach sign belongs on the core-facing south edge");
                    case HighwaySignpostLayout.WEST -> require(mount.x() == 1, "westbound approach sign belongs on the core-facing west edge");
                    default -> throw new AssertionError("invalid incoming direction");
                }
                require(anchor[0] < 7 || anchor[0] > 8 || anchor[1] < 7 || anchor[1] > 8,
                        "T approach anchor must not be one of the four core chunks");
                approachCount++;
            }
            require(approachCount == 3,
                    "pure highway T " + missing + " must own exactly three full approach assemblies");
        }

        // Joining-road gantries belong to the adjoining municipal-road
        // chunk, not the highway lane that discovered the connection.
        int[] dx = {0, 1, 0, -1};
        int[] dz = {-1, 0, 1, 0};
        for (int side = 0; side < 4; side++) {
            java.util.List<HighwayOverheadSignPolicy.Approach> joined =
                    HighwayOverheadSignPolicy.approachesForChunk(
                            RoadType.HIGHWAY_T_N, HighwayOverheadSignPolicy.Axis.EAST_WEST, 1 << side);
            require(joined.size() == 2, "one joined road must add exactly one separate approach");
            HighwayOverheadSignPolicy.Approach road = joined.get(1);
            require(road.streetApproach(), "second approach must be owned by the joining road");
            require(road.anchorOffsetX() == dx[side] && road.anchorOffsetZ() == dz[side],
                    "joining-road gantry must move to the actual adjoining chunk side=" + side);
            require(road.signStyle() == HighwayOverheadSignPolicy.SignStyle.HALF_RIGHT,
                    "joining-road approach uses its right-half sign");
            require(java.util.Arrays.equals(
                            HighwayOverheadSignPolicy.labelIndexesForApproach(true, road.signStyle()),
                            new int[]{1}),
                    "joining-road approach always displays the right-arrow board");
        }

        // A four-way crossing is not a T and remains on the unchanged X path.
        boolean[][] crossCells = new boolean[15][15];
        for (int x = 1; x <= 13; x++) {
            crossCells[7][x] = true;
            crossCells[8][x] = true;
        }
        for (int z = 1; z <= 13; z++) {
            crossCells[z][7] = true;
            crossCells[z][8] = true;
        }
        HighwayNetwork.Mask crossMask = (x,z) ->
                x < 0 || z < 0 || x >= 15 || z >= 15 ? false : crossCells[z][x];
        for (int z = 7; z <= 8; z++) {
            for (int x = 7; x <= 8; x++) {
                require(!HighwayOverheadSignPolicy.isPureHighwayTCoreCell(crossMask, x, z),
                        "X core must not be classified as a T core");
                RoadType piece = HighwayNetwork.pieceOrFallback(crossMask, x, z);
                require(HighwayOverheadSignPolicy.isCandidate(
                                piece, false, HighwayNetwork.Shape.X),
                        "existing X quadrant sign ownership must remain unchanged");
            }
        }
    }

    private static void requireNoApproachOverlap(
            java.util.List<HighwayOverheadSignPolicy.Approach> approaches, String label) {
        java.util.Set<String> occupied = new java.util.HashSet<>();
        for (HighwayOverheadSignPolicy.Approach approach : approaches) {
            int incoming = approach.incomingDirection();
            boolean edge = approach.streetApproach()
                    || approach.anchorOffsetX() != 0 || approach.anchorOffsetZ() != 0;
            int baseX = approach.anchorOffsetX() * 16;
            int baseZ = approach.anchorOffsetZ() * 16;
            for (HighwaySignpostLayout.Cell cell : HighwaySignpostLayout.cells()) {
                HighwaySignpostLayout.LocalPosition local = edge
                        ? HighwaySignpostLayout.mapAtIntersectionEdge(incoming, cell.lateral())
                        : HighwaySignpostLayout.map(incoming, cell.lateral());
                require(occupied.add((baseX + local.x()) + ":" + cell.row() + ":"
                                + (baseZ + local.z())),
                        label + " approach supports overlap");
            }
            int face = HighwayOverheadSignPolicy.facingDirection(incoming);
            int dx = face == HighwaySignpostLayout.EAST ? 1
                    : face == HighwaySignpostLayout.WEST ? -1 : 0;
            int dz = face == HighwaySignpostLayout.SOUTH ? 1
                    : face == HighwaySignpostLayout.NORTH ? -1 : 0;
            for (int lateral : HighwaySignpostLayout.signLaterals()) {
                HighwaySignpostLayout.LocalPosition mount = edge
                        ? HighwaySignpostLayout.mapAtIntersectionEdge(incoming, lateral)
                        : HighwaySignpostLayout.map(incoming, lateral);
                require(occupied.add((baseX + mount.x() + dx) + ":" + HighwaySignpostLayout.SIGN_ROW
                                + ":" + (baseZ + mount.z() + dz)),
                        label + " sign targets overlap another approach support or board");
            }
        }
    }

    private static void require(boolean ok, String message) {
        if (!ok) throw new IllegalStateException(message);
    }
}
