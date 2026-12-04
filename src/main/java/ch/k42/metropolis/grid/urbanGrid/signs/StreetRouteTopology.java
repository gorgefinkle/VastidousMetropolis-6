package ch.k42.metropolis.grid.urbanGrid.signs;

import ch.k42.metropolis.grid.urbanGrid.enums.PieceOpenness;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Pure graph resolver for street half-edges. No Bukkit, chunks, or generation-order state. */
public final class StreetRouteTopology {
    public enum Axis { X, Z }

    public record Port(int x, int z, int direction) { }

    public static final class Component {
        private final String id;
        private final Axis axis;
        private final int minX, minZ, maxX, maxZ;
        private final List<Port> ports;

        private Component(Axis axis, int minX, int minZ, int maxX, int maxZ, List<Port> ports) {
            this.axis = axis;
            this.minX = minX;
            this.minZ = minZ;
            this.maxX = maxX;
            this.maxZ = maxZ;
            this.ports = List.copyOf(ports);
            this.id = (axis == Axis.X ? "X" : "Z") + ":" + minX + ":" + minZ + ":" + maxX + ":" + maxZ;
        }

        public String id() { return id; }
        public Axis axis() { return axis; }
        public int minX() { return minX; }
        public int minZ() { return minZ; }
        public int maxX() { return maxX; }
        public int maxZ() { return maxZ; }
        public List<Port> ports() { return ports; }
    }

    private static final int[] DX = {0, 1, 0, -1};
    private static final int[] DZ = {-1, 0, 1, 0};

    private StreetRouteTopology() { }

    public static long cellKey(int x, int z) {
        return ((long) x << 32) ^ (z & 0xffffffffL);
    }

    /**
     * Build connected route components from chunk->open-side masks.
     * Opposite ports in a cell are paired only on the same axis; perpendicular ports never merge.
     */
    public static List<Component> components(Map<Long, Integer> masks) {
        Map<Port, Port> parent = new HashMap<>();
        for (Map.Entry<Long, Integer> entry : masks.entrySet()) {
            int x = (int) (entry.getKey() >> 32);
            int z = (int) (long) entry.getKey();
            int mask = entry.getValue();
            for (int direction = 0; direction < 4; direction++) {
                if ((mask & bit(direction)) == 0) continue;
                Port port = new Port(x, z, direction);
                parent.put(port, port);
            }
        }

        // Straight-through continuity: N/S and E/W only. T branches and bends stay separate.
        for (Map.Entry<Long, Integer> entry : masks.entrySet()) {
            int x = (int) (entry.getKey() >> 32);
            int z = (int) (long) entry.getKey();
            int mask = entry.getValue();
            if ((mask & (PieceOpenness.N | PieceOpenness.S)) == (PieceOpenness.N | PieceOpenness.S))
                union(parent, new Port(x, z, 0), new Port(x, z, 2));
            if ((mask & (PieceOpenness.E | PieceOpenness.W)) == (PieceOpenness.E | PieceOpenness.W))
                union(parent, new Port(x, z, 1), new Port(x, z, 3));
        }

        // Two neighbouring chunks join only when both planned pieces expose reciprocal ports.
        List<Port> ports = new ArrayList<>(parent.keySet());
        ports.sort(PORT_ORDER);
        for (Port port : ports) {
            Port opposite = new Port(port.x() + DX[port.direction()], port.z() + DZ[port.direction()],
                    (port.direction() + 2) & 3);
            if (parent.containsKey(opposite)) union(parent, port, opposite);
        }

        Map<Port, List<Port>> grouped = new HashMap<>();
        for (Port port : ports) {
            Port root = find(parent, port);
            grouped.computeIfAbsent(root, ignored -> new ArrayList<>()).add(port);
        }

        List<Component> result = new ArrayList<>();
        for (List<Port> group : grouped.values()) {
            group.sort(PORT_ORDER);
            int minX = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
            int maxX = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
            Axis axis = null;
            for (Port port : group) {
                minX = Math.min(minX, port.x());
                minZ = Math.min(minZ, port.z());
                maxX = Math.max(maxX, port.x());
                maxZ = Math.max(maxZ, port.z());
                Axis found = (port.direction() == 1 || port.direction() == 3) ? Axis.X : Axis.Z;
                if (axis == null) axis = found;
                else if (axis != found) throw new IllegalStateException("A route component changed axis without an explicit turn");
            }
            result.add(new Component(axis, minX, minZ, maxX, maxZ, group));
        }
        result.sort(COMPONENT_ORDER);
        return List.copyOf(result);
    }

    private static final Comparator<Port> PORT_ORDER = Comparator.comparingInt(Port::x)
            .thenComparingInt(Port::z).thenComparingInt(Port::direction);

    private static final Comparator<Component> COMPONENT_ORDER = Comparator
            .comparing((Component c) -> c.axis() == Axis.X ? 0 : 1)
            .thenComparingInt(Component::minZ).thenComparingInt(Component::minX)
            .thenComparingInt(Component::maxZ).thenComparingInt(Component::maxX);

    private static int bit(int direction) {
        return switch (direction) {
            case 0 -> PieceOpenness.N;
            case 1 -> PieceOpenness.E;
            case 2 -> PieceOpenness.S;
            case 3 -> PieceOpenness.W;
            default -> 0;
        };
    }

    private static Port find(Map<Port, Port> parent, Port port) {
        Port next = parent.get(port);
        if (next == null) return null;
        if (!next.equals(port)) parent.put(port, next = find(parent, next));
        return next;
    }

    private static void union(Map<Port, Port> parent, Port a, Port b) {
        Port rootA = find(parent, a), rootB = find(parent, b);
        if (rootA == null || rootB == null || rootA.equals(rootB)) return;
        if (PORT_ORDER.compare(rootA, rootB) <= 0) parent.put(rootB, rootA);
        else parent.put(rootA, rootB);
    }
}
