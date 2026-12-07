package ch.k42.metropolis.commands;

/**
 * Deterministic block-entity marker positions in the free strip beyond the
 * schematic's east edge. Both signs sit on the PlotWorld floor in the
 * schematic's reserved/padding area or its concrete gutter, never inside the
 * source cuboid. Their PDC stores the independent vertical target Y.
 */
final class PlotworldHeightMarkerLayout {
    private PlotworldHeightMarkerLayout() { }

    static Position position(int minX, int minZ, int maxX, int maxZ, int markerBlockY, String role) {
        if (minX > maxX || minZ > maxZ) throw new IllegalArgumentException("Invalid schematic marker bounds");
        if (!"lower".equals(role) && !"upper".equals(role)) {
            throw new IllegalArgumentException("Unknown PlotWorld height marker role: " + role);
        }
        int x = Math.addExact(maxX, 8);
        int centerZ = minZ + (maxZ - minZ) / 2;
        int chunkBaseZ = Math.multiplyExact(Math.floorDiv(centerZ, 16), 16);
        int z = Math.addExact(chunkBaseZ, "lower".equals(role) ? 7 : 9);
        return new Position(x, markerBlockY, z);
    }

    record Position(int x, int y, int z) { }
}
