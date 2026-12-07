package ch.k42.metropolis.commands;

/**
 * Deterministic block-entity marker positions in the explicit one-chunk
 * concrete separator immediately east of the schematic's final occupied
 * chunk. The source schematic can itself span multiple chunks, so adding a
 * fixed number of blocks to maxX is not sufficient: that can put a marker
 * back inside a water-backed asset cell.
 */
final class PlotworldHeightMarkerLayout {
    private PlotworldHeightMarkerLayout() { }

    static Position position(int minX, int minZ, int maxX, int maxZ, int markerBlockY, String role) {
        if (minX > maxX || minZ > maxZ) throw new IllegalArgumentException("Invalid schematic marker bounds");
        if (!"lower".equals(role) && !"upper".equals(role)) {
            throw new IllegalArgumentException("Unknown PlotWorld height marker role: " + role);
        }

        // Asset rectangles are rounded up to whole 16x16 plot chunks and
        // receive one explicit concrete separator chunk to the east. The
        // source's last occupied chunk is therefore followed by that gutter.
        int lastSchematicChunkX = Math.floorDiv(maxX, 16);
        int gutterChunkX = Math.addExact(lastSchematicChunkX, 1);
        int gutterChunkBaseX = Math.multiplyExact(gutterChunkX, 16);
        int x = Math.addExact(gutterChunkBaseX, 8);

        // Keep both signs near the schematic's longitudinal centre, but in
        // one shared chunk column within the reserved eastern gutter.
        int centerZ = minZ + (maxZ - minZ) / 2;
        int chunkBaseZ = Math.multiplyExact(Math.floorDiv(centerZ, 16), 16);
        int z = Math.addExact(chunkBaseZ, "lower".equals(role) ? 7 : 9);
        return new Position(x, markerBlockY, z);
    }

    record Position(int x, int y, int z) { }
}
