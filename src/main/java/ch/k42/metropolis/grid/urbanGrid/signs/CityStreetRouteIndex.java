package ch.k42.metropolis.grid.urbanGrid.signs;

import ch.k42.metropolis.grid.urbanGrid.enums.PieceOpenness;
import ch.k42.metropolis.grid.urbanGrid.enums.RoadType;
import ch.k42.metropolis.grid.urbanGrid.highway.HighwayNetwork;
import ch.k42.metropolis.grid.urbanGrid.highway.HighwayNetworks;
import ch.k42.metropolis.grid.urbanGrid.layout.RoadShapes;
import ch.k42.metropolis.grid.urbanGrid.layout.WorldLayout;
import ch.k42.metropolis.grid.urbanGrid.layout.WorldLayouts;
import ch.k42.metropolis.plugin.CityNameExporter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.World;

/**
 * Immutable, city-wide street route names built from the authoritative planned road pieces.
 *
 * A route is a connected component of half-edges. Opposite openings inside a road piece are
 * paired (straight-through continuation); perpendicular openings are deliberately NOT paired.
 * Consequently a T's through road keeps its identity while its branch terminates, and a corner
 * creates two different route identities. No loaded chunks or generation order are consulted.
 */
public final class CityStreetRouteIndex {
    public static final int NORTH = 0, EAST = 1, SOUTH = 2, WEST = 3;
    private static final int[] DX = {0, 1, 0, -1};
    private static final int[] DZ = {-1, 0, 1, 0};
    private static final String[] TREE_AND_CIVIC_NAMES = {
        "Oak", "Maple", "Cedar", "Pine", "Elm", "Birch", "Ash", "Willow", "Chestnut", "Walnut",
        "Sycamore", "Juniper", "Magnolia", "Poplar", "Spruce", "Beech", "Hemlock", "Laurel", "Hickory",
        "Dogwood", "River", "Lake", "Hill", "Church", "Market", "Main", "Broad", "Union", "Washington",
        "Jefferson", "Franklin", "Lincoln", "Madison", "Grant", "Park", "Garden", "Prospect", "Highland",
        "Meadow", "Orchard", "College", "Depot", "Mill", "Foundry", "Harbor", "Quarry", "Sunset", "Ridge",
        "Valley", "Spring", "Veterans", "Liberty", "Memorial", "Civic", "Central", "Railway", "Station"
    };
    private static final String[] STREET_SUFFIXES = {
        "Street", "Avenue", "Road", "Drive", "Boulevard", "Lane", "Way", "Place", "Court"
    };
    private static final Map<String, CityStreetRouteIndex> CACHE = new ConcurrentHashMap<>();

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

    private record Port(int x, int z, int direction) { }
    private record CityKey(String worldId, long seed, int a, int b) { }

    private static final class Draft {
        final List<Port> ports = new ArrayList<>();
        int minX = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        Axis axis;

        void add(Port port) {
            ports.add(port);
            minX = Math.min(minX, port.x());
            minZ = Math.min(minZ, port.z());
            maxX = Math.max(maxX, port.x());
            maxZ = Math.max(maxZ, port.z());
            Axis found = (port.direction() == EAST || port.direction() == WEST) ? Axis.X : Axis.Z;
            if (axis == null) axis = found;
            else if (axis != found) throw new IllegalStateException("A street route changed axis without a corner break");
        }

        String id() {
            return (axis == Axis.X ? "X" : "Z") + ":" + minX + ":" + minZ + ":" + maxX + ":" + maxZ;
        }
    }

    private final Map<Port, Route> routeByPort;

    private CityStreetRouteIndex(Map<Port, Route> routeByPort) {
        this.routeByPort = Map.copyOf(routeByPort);
    }

    /** Returns the index for the accepted city containing this chunk, or null outside all city boxes. */
    public static CityStreetRouteIndex forChunk(World world, int chunkX, int chunkZ) {
        if (world == null) return null;
        HighwayNetwork network = HighwayNetworks.forSeed(world.getSeed());
        HighwayNetwork.City city = network.cityContaining(chunkX, chunkZ);
        if (city == null) return null;
        CityKey key = new CityKey(world.getUID().toString(), world.getSeed(), city.a, city.b);
        return CACHE.computeIfAbsent(key.toString(), ignored ->
                build(world, network, city, CityNameExporter.nameFor(world, city.a, city.b)));
    }

    /** The route identity leaving this street chunk on the specified side, or null if it is not open. */
    public Route routeAt(int chunkX, int chunkZ, int direction) {
        if (direction < NORTH || direction > WEST) return null;
        return routeByPort.get(new Port(chunkX, chunkZ, direction));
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

    private static CityStreetRouteIndex build(World world, HighwayNetwork network,
                                               HighwayNetwork.City city, String cityName) {
        WorldLayout layout = WorldLayouts.forSeed(world.getSeed());
        RoadShapes shapes = WorldLayouts.roadShapesFor(world.getSeed());
        if (layout == null || shapes == null || !city.present) return new CityStreetRouteIndex(Map.of());

        // Build the planned street-port mask for the entire accepted city. Highway lane pieces
        // are excluded here and receive their own route policy in HighwayRouteNames.
        Map<Long, Integer> masks = new HashMap<>();
        for (int z = city.z0; z <= city.z1; z++) {
            for (int x = city.x0; x <= city.x1; x++) {
                RoadType piece = shapes.roadTypeAt(x, z);
                if (piece == null || !piece.name().startsWith("STREET_")) continue;
                int mask = PieceOpenness.sides(piece);
                if (mask != 0) masks.put(key(x, z), mask);
            }
        }
        if (masks.isEmpty()) return new CityStreetRouteIndex(Map.of());

        Map<Port, Port> parent = new HashMap<>();
        for (Map.Entry<Long, Integer> entry : masks.entrySet()) {
            int x = (int) (entry.getKey() >> 32);
            int z = (int) (long) entry.getKey();
            int mask = entry.getValue();
            for (int direction = NORTH; direction <= WEST; direction++) {
                if ((mask & bit(direction)) == 0) continue;
                Port port = new Port(x, z, direction);
                parent.put(port, port);
            }
        }

        // Pair opposite ports within a piece. This is the decisive topology rule:
        // N/S and E/W continue; a perpendicular branch or a 90-degree bend does not.
        for (Map.Entry<Long, Integer> entry : masks.entrySet()) {
            int x = (int) (entry.getKey() >> 32);
            int z = (int) (long) entry.getKey();
            int mask = entry.getValue();
            if ((mask & (PieceOpenness.N | PieceOpenness.S)) == (PieceOpenness.N | PieceOpenness.S))
                union(parent, new Port(x, z, NORTH), new Port(x, z, SOUTH));
            if ((mask & (PieceOpenness.E | PieceOpenness.W)) == (PieceOpenness.E | PieceOpenness.W))
                union(parent, new Port(x, z, EAST), new Port(x, z, WEST));
        }

        // Reciprocal openings between adjacent chunks join the same route component.
        for (Port port : new ArrayList<>(parent.keySet())) {
            int nx = port.x() + DX[port.direction()];
            int nz = port.z() + DZ[port.direction()];
            Port opposite = new Port(nx, nz, (port.direction() + 2) & 3);
            if (parent.containsKey(opposite)) union(parent, port, opposite);
        }

        Map<Port, Draft> draftsByRoot = new HashMap<>();
        for (Port port : parent.keySet()) {
            Port root = find(parent, port);
            draftsByRoot.computeIfAbsent(root, ignored -> new Draft()).add(port);
        }
        List<Draft> xRoutes = new ArrayList<>(), zRoutes = new ArrayList<>();
        for (Draft draft : draftsByRoot.values()) {
            if (draft.axis == Axis.X) xRoutes.add(draft);
            else zRoutes.add(draft);
        }
        Comparator<Draft> xOrder = Comparator.comparingInt((Draft d) -> d.minZ)
                .thenComparingInt(d -> d.minX).thenComparingInt(d -> d.maxX);
        Comparator<Draft> zOrder = Comparator.comparingInt((Draft d) -> d.minX)
                .thenComparingInt(d -> d.minZ).thenComparingInt(d -> d.maxZ);
        xRoutes.sort(xOrder);
        zRoutes.sort(zOrder);

        Map<Port, Route> result = new HashMap<>();
        int number = 1;
        for (Draft draft : xRoutes) {
            Route route = new Route(draft.id(), ordinal(number++) + " Street", Axis.X);
            for (Port port : draft.ports) result.put(port, route);
        }

        Set<String> namesUsed = new HashSet<>();
        for (Draft draft : zRoutes) {
            long hash = mix(world.getSeed() ^ ((long) city.a * 0x9E3779B97F4A7C15L)
                    ^ ((long) city.b * 0xC2B2AE3D27D4EB4FL)
                    ^ ((long) draft.minX * 0x165667B19E3779F9L)
                    ^ ((long) draft.minZ * 0x85EBCA77C2B2AE63L)
                    ^ ((long) draft.maxX << 17) ^ draft.maxZ);
            int first = Math.floorMod(hash, TREE_AND_CIVIC_NAMES.length * STREET_SUFFIXES.length);
            String name = null;
            int combinations = TREE_AND_CIVIC_NAMES.length * STREET_SUFFIXES.length;
            for (int offset = 0; offset < combinations; offset++) {
                int index = (first + offset) % combinations;
                String candidate = TREE_AND_CIVIC_NAMES[index / STREET_SUFFIXES.length]
                        + " " + STREET_SUFFIXES[index % STREET_SUFFIXES.length];
                if (namesUsed.add(candidate.toLowerCase(java.util.Locale.ROOT))) {
                    name = candidate;
                    break;
                }
            }
            if (name == null) name = "Named Street " + (namesUsed.size() + 1);
            Route route = new Route(draft.id(), name, Axis.Z);
            for (Port port : draft.ports) result.put(port, route);
        }
        return new CityStreetRouteIndex(result);
    }

    private static int bit(int direction) {
        return switch (direction) {
            case NORTH -> PieceOpenness.N;
            case EAST -> PieceOpenness.E;
            case SOUTH -> PieceOpenness.S;
            case WEST -> PieceOpenness.W;
            default -> 0;
        };
    }

    private static long key(int x, int z) { return ((long) x << 32) ^ (z & 0xffffffffL); }

    private static Port find(Map<Port, Port> parent, Port port) {
        Port next = parent.get(port);
        if (next == null) return null;
        if (!next.equals(port)) parent.put(port, next = find(parent, next));
        return next;
    }

    private static void union(Map<Port, Port> parent, Port a, Port b) {
        Port rootA = find(parent, a), rootB = find(parent, b);
        if (rootA == null || rootB == null || rootA.equals(rootB)) return;
        // Root choice is coordinate-ordered, so even the internal representative is stable.
        Comparator<Port> order = Comparator.comparingInt(Port::x).thenComparingInt(Port::z)
                .thenComparingInt(Port::direction);
        if (order.compare(rootA, rootB) <= 0) parent.put(rootB, rootA);
        else parent.put(rootA, rootB);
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
