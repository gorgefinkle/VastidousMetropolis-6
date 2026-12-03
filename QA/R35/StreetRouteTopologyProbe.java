package ch.k42.metropolis.grid.urbanGrid.signs;

import ch.k42.metropolis.grid.urbanGrid.enums.PieceOpenness;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Pure topology regression for X, T, right-angle corner, dead-end and disconnected street routes. */
public final class StreetRouteTopologyProbe {
    private static void must(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static Map<Long, Integer> map(int[][] cells) {
        Map<Long, Integer> result = new LinkedHashMap<>();
        for (int[] cell : cells) result.put(StreetRouteTopology.cellKey(cell[0], cell[1]), cell[2]);
        return result;
    }

    private static long routes(List<StreetRouteTopology.Component> components, StreetRouteTopology.Axis axis) {
        return components.stream().filter(c -> c.axis() == axis).count();
    }

    public static void main(String[] args) {
        // A straight X-running street stays one route across adjacent cells.
        var straight = StreetRouteTopology.components(map(new int[][]{
            {0, 0, PieceOpenness.E | PieceOpenness.W},
            {1, 0, PieceOpenness.E | PieceOpenness.W}
        }));
        must(straight.size() == 1 && straight.get(0).axis() == StreetRouteTopology.Axis.X,
                "straight X street did not remain one route");

        // At an X, opposite axes continue independently; they never merge into one route.
        var cross = StreetRouteTopology.components(map(new int[][]{
            {0, 0, PieceOpenness.ALL},
            {0, -1, PieceOpenness.S},
            {0, 1, PieceOpenness.N},
            {-1, 0, PieceOpenness.E},
            {1, 0, PieceOpenness.W}
        }));
        must(cross.size() == 2, "X intersection must produce exactly two routes");
        must(routes(cross, StreetRouteTopology.Axis.X) == 1, "X east-west route missing");
        must(routes(cross, StreetRouteTopology.Axis.Z) == 1, "X north-south route missing");

        // At a T, the through N/S road continues and the east branch is a separate route.
        var tee = StreetRouteTopology.components(map(new int[][]{
            {0, 0, PieceOpenness.N | PieceOpenness.S | PieceOpenness.E},
            {0, -1, PieceOpenness.S},
            {0, 1, PieceOpenness.N},
            {1, 0, PieceOpenness.W}
        }));
        must(tee.size() == 2, "T intersection must produce through route plus terminating branch");
        must(routes(tee, StreetRouteTopology.Axis.Z) == 1, "T through route did not continue north/south");
        must(routes(tee, StreetRouteTopology.Axis.X) == 1, "T branch did not terminate as its own route");

        // A 90-degree bend has two different route identities, not a name carried around the bend.
        var bend = StreetRouteTopology.components(map(new int[][]{
            {0, 0, PieceOpenness.N | PieceOpenness.E},
            {0, -1, PieceOpenness.S},
            {1, 0, PieceOpenness.W}
        }));
        must(bend.size() == 2, "right-angle bend must split into two routes");
        must(routes(bend, StreetRouteTopology.Axis.X) == 1, "east-west bend leg missing");
        must(routes(bend, StreetRouteTopology.Axis.Z) == 1, "north-south bend leg missing");

        // A dead-end chain has one stable route component.
        var deadEnd = StreetRouteTopology.components(map(new int[][]{
            {0, 0, PieceOpenness.N},
            {0, -1, PieceOpenness.S}
        }));
        must(deadEnd.size() == 1, "dead-end route should remain one connected component");

        // Separate, disconnected X streets at the same Z coordinate must not share an identity.
        var separated = StreetRouteTopology.components(map(new int[][]{
            {0, 0, PieceOpenness.E | PieceOpenness.W},
            {1, 0, PieceOpenness.E | PieceOpenness.W},
            {5, 0, PieceOpenness.E | PieceOpenness.W},
            {6, 0, PieceOpenness.E | PieceOpenness.W}
        }));
        must(separated.size() == 2, "disconnected roads on one coordinate line were incorrectly merged");
        must(!separated.get(0).id().equals(separated.get(1).id()), "disconnected roads share route identity");

        // Reversing insertion order must not change the sorted component IDs or route axes.
        Map<Long, Integer> reverse = new LinkedHashMap<>();
        int[][] cells = {
            {6, 0, PieceOpenness.E | PieceOpenness.W},
            {5, 0, PieceOpenness.E | PieceOpenness.W},
            {1, 0, PieceOpenness.E | PieceOpenness.W},
            {0, 0, PieceOpenness.E | PieceOpenness.W}
        };
        for (int[] cell : cells) reverse.put(StreetRouteTopology.cellKey(cell[0], cell[1]), cell[2]);
        var reordered = StreetRouteTopology.components(reverse);
        must(separated.stream().map(StreetRouteTopology.Component::id).toList()
                .equals(reordered.stream().map(StreetRouteTopology.Component::id).toList()),
                "route identity changed with input insertion order");

        System.out.println("PASS StreetRouteTopologyProbe: straight, X, T, corner, dead-end, disconnected and deterministic ordering");
    }
}
