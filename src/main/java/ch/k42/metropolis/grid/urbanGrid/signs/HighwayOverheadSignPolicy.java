package ch.k42.metropolis.grid.urbanGrid.signs;

import ch.k42.metropolis.grid.urbanGrid.enums.RoadType;
import ch.k42.metropolis.grid.urbanGrid.highway.HighwayNetwork;
import java.util.ArrayList;
import java.util.List;

/** Direction and ownership rules for highway approach signposts. */
final class HighwayOverheadSignPolicy {
    enum Axis { NORTH_SOUTH, EAST_WEST }

    private HighwayOverheadSignPolicy() { }

    static boolean isCandidate(RoadType piece, boolean streetJoins, HighwayNetwork.Shape shape) {
        if (piece == null) return false;
        String name = piece.name();
        // Exactly one directional highway lane owns each signpost. At a T,
        // this is the incoming HIGHWAY_T_* lane, not its outgoing TIN partner.
        if (name.startsWith("HIGHWAY_T_")) return true;
        if (name.startsWith("HIGHWAY_TIN_") || name.startsWith("HIGHWAY_TINM_")) {
            return streetJoins && shape == HighwayNetwork.Shape.BEND;
        }
        // All four C quadrants own one approach sign at a full X.
        return name.startsWith("HIGHWAY_C_") && shape == HighwayNetwork.Shape.X;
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
