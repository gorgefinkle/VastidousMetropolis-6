package ch.k42.metropolis.grid.urbanGrid.signs;

import ch.k42.metropolis.grid.urbanGrid.enums.RoadType;
import ch.k42.metropolis.grid.urbanGrid.highway.HighwayNetwork;
import java.util.ArrayList;
import java.util.List;

/** Direction and ownership rules for highway approach signposts. */
final class HighwayOverheadSignPolicy {
    enum Axis { NORTH_SOUTH, EAST_WEST }

    private static final int[] DX = {0, 1, 0, -1};
    private static final int[] DZ = {-1, 0, 1, 0};

    private HighwayOverheadSignPolicy() { }

    /** One traffic approach owned by a bend lane; streetApproach selects its label source. */
    record Approach(int incomingDirection, boolean streetApproach) { }

    static boolean isCandidate(RoadType piece, boolean streetJoins, HighwayNetwork.Shape shape) {
        if (piece == null) return false;
        String name = piece.name();
        // Preserve the proven straight-through T rule exactly: the incoming
        // HIGHWAY_T_* lane owns the through gantry and an adjoining road adds
        // its separate approach in incomingTrafficDirections().
        if (name.startsWith("HIGHWAY_T_")) return true;
        // TIN/TINM are the pieces RoadShapes assigns when a city street
        // joins an otherwise straight highway lane. The underlying pure
        // HighwayNetwork mask still reports STRAIGHT at that lane, so gating
        // these pieces on Shape.T silently removes the sign assembly from
        // the real street-joined T. The explicit streetJoins flag is the
        // authoritative evidence for this piece family.
        if ((name.startsWith("HIGHWAY_TIN_") || name.startsWith("HIGHWAY_TINM_"))
                && streetJoins && shape != HighwayNetwork.Shape.BEND) return true;
        // C cells own the entry-lane gantry in both real T and X intersection cores.
        // Their quadrant name identifies the incoming lane; the parallel exit lane
        // is a HIGHWAY_SIDE_* cell and is deliberately not a candidate.
        return name.startsWith("HIGHWAY_C_")
                && (shape == HighwayNetwork.Shape.X || shape == HighwayNetwork.Shape.T);
    }

    /**
     * Derive the gantries owned by one cell of a four-cell highway bend.
     * BEND_STRAIGHT owns the highway approach that enters the turn, plus any
     * actual side-street approaches. BEND_OUTER owns only streets joining its
     * two outward faces. BEND_INNER owns no approach sign.
     *
     * streetJoinMask uses one bit per N/E/S/W side (1 << direction).
     */
    static List<Approach> bendApproaches(int[] bend, int x, int z, int streetJoinMask,
                                         RoadType baseLanePiece) {
        if (bend == null || bend.length < 5) return List.of();
        int role = bend[0];
        int outerX = bend[1];
        int outerZ = bend[2];
        int a = bend[3];
        int b = bend[4];
        List<Approach> result = new ArrayList<>(3);

        if (role == HighwayNetwork.BEND_STRAIGHT) {
            // The two straight chunks beside a bend carry opposing traffic.
            // Use the base network lane's outward side to derive its actual
            // direction: the lane's right-hand side is its outward edge, so
            // travel direction is three cardinal steps clockwise from that edge.
            // Only the chunk whose actual travel direction heads into the outer
            // turn owns a highway approach sign. The other chunk is the exit lane.
            int laneDirection = straightLaneTravelDirection(baseLanePiece);
            for (int arm : new int[]{a, b}) {
                if (x == outerX + DX[arm] && z == outerZ + DZ[arm]) {
                    int directionIntoTurn = (arm + 2) & 3;
                    if (laneDirection == directionIntoTurn) {
                        addApproach(result, laneDirection, false);
                    }
                    break;
                }
            }
            // Keep real side-street approaches independent of the highway
            // through-lane classification; road-adjoinment rules are unchanged.
            for (int side = 0; side < 4; side++) {
                if ((streetJoinMask & (1 << side)) != 0) {
                    addApproach(result, (side + 2) & 3, true);
                }
            }
        } else if (role == HighwayNetwork.BEND_OUTER) {
            // A street can join the bend only on the two sides away from
            // the highway arms; the connected arms themselves are not entries.
            int outwardA = (a + 2) & 3;
            int outwardB = (b + 2) & 3;
            if ((streetJoinMask & (1 << outwardA)) != 0) {
                addApproach(result, (outwardA + 2) & 3, true);
            }
            if ((streetJoinMask & (1 << outwardB)) != 0) {
                addApproach(result, (outwardB + 2) & 3, true);
            }
        }
        return List.copyOf(result);
    }

    private static int straightLaneTravelDirection(RoadType baseLanePiece) {
        if (baseLanePiece == null) return -1;
        int outwardSide = switch (baseLanePiece) {
            case HIGHWAY_SIDE_N -> 0;
            case HIGHWAY_SIDE_E -> 1;
            case HIGHWAY_SIDE_S -> 2;
            case HIGHWAY_SIDE_W -> 3;
            default -> -1;
        };
        return outwardSide < 0 ? -1 : (outwardSide + 3) & 3;
    }

    private static void addApproach(List<Approach> approaches, int incoming, boolean street) {
        for (Approach existing : approaches) {
            if (existing.incomingDirection() == incoming) return;
        }
        approaches.add(new Approach(incoming, street));
    }

    static Axis axis(HighwayNetwork.Mask mask, int x, int z,
                     RoadType piece, HighwayNetwork.Shape shape) {
        if (shape == HighwayNetwork.Shape.X) {
            int incoming = xCrossingIncomingDirection(piece);
            if (incoming >= 0) {
                return incoming == HighwaySignpostLayout.NORTH || incoming == HighwaySignpostLayout.SOUTH
                        ? Axis.NORTH_SOUTH : Axis.EAST_WEST;
            }
        }
        boolean n = mask.at(x, z - 1), e = mask.at(x + 1, z);
        boolean s = mask.at(x, z + 1), w = mask.at(x - 1, z);
        if (n && s && !(e && w)) return Axis.NORTH_SOUTH;
        if (e && w && !(n && s)) return Axis.EAST_WEST;
        if (piece != null) {
            String name = piece.name();
            if (name.startsWith("HIGHWAY_T_") || name.startsWith("HIGHWAY_TIN_")
                    || name.startsWith("HIGHWAY_TINM_")) {
                char side = name.charAt(name.length() - 1);
                return side == 'N' || side == 'S' ? Axis.EAST_WEST : Axis.NORTH_SOUTH;
            }
        }
        return n || s ? Axis.NORTH_SOUTH : Axis.EAST_WEST;
    }

    /**
     * Return every traffic approach that needs highway directional signage.
     * A street-joined T has both the through-highway approach and the joining
     * street approach. An X C-quadrant owns only its own incoming approach.
     */
    static List<Integer> incomingTrafficDirections(RoadType piece, Axis axis, boolean streetJoins) {
        if (piece == null) return List.of();
        List<Integer> directions = new ArrayList<>(2);
        directions.add(incomingTrafficDirection(piece, axis));
        String name = piece.name();
        if (streetJoins && (name.startsWith("HIGHWAY_T_")
                || name.startsWith("HIGHWAY_TIN_") || name.startsWith("HIGHWAY_TINM_"))) {
            int side = directionFromLetter(name.charAt(name.length() - 1));
            if (side >= 0) {
                int roadApproach = (side + 2) & 3;
                if (!directions.contains(roadApproach)) directions.add(roadApproach);
            }
        }
        return List.copyOf(directions);
    }

    private static int directionFromLetter(char side) {
        return switch (side) {
            case 'N' -> HighwaySignpostLayout.NORTH;
            case 'E' -> HighwaySignpostLayout.EAST;
            case 'S' -> HighwaySignpostLayout.SOUTH;
            case 'W' -> HighwaySignpostLayout.WEST;
            default -> -1;
        };
    }

    /**
     * Travel direction of the incoming lane. At a full X, each core quadrant
     * has exactly one incoming approach; its other direction belongs to the
     * outgoing lane and must not create a second signpost.
     */
    static int incomingTrafficDirection(RoadType piece, Axis axis) {
        int crossing = xCrossingIncomingDirection(piece);
        if (crossing >= 0) return crossing;

        if (piece == null) return axis == Axis.NORTH_SOUTH ? 0 : 1;
        String name = piece.name();
        if (name.startsWith("HIGHWAY_T_")) {
            char side = name.charAt(name.length() - 1);
            if (axis == Axis.NORTH_SOUTH) {
                return switch (side) {
                    case 'E' -> 0; // east-side lane travels north toward the T
                    case 'W' -> 2; // west-side lane travels south toward the T
                    default -> 0;
                };
            }
            return switch (side) {
                case 'N' -> 3; // north-side lane travels west toward the T
                case 'S' -> 1; // south-side lane travels east toward the T
                default -> 1;
            };
        }
        return axis == Axis.NORTH_SOUTH ? 0 : 1;
    }

    /** Required incoming direction for each of the four C quadrants of a full X. */
    private static int xCrossingIncomingDirection(RoadType piece) {
        if (piece == null) return -1;
        return switch (piece.name()) {
            case "HIGHWAY_C_NW" -> HighwaySignpostLayout.SOUTH; // sign faces north
            case "HIGHWAY_C_NE" -> HighwaySignpostLayout.WEST;  // sign faces east
            case "HIGHWAY_C_SW" -> HighwaySignpostLayout.EAST;  // sign faces west
            case "HIGHWAY_C_SE" -> HighwaySignpostLayout.NORTH; // sign faces south
            default -> -1;
        };
    }

    /** Sign boards face back toward the traffic approaching the junction. */
    static int facingDirection(int incomingTrafficDirection) {
        return (incomingTrafficDirection + 2) & 3;
    }
}
