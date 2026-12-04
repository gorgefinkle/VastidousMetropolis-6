import ch.k42.metropolis.grid.urbanGrid.enums.PieceOpenness;
import ch.k42.metropolis.grid.urbanGrid.enums.RoadType;
import ch.k42.metropolis.grid.urbanGrid.layout.RoadShapes;
import ch.k42.metropolis.grid.urbanGrid.layout.WorldLayouts;
import ch.k42.metropolis.plugin.PluginConfig;
import java.io.File;
import java.lang.reflect.Proxy;
import java.lang.reflect.Field;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.Server;
import org.bukkit.configuration.file.YamlConfiguration;

/**
 * Seed-locked regression probe for the creek crossing at tile root (-320,-192).
 * The two approach parcels must retain their intended opening toward the creek
 * AND each must have a separate reciprocal connection into the planned street
 * network, so the crossing planner may use them as valid shore landings.
 */
public final class CreekRoadLandingProbe {
    private static final long SEED = 6506752079435209008L;

    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    private static boolean hasReciprocalRoadNeighbour(RoadShapes shapes, int x, int z) {
        int mine = shapes.opennessAt(x, z);
        int[] dx = {0, 1, 0, -1};
        int[] dz = {-1, 0, 1, 0};
        int[] side = {PieceOpenness.N, PieceOpenness.E, PieceOpenness.S, PieceOpenness.W};
        for (int i = 0; i < 4; i++) {
            if ((mine & side[i]) == 0) continue;
            int neighbour = shapes.opennessAt(x + dx[i], z + dz[i]);
            if ((neighbour & PieceOpenness.opposite(side[i])) != 0) return true;
        }
        return false;
    }

    public static void main(String[] args) {
        // PluginConfig logs while loading. Supply only the logger surface it
        // needs; the road planner itself is pure Java and must not need a live server.
        Server loggerOnlyServer = (Server) Proxy.newProxyInstance(
                Server.class.getClassLoader(), new Class<?>[]{Server.class},
                (proxy, method, arguments) -> method.getName().equals("getLogger")
                        ? Logger.getLogger("Metropolis-creek-probe") : null);
        try {
            Field serverField = Bukkit.class.getDeclaredField("server");
            serverField.setAccessible(true);
            serverField.set(null, loggerOnlyServer);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError("could not install logger-only Bukkit stub", failure);
        }

        // Match the checked-in generator defaults; PluginConfig's built-in
        // fallback values intentionally differ from the distributed config.
        PluginConfig.loadFromFile(YamlConfiguration.loadConfiguration(
                new File("src/main/resources/config.yml")));
        RoadShapes shapes = WorldLayouts.roadShapesFor(SEED);
        require(shapes != null, "seed must produce the world road plan");

        // Tile root (-320,-192), local row 53: west approach at local (40,53)
        // and east corner approach at local (44,53).
        int westX = -280, eastX = -276, z = -139;
        RoadType west = shapes.roadTypeAt(westX, z);
        RoadType east = shapes.roadTypeAt(eastX, z);
        int westMask = shapes.opennessAt(westX, z);
        int eastMask = shapes.opennessAt(eastX, z);

        require(west != null && PieceOpenness.opens(west, PieceOpenness.E),
                "west creek approach must open east toward the crossing; actual=" + west);
        require(east != null && PieceOpenness.opens(east, PieceOpenness.W),
                "east creek approach must open west toward the crossing; actual=" + east);
        require(hasReciprocalRoadNeighbour(shapes, westX, z),
                "west approach must also have a reciprocal planned street connection; mask=" + westMask);
        require(hasReciprocalRoadNeighbour(shapes, eastX, z),
                "east approach must also have a reciprocal planned street connection; mask=" + eastMask);

        System.out.println("PASS creek landing plan seed=" + SEED
                + " west=(" + westX + "," + z + ") " + west + " mask=" + westMask
                + " east=(" + eastX + "," + z + ") " + east + " mask=" + eastMask
                + " reciprocal landings=2");
    }
}
