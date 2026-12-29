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

    enum SignStyle { FULL, HALF_LEFT, HALF_RIGHT }

    /**
     * One entering approach and the chunk that owns its gantry. A joining
     * municipal road owns its own roadside gantry, so it is offset from the
     * highway piece that detected the connection.
     */
    record Approach(int incomingDirection, boolean streetApproach, SignStyle signStyle,
                    int anchorOffsetX, int anchorOffsetZ) {
        Approach(int incomingDirection, boolean streetApproach) {
            this(incomingDirection, streetApproach,
                    streetApproach ? SignStyle.HALF_RIGHT : SignStyle.FULL, 0, 0);
        }
        Approach(int incomingDirection, boolean streetApproach, SignStyle signStyle) {
            this(incomingDirection, streetApproach, signStyle, 0, 0);
        }
    }

    /** One physical arm's right-lane sign anchor, always outside the T core. */
    record TApproach(int incomingDirection, int coreX, int coreZ,
                     int missingArm, int armSide) { }

    /**
     * Finds the one T approach owned by this chunk. Sign anchors are on the
     * upstream lane chunk immediately before the 2x2 intersection core, never
     * in one of the four core chunks.
     *
     * For a two-chunk-wide band, the entering/right-hand lane is:
     * north arm: west lane; east arm: north lane;
     * south arm: east lane; west arm: south lane.
     */
    static TApproach pureHighwayTApproachForChunk(
            HighwayNetwork.Mask mask, int chunkX, int chunkZ) {
        TApproach found = null;
        for (int coreZ = chunkZ - 2; coreZ <= chunkZ + 1; coreZ++) {
            for (int coreX = chunkX - 2; coreX <= chunkX + 1; coreX++) {
                if (!(mask.at(coreX, coreZ) && mask.at(coreX + 1, coreZ)
                        && mask.at(coreX, coreZ + 1) && mask.at(coreX + 1, coreZ + 1))) {
                    continue;
                }
                boolean[] arms = {
                    mask.at(coreX, coreZ - 1) && mask.at(coreX + 1, coreZ - 1),
                    mask.at(coreX + 2, coreZ) && mask.at(coreX + 2, coreZ + 1),
                    mask.at(coreX, coreZ + 2) && mask.at(coreX + 1, coreZ + 2),
                    mask.at(coreX - 1, coreZ) && mask.at(coreX - 1, coreZ + 1)
                };
                int openArms = 0;
                int missingArm = -1;
                for (int side = 0; side < arms.length; side++) {
                    if (arms[side]) {
                        openArms++;
                    } else if (missingArm < 0) {
                        missingArm = side;
                    } else {
                        missingArm = -2;
                    }
                }
                if (openArms != 3 || missingArm < 0) continue;

                TApproach[] approaches = {
                    new TApproach(HighwaySignpostLayout.SOUTH,
                            coreX, coreZ - 1, missingArm, 0), // north arm, west/driver-right lane
                    new TApproach(HighwaySignpostLayout.WEST,
                            coreX + 2, coreZ, missingArm, 1), // east arm, north/driver-right lane
                    new TApproach(HighwaySignpostLayout.NORTH,
                            coreX + 1, coreZ + 2, missingArm, 2), // south arm, east/driver-right lane
                    new TApproach(HighwaySignpostLayout.EAST,
                            coreX - 1, coreZ + 1, missingArm, 3) // west arm, south/driver-right lane
                };
                for (int arm = 0; arm < approaches.length; arm++) {
                    if (!arms[arm]) continue;
                    TApproach approach = approaches[arm];
                    if (approach.coreX() != chunkX || approach.coreZ() != chunkZ) continue;
                    if (found != null && !found.equals(approach)) return null;
                    found = approach;
                }
            }
        }
        return found;
    }

    /** True for any chunk in a pure two-lane highway T's 2x2 intersection core. */
    static boolean isPureHighwayTCoreCell(
            HighwayNetwork.Mask mask, int chunkX, int chunkZ) {
        for (int coreZ = chunkZ - 1; coreZ <= chunkZ; coreZ++) {
            for (int coreX = chunkX - 1; coreX <= chunkX; coreX++) {
                if (!(mask.at(coreX, coreZ) && mask.at(coreX + 1, coreZ)
                        && mask.at(coreX, coreZ + 1) && mask.at(coreX + 1, coreZ + 1))) {
                    continue;
                }
                boolean north = mask.at(coreX, coreZ - 1) && mask.at(coreX + 1, coreZ - 1);
                boolean east = mask.at(coreX + 2, coreZ) && mask.at(coreX + 2, coreZ + 1);
                boolean south = mask.at(coreX, coreZ + 2) && mask.at(coreX + 1, coreZ + 2);
                boolean west = mask.at(coreX - 1, coreZ) && mask.at(coreX - 1, coreZ + 1);
                int count = (north ? 1 : 0) + (east ? 1 : 0)
                        + (south ? 1 : 0) + (west ? 1 : 0);
                if (count != 3) continue;
                if (chunkX >= coreX && chunkX <= coreX + 1
                        && chunkZ >= coreZ && chunkZ <= coreZ + 1) return true;
            }
        }
        return false;
    }

    /** Builds one selected highway approach plus its real adjoining-street approach(es). */
    static List<Approach> tCoreApproaches(int incomingDirection, int streetJoinMask) {
        if (incomingDirection < 0 || incomingDirection > 3) return List.of();
        List<Approach> result = new ArrayList<>(3);
        int firstJoin = firstSetDirection(streetJoinMask);
        SignStyle highwayStyle = firstJoin < 0
                ? SignStyle.FULL : halfStyleForJoin(incomingDirection, firstJoin);
        addApproach(result, incomingDirection, false, highwayStyle);
        for (int side = 0; side < 4; side++) {
            if ((streetJoinMask & (1 << side)) != 0) {
                addApproach(result, (side + 2) & 3, true, SignStyle.HALF_RIGHT, DX[side], DZ[side]);
            }
        }
        return List.copyOf(result);
    }

    /** Builds ordinary straight/T/X approach boards from actual side-street ownership. */
    static List<Approach> approachesForChunk(RoadType piece, Axis axis, int streetJoinMask) {
        int incoming = incomingTrafficDirection(piece, axis);
        if (incoming < 0 || incoming > 3) return List.of();
        if (streetJoinMask == 0) return List.of(new Approach(incoming, false, SignStyle.FULL));

        List<Approach> result = new ArrayList<>(3);
        int firstJoin = firstSetDirection(streetJoinMask);
        addApproach(result, incoming, false, halfStyleForJoin(incoming, firstJoin));
        for (int side = 0; side < 4; side++) {
            if ((streetJoinMask & (1 << side)) != 0) {
                addApproach(result, (side + 2) & 3, true, SignStyle.HALF_RIGHT, DX[side], DZ[side]);
            }
        }
        return List.copyOf(result);
    }

    /**
     * Select the visible text blade for one approach. A vehicle entering
     * from the joining road at a highway-road T must always be directed to
     * its RIGHT-hand highway exit. That is the right-arrow label (index 1),
     * regardless of the physical half-board needed by the through approach.
     */
    static int[] labelIndexesForApproach(boolean streetApproach, SignStyle signStyle) {
        if (streetApproach) return new int[]{1};
        return switch (signStyle) {
            case FULL -> new int[]{0, 1};
            case HALF_LEFT -> new int[]{0};
            case HALF_RIGHT -> new int[]{1};
        };
    }

    private static int firstSetDirection(int mask) {
        for (int direction = 0; direction < 4; direction++) {
            if ((mask & (1 << direction)) != 0) return direction;
        }
        return -1;
    }

    private static SignStyle halfStyleForJoin(int incomingDirection, int joinSide) {
        if (joinSide == ((incomingDirection + 1) & 3)) return SignStyle.HALF_RIGHT;
        if (joinSide == ((incomingDirection + 3) & 3)) return SignStyle.HALF_LEFT;
        return SignStyle.FULL;
    }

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
        // C quadrants own their individual approach only at a full X. A T core
        // is handled by pureHighwayTApproachForChunk(), which assigns each of the
        // three approaches to its own upstream chunk and never to a core cell.
        return name.startsWith("HIGHWAY_C_") && shape == HighwayNetwork.Shape.X;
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
                        SignStyle style = streetJoinMask == 0
                            ? SignStyle.FULL
                            : halfStyleForJoin(laneDirection, firstSetDirection(streetJoinMask));
                    addApproach(result, laneDirection, false, style);
                    }
                    break;
                }
            }
            // Keep real side-street approaches independent of the highway
            // through-lane classification; road-adjoinment rules are unchanged.
            for (int side = 0; side < 4; side++) {
                if ((streetJoinMask & (1 << side)) != 0) {
                    addApproach(result, (side + 2) & 3, true, SignStyle.HALF_RIGHT,
                            DX[side], DZ[side]);
                }
            }
        } else if (role == HighwayNetwork.BEND_OUTER) {
            // A street can join the bend only on the two sides away from
            // the highway arms; the connected arms themselves are not entries.
            int outwardA = (a + 2) & 3;
            int outwardB = (b + 2) & 3;
            if ((streetJoinMask & (1 << outwardA)) != 0) {
                addApproach(result, (outwardA + 2) & 3, true, SignStyle.HALF_RIGHT,
                        DX[outwardA], DZ[outwardA]);
            }
            if ((streetJoinMask & (1 << outwardB)) != 0) {
                addApproach(result, (outwardB + 2) & 3, true, SignStyle.HALF_RIGHT,
                        DX[outwardB], DZ[outwardB]);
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
        addApproach(approaches, incoming, street,
                street ? SignStyle.HALF_RIGHT : SignStyle.FULL);
    }

    private static void addApproach(List<Approach> approaches, int incoming,
                                    boolean street, SignStyle signStyle) {
        addApproach(approaches, incoming, street, signStyle, 0, 0);
    }

    private static void addApproach(List<Approach> approaches, int incoming,
                                    boolean street, SignStyle signStyle,
                                    int anchorOffsetX, int anchorOffsetZ) {
        for (int i = 0; i < approaches.size(); i++) {
            Approach existing = approaches.get(i);
            if (existing.incomingDirection() == incoming
                    && existing.anchorOffsetX() == anchorOffsetX
                    && existing.anchorOffsetZ() == anchorOffsetZ) {
                if (existing.signStyle() == SignStyle.FULL && signStyle != SignStyle.FULL) {
                    approaches.set(i, new Approach(incoming, existing.streetApproach(), signStyle,
                            anchorOffsetX, anchorOffsetZ));
                }
                return;
            }
        }
        approaches.add(new Approach(incoming, street, signStyle, anchorOffsetX, anchorOffsetZ));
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
