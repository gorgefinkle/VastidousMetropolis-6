package ch.k42.metropolis.grid.urbanGrid.signs;

import ch.k42.metropolis.grid.urbanGrid.enums.RoadType;
import ch.k42.metropolis.grid.urbanGrid.highway.HighwayNetwork;

/** Pure highway-T selection and incoming-lane direction rules. */
final class HighwayOverheadSignPolicy {
    enum Axis { NORTH_SOUTH, EAST_WEST }

    private HighwayOverheadSignPolicy() { }

    static boolean isCandidate(RoadType piece, boolean streetJoins, HighwayNetwork.Shape shape) {
        if (piece == null) return false;
        String name = piece.name();
        // Exactly one directional lane is the T approach: the HIGHWAY_T_*
        // chunk. Its parallel TIN partner and the two C core chunks do not
        // get another highway gantry.
        if (name.startsWith("HIGHWAY_T_")) return true;
        // Preserve the existing road-joined bend signs, but never treat the
        // opposite TIN lane as the incoming approach to a highway T.
        if (name.startsWith("HIGHWAY_TIN_") || name.startsWith("HIGHWAY_TINM_")) {
            return streetJoins && shape == HighwayNetwork.Shape.BEND;
        }
        // Four-way crossings retain their separate canonical sign support.
        return name.startsWith("HIGHWAY_C_") && shape == HighwayNetwork.Shape.X;
    }

    static Axis axis(HighwayNetwork.Mask mask, int x, int z,
                     RoadType piece, HighwayNetwork.Shape shape) {
        boolean n = mask.at(x, z - 1), e = mask.at(x + 1, z);
        boolean s = mask.at(x, z + 1), w = mask.at(x - 1, z);
        if (n && s && !(e && w)) return Axis.NORTH_SOUTH;
        if (e && w && !(n && s)) return Axis.EAST_WEST;
        if (shape == HighwayNetwork.Shape.X) return Axis.NORTH_SOUTH;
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
     * Travel direction of this directional highway lane as it approaches the T.
     * The T suffix identifies the adjoining street side, not the traffic
     * direction. On a right-hand-traffic two-lane highway, that side identifies
     * which of the two one-chunk lanes is the incoming lane.
     *
     * Returns the direction traffic travels toward the junction. The sign face
     * is placed opposite this direction so drivers see it as they approach.
     */
    static int incomingTrafficDirection(RoadType piece, Axis axis) {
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

    /** Sign boards face back toward the traffic approaching the junction. */
    static int facingDirection(int incomingTrafficDirection) {
        return (incomingTrafficDirection + 2) & 3;
    }
}
