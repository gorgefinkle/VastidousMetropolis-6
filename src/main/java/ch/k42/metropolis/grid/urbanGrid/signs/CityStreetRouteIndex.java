package ch.k42.metropolis.grid.urbanGrid.signs;

import ch.k42.metropolis.grid.urbanGrid.enums.PieceOpenness;
import ch.k42.metropolis.grid.urbanGrid.enums.RoadType;
import ch.k42.metropolis.grid.urbanGrid.highway.HighwayNetwork;
import ch.k42.metropolis.grid.urbanGrid.highway.HighwayNetworks;
import ch.k42.metropolis.grid.urbanGrid.layout.RoadShapes;
import ch.k42.metropolis.grid.urbanGrid.layout.WorldLayout;
import ch.k42.metropolis.grid.urbanGrid.layout.WorldLayouts;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.plugin.Plugin;

/**
 * Immutable, city-wide street route names built from the authoritative planned road pieces.
 * X-running components receive local ordinal street names; Z-running components receive distinct
 * seed-stable proper names. Connectivity comes from StreetRouteTopology, never loaded chunks.
 */
public final class CityStreetRouteIndex {
    public static final int NORTH = 0, EAST = 1, SOUTH = 2, WEST = 3;

    private static final String[] STREET_ROOTS = {
        "Oak", "Maple", "Cedar", "Pine", "Elm", "Birch", "Ash", "Willow", "Chestnut", "Walnut",
        "Sycamore", "Juniper", "Magnolia", "Poplar", "Spruce", "Beech", "Hemlock", "Laurel", "Hickory",
        "Dogwood", "River", "Lake", "Hill", "Church", "Market", "Main", "Broad", "Union", "Washington",
        "Jefferson", "Franklin", "Lincoln", "Madison", "Grant", "Park", "Garden", "Prospect", "Highland",
        "Meadow", "Orchard", "College", "Depot", "Mill", "Foundry", "Harbor", "Quarry", "Sunset", "Ridge",
        "Valley", "Spring", "Veterans", "Liberty", "Memorial", "Civic", "Central", "Railway", "Station"
    };
    private static final String[] STREET_SUFFIXES = {
        "Street", "Avenue", "Road", "Boulevard", "Drive", "Lane", "Way", "Court", "Highway"
    };
    private static final String[] PREFERRED_STREET_NAMES = {
        "Alder Street", "Reedway Street", "Woodstock Boulevard", "Hilyard Street", "Bybee Blvd"
    };
    private static final int CACHE_LIMIT = 256;
    private static final ConcurrentHashMap<String, CityStreetRouteIndex> CACHE = new ConcurrentHashMap<>();

    /** Route indexes are pure deterministic city snapshots; eviction only causes a rebuild. */
    public static void clearCache() {
        CACHE.clear();
    }

    public enum Axis { X, Z }

    public static final class Route {
        private final String id;
        private final String name;
        private final Axis axis;

        private Route(String id, String name, Axis axis) {
            this.id = id;
            this.name = name;
            this.axis = axis;
        }

        public String id() { return id; }
        public String name() { return name; }
        public Axis axis() { return axis; }

        @Override public String toString() { return name + " [" + id + "]"; }
    }

    private record CityKey(String worldId, long seed, int a, int b) { }

    private final Map<StreetRouteTopology.Port, Route> routeByPort;

    private CityStreetRouteIndex(Map<StreetRouteTopology.Port, Route> routeByPort) {
        this.routeByPort = Map.copyOf(routeByPort);
    }

    /** Returns the index for the accepted city containing this chunk, or null outside all city boxes. */
    public static CityStreetRouteIndex forChunk(World world, int chunkX, int chunkZ) {
        if (world == null) return null;
        HighwayNetwork network = HighwayNetworks.forSeed(world.getSeed());
        HighwayNetwork.City city = network.cityContaining(chunkX, chunkZ);
        if (city == null) return null;
        CityKey key = new CityKey(world.getUID().toString(), world.getSeed(), city.a, city.b);
        CityStreetRouteIndex index = CACHE.computeIfAbsent(key.toString(),
                ignored -> build(world, network, city));
        if (CACHE.size() > CACHE_LIMIT) {
            ch.k42.metropolis.grid.urbanGrid.wild.SpatialCache.prune(
                    CACHE, CACHE_LIMIT, CACHE_LIMIT * 3 / 4);
        }
        return index;
    }

    /** The route identity leaving this street chunk on the specified side, or null if it is not open. */
    public Route routeAt(int chunkX, int chunkZ, int direction) {
        if (direction < NORTH || direction > WEST) return null;
        return routeByPort.get(new StreetRouteTopology.Port(chunkX, chunkZ, direction));
    }

    /** Open sides mapped to their own route identities, in N/E/S/W order. */
    public Map<Integer, Route> routesAt(int chunkX, int chunkZ) {
        Map<Integer, Route> result = new LinkedHashMap<>();
        for (int direction = NORTH; direction <= WEST; direction++) {
            Route route = routeAt(chunkX, chunkZ, direction);
            if (route != null) result.put(direction, route);
        }
        return result;
    }

    private static CityStreetRouteIndex build(World world, HighwayNetwork network, HighwayNetwork.City city) {
        WorldLayout layout = WorldLayouts.forSeed(world.getSeed());
        RoadShapes shapes = WorldLayouts.roadShapesFor(world.getSeed());
        if (layout == null || shapes == null || !city.present) return new CityStreetRouteIndex(Map.of());

        // Enumerate the accepted city's chunk window, but resolve piece geometry only for planned
        // streets. This keeps the route index independent of generated/loaded neighbours and avoids
        // asking the highway-lane resolver to inspect every non-street cell.
        Map<Long, Integer> masks = new java.util.HashMap<>();
        for (int z = city.z0; z <= city.z1; z++) {
            for (int x = city.x0; x <= city.x1; x++) {
                if (!shapes.isRoadStreet(x, z)) continue;
                RoadType piece = shapes.roadTypeAt(x, z);
                if (piece == null || !piece.name().startsWith("STREET_")) continue;
                int mask = PieceOpenness.sides(piece);
                if (mask != 0) masks.put(StreetRouteTopology.cellKey(x, z), mask);
            }
        }
        if (masks.isEmpty()) return new CityStreetRouteIndex(Map.of());

        List<StreetRouteTopology.Component> xRoutes = new ArrayList<>();
        List<StreetRouteTopology.Component> zRoutes = new ArrayList<>();
        for (StreetRouteTopology.Component component : StreetRouteTopology.components(masks)) {
            if (component.axis() == StreetRouteTopology.Axis.X) xRoutes.add(component);
            else zRoutes.add(component);
        }
        xRoutes.sort(Comparator.comparingInt(StreetRouteTopology.Component::minZ)
                .thenComparingInt(StreetRouteTopology.Component::minX)
                .thenComparingInt(StreetRouteTopology.Component::maxX));
        zRoutes.sort(Comparator.comparingInt(StreetRouteTopology.Component::minX)
                .thenComparingInt(StreetRouteTopology.Component::minZ)
                .thenComparingInt(StreetRouteTopology.Component::maxZ));

        Map<StreetRouteTopology.Port, Route> result = new java.util.HashMap<>();
        int number = 1;
        for (StreetRouteTopology.Component component : xRoutes) {
            String id = "city:" + city.a + ":" + city.b + ":" + component.id();
            Route route = new Route(id, ordinal(number++) + " Street", Axis.X);
            for (StreetRouteTopology.Port port : component.ports()) result.put(port, route);
        }

        // Z street names are unique within the city and assigned in stable west-to-east route order.
        Set<String> namesUsed = new HashSet<>();
        String[] preferredStreetNames = configuredNames("namedStreetNames", PREFERRED_STREET_NAMES);
        String[] streetRoots = configuredNames("namedStreetRoots", STREET_ROOTS);
        String[] streetSuffixes = configuredNames("namedStreetSuffixes", STREET_SUFFIXES);
        for (StreetRouteTopology.Component component : zRoutes) {
            long hash = mix(world.getSeed() ^ ((long) city.a * 0x9E3779B97F4A7C15L)
                    ^ ((long) city.b * 0xC2B2AE3D27D4EB4FL)
                    ^ ((long) component.minX() * 0x165667B19E3779F9L)
                    ^ ((long) component.minZ() * 0x85EBCA77C2B2AE63L)
                    ^ ((long) component.maxX() << 17) ^ component.maxZ());
            String name = preferredName(hash, preferredStreetNames, namesUsed);
            if (name == null) {
                int first = Math.floorMod(hash, streetRoots.length * streetSuffixes.length);
                int combinations = streetRoots.length * streetSuffixes.length;
                for (int offset = 0; offset < combinations; offset++) {
                    int index = (first + offset) % combinations;
                    String candidate = streetRoots[index / streetSuffixes.length]
                            + " " + streetSuffixes[index % streetSuffixes.length];
                    if (namesUsed.add(candidate.toLowerCase(Locale.ROOT))) {
                        name = candidate;
                        break;
                    }
                }
            }
            if (name == null) name = "Named Street " + (namesUsed.size() + 1);
            String id = "city:" + city.a + ":" + city.b + ":" + component.id();
            Route route = new Route(id, name, Axis.Z);
            for (StreetRouteTopology.Port port : component.ports()) result.put(port, route);
        }
        return new CityStreetRouteIndex(result);
    }


    /**
     * Deterministic fallback for accepted road extensions that are not part of
     * the immutable city route graph. East/west roads share a name by chunk Z;
     * north/south roads share a name by chunk X. Thus every segment on the
     * same local line receives the same name, regardless of generation order.
     */
    public static Route fallbackRouteAt(World world, int chunkX, int chunkZ, int direction) {
        if (world == null || direction < NORTH || direction > WEST) return null;
        boolean axisX = direction == EAST || direction == WEST;
        int line = axisX ? chunkZ : chunkX;
        long axisSalt = axisX ? 0x58A7D1E4C39B2F61L : 0x2D6F8A91B4C357E9L;
        long hash = mix(world.getSeed() ^ axisSalt ^ ((long) line * 0x9E3779B97F4A7C15L));
        String[] preferred = configuredNames("namedStreetNames", PREFERRED_STREET_NAMES);
        String baseName;
        if (preferred.length > 0) {
            baseName = preferred[Math.floorMod(hash, preferred.length)];
        } else {
            String[] roots = configuredNames("namedStreetRoots", STREET_ROOTS);
            String[] suffixes = configuredNames("namedStreetSuffixes", STREET_SUFFIXES);
            baseName = roots[Math.floorMod(hash, roots.length)] + " "
                    + suffixes[Math.floorMod(hash >>> 17, suffixes.length)];
        }
        // Keep the route's player-facing label as the configured street name.
        // The axis and coordinate discriminator belongs only in the internal ID;
        // leaking it into the label produced suffixes such as "E/W p71" on signs.
        String id = "fallback:" + (axisX ? "X:" : "Z:") + line;
        return new Route(id, baseName, axisX ? Axis.X : Axis.Z);
    }

    private static String preferredName(long hash, String[] candidates, Set<String> namesUsed) {
        if (candidates.length == 0) return null;
        int first = Math.floorMod(hash, candidates.length);
        for (int offset = 0; offset < candidates.length; offset++) {
            String candidate = candidates[(first + offset) % candidates.length].trim();
            String key = candidate.toLowerCase(Locale.ROOT);
            if (!candidate.isBlank() && namesUsed.add(key)) return candidate;
        }
        return null;
    }

    private static String[] configuredNames(String key, String[] fallback) {
        Plugin plugin = Bukkit.getPluginManager().getPlugin("Metropolis");
        if (plugin == null) return fallback;
        List<String> configured = plugin.getConfig().getStringList("generator.streetSigns." + key);
        List<String> usable = configured.stream().filter(value -> value != null && !value.isBlank())
                .map(String::trim).distinct().toList();
        return usable.isEmpty() ? fallback : usable.toArray(String[]::new);
    }

    private static String ordinal(int value) {
        int mod100 = value % 100;
        String suffix = mod100 >= 11 && mod100 <= 13 ? "th" : switch (value % 10) {
            case 1 -> "st";
            case 2 -> "nd";
            case 3 -> "rd";
            default -> "th";
        };
        return value + suffix;
    }

    private static long mix(long value) {
        value += 0x9E3779B97F4A7C15L;
        value = (value ^ (value >>> 30)) * 0xBF58476D1CE4E5B9L;
        value = (value ^ (value >>> 27)) * 0x94D049BB133111EBL;
        return value ^ (value >>> 31);
    }
}
