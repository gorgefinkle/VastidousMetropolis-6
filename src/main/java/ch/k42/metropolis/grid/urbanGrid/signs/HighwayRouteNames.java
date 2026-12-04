package ch.k42.metropolis.grid.urbanGrid.signs;

import ch.k42.metropolis.grid.urbanGrid.highway.HighwayNetwork;
import ch.k42.metropolis.grid.urbanGrid.highway.HighwayNetworks;
import ch.k42.metropolis.plugin.CityNameExporter;
import ch.k42.metropolis.plugin.PluginConfig;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.plugin.Plugin;

/**
 * Names highways by their actual planned network role, never by X/Z street numbering.
 *
 * Each city's ring is one named loop; the inner east-west and north-south axes have separate
 * names; every surviving intercity link shares one world-wide connector identity, including
 * its bends and junction approaches.
 */
public final class HighwayRouteNames {
    public enum Role { CITY_RING, CITY_EAST_WEST, CITY_NORTH_SOUTH, INTERCITY_CONNECTOR }

    public static final class Route {
        private final String id;
        private final String name;
        private final Role role;

        private Route(String id, String name, Role role) {
            this.id = id;
            this.name = name;
            this.role = role;
        }
        public String id() { return id; }
        public String name() { return name; }
        public Role role() { return role; }
    }

    private static final String[] CONNECTOR_NAMES = {
        "Meridian Highway", "Pioneer Parkway", "Continental Route", "Heritage Expressway",
        "Founders Highway", "Liberty Parkway", "Frontier Expressway", "Union Highway"
    };

    private HighwayRouteNames() { }

    /** Name of the highway occupying the specified port of a planned highway lane. */
    public static Route routeAt(World world, int chunkX, int chunkZ, int direction) {
        if (world == null || direction < CityStreetRouteIndex.NORTH || direction > CityStreetRouteIndex.WEST)
            return null;
        long seed = world.getSeed();
        HighwayNetwork network = HighwayNetworks.forSeed(seed);
        HighwayNetwork.City city = network.cityContaining(chunkX, chunkZ);

        // A port leaving a city's ring and entering a planned intercity link belongs to the
        // shared connector, not to the ring or to either central through-axis.
        int nx = chunkX + dx(direction), nz = chunkZ + dz(direction);
        if (isLinkCell(network, nx, nz) && (city == null || !city.boxContains(nx, nz)))
            return connector(seed);

        if (city != null) {
            boolean horizontal = direction == CityStreetRouteIndex.EAST || direction == CityStreetRouteIndex.WEST;
            boolean vertical = direction == CityStreetRouteIndex.NORTH || direction == CityStreetRouteIndex.SOUTH;

            if (horizontal && (chunkZ == city.cz || chunkZ == city.cz + 1))
                return new Route("city:" + city.a + ":" + city.b + ":through-x",
                        CityNameExporter.nameFor(world, city.a, city.b) + " " + configuredString("cityEastWestSuffix", "Boulevard"), Role.CITY_EAST_WEST);
            if (vertical && (chunkX == city.cx || chunkX == city.cx + 1))
                return new Route("city:" + city.a + ":" + city.b + ":through-z",
                        CityNameExporter.nameFor(world, city.a, city.b) + " " + configuredString("cityNorthSouthSuffix", "Boulevard"), Role.CITY_NORTH_SOUTH);

            // Tangential travel along the four perimeter bands is one continuous ring identity.
            boolean ringTangent = horizontal
                    ? (chunkZ == city.z0 || chunkZ == city.z0 + 1
                       || chunkZ == city.z1 - 1 || chunkZ == city.z1)
                    : (chunkX == city.x0 || chunkX == city.x0 + 1
                       || chunkX == city.x1 - 1 || chunkX == city.x1);
            if (ringTangent)
                return new Route("city:" + city.a + ":" + city.b + ":ring",
                        CityNameExporter.nameFor(world, city.a, city.b) + " " + configuredString("cityRingSuffix", "Beltway"), Role.CITY_RING);

            // A surviving lane inside a partial coastal city can be a retained spoke. Keep it
            // under the appropriate city axis identity rather than manufacturing an X/Z name.
            if (horizontal)
                return new Route("city:" + city.a + ":" + city.b + ":through-x",
                        CityNameExporter.nameFor(world, city.a, city.b) + " Boulevard", Role.CITY_EAST_WEST);
            if (vertical)
                return new Route("city:" + city.a + ":" + city.b + ":through-z",
                        CityNameExporter.nameFor(world, city.a, city.b) + " Boulevard", Role.CITY_NORTH_SOUTH);
        }

        // Link rectangles outside city boxes are all one interconnected highway route.
        if (isLinkCell(network, chunkX, chunkZ)) return connector(seed);
        return null;
    }

    private static Route connector(long seed) {
        String[] names = configuredConnectorNames();
        String name = names[Math.floorMod(mix(seed ^ 0x4D4554524F484947L), names.length)];
        return new Route("world:intercity-connector", name, Role.INTERCITY_CONNECTOR);
    }


    private static String configuredString(String key, String fallback) {
        Plugin plugin = Bukkit.getPluginManager().getPlugin("Metropolis");
        if (plugin == null) return fallback;
        String value = plugin.getConfig().getString("generator.streetSigns.highways." + key, fallback);
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private static String[] configuredConnectorNames() {
        Plugin plugin = Bukkit.getPluginManager().getPlugin("Metropolis");
        if (plugin == null) return CONNECTOR_NAMES;
        List<String> configured = plugin.getConfig().getStringList("generator.streetSigns.highways.intercityConnectorNames");
        List<String> usable = configured.stream().filter(value -> value != null && !value.isBlank())
                .map(String::trim).distinct().toList();
        return usable.isEmpty() ? CONNECTOR_NAMES : usable.toArray(String[]::new);
    }

    private static boolean isLinkCell(HighwayNetwork network, int x, int z) {
        int spacing = Math.max(16, PluginConfig.getCityRingsSpacing());
        int a = Math.floorDiv(x, spacing), b = Math.floorDiv(z, spacing);
        List<HighwayNetwork.Link> links = network.linksAmong(a - 2, b - 2, a + 2, b + 2);
        for (HighwayNetwork.Link link : links) {
            for (HighwayNetwork.Rect rect : link.rects) {
                if (rect.contains(x, z)) return true;
            }
        }
        return false;
    }

    private static int dx(int direction) {
        return direction == CityStreetRouteIndex.EAST ? 1
                : direction == CityStreetRouteIndex.WEST ? -1 : 0;
    }
    private static int dz(int direction) {
        return direction == CityStreetRouteIndex.SOUTH ? 1
                : direction == CityStreetRouteIndex.NORTH ? -1 : 0;
    }

    private static long mix(long value) {
        value += 0x9E3779B97F4A7C15L;
        value = (value ^ (value >>> 30)) * 0xBF58476D1CE4E5B9L;
        value = (value ^ (value >>> 27)) * 0x94D049BB133111EBL;
        return value ^ (value >>> 31);
    }
}
