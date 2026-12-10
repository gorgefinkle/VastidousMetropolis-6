package ch.k42.metropolis.grid.urbanGrid.signs;

import ch.k42.metropolis.grid.urbanGrid.enums.PieceOpenness;
import ch.k42.metropolis.grid.urbanGrid.enums.RoadType;
import java.util.List;

/** Deterministic corner ownership for generated municipal street-name posts. */
public final class StreetSignCornerPolicy {
    private static final int[][] CORNERS = {
        {PieceOpenness.N, PieceOpenness.W}, // NW
        {PieceOpenness.N, PieceOpenness.E}, // NE
        {PieceOpenness.S, PieceOpenness.E}, // SE
        {PieceOpenness.S, PieceOpenness.W}  // SW
    };

    private StreetSignCornerPolicy() { }

    /**
     * X: two diagonally opposite posts. T: one post at the left of the stem
     * approach, leaving the right corner clear for a roadside STOP sign.
     * Bends and dead ends keep one post; straight pieces get none.
     */
    public static List<Integer> cornersFor(RoadType piece) {
        int open = PieceOpenness.sides(piece);
        int count = Integer.bitCount(open);
        if (count == 4) return List.of(1, 3);
        if (count == 3 && piece != null) {
            String name = piece.name();
            if (name.startsWith("STREET_T_") || name.startsWith("HIGHWAY_T_")
                    || name.startsWith("HIGHWAY_TIN_") || name.startsWith("HIGHWAY_TINM_")) {
                return switch (name.charAt(name.length() - 1)) {
                    case 'N' -> List.of(0);
                    case 'E' -> List.of(1);
                    case 'S' -> List.of(2);
                    case 'W' -> List.of(3);
                    default -> List.of();
                };
            }
            return List.of();
        }
        if (count == 1) {
            int direction = 1 << Integer.numberOfTrailingZeros(open);
            return List.of(switch (direction) {
                case PieceOpenness.N -> 0;
                case PieceOpenness.E -> 1;
                case PieceOpenness.S -> 2;
                case PieceOpenness.W -> 3;
                default -> 0;
            });
        }
        if (count == 2) {
            for (int i = 0; i < CORNERS.length; i++) {
                int[] pair = CORNERS[i];
                if ((open & pair[0]) != 0 && (open & pair[1]) != 0) return List.of(i);
            }
        }
        return List.of();
    }
}
