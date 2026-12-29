package ch.k42.metropolis.grid.urbanGrid.river;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Exact lower-bound geometry for bounded-creek spatial lookups.
 *
 * This class only orders candidate buckets and rejects rectangles that cannot
 * contain a closer bank. It never approximates a creek centreline or bank.
 */
public final class CreekBankSpatialSearch {
    private CreekBankSpatialSearch() { }

    public record TileProbe(int tileX, int tileZ, double lowerBoundBlocks) { }

    /**
     * Return every tile bucket whose half-open world-block rectangle intersects
     * the Euclidean search circle, ordered by its exact distance lower bound.
     */
    public static List<TileProbe> tilesWithinRadius(double blockX, double blockZ,
                                                    int centerTileX, int centerTileZ,
                                                    int tileChunks, double radiusBlocks,
                                                    int maximumRings) {
        if (!Double.isFinite(blockX) || !Double.isFinite(blockZ)
                || !Double.isFinite(radiusBlocks) || radiusBlocks < 0.0
                || tileChunks < 1 || maximumRings < 0) {
            throw new IllegalArgumentException("Finite point/radius and positive tile dimensions are required");
        }
        double tileBlocks = (double) tileChunks * 16.0;
        int rings = Math.max(1, Math.min(maximumRings,
                (int) Math.ceil(radiusBlocks / tileBlocks) + 1));
        List<TileProbe> result = new ArrayList<>();
        for (int dx = -rings; dx <= rings; dx++) {
            for (int dz = -rings; dz <= rings; dz++) {
                int tx = centerTileX + dx;
                int tz = centerTileZ + dz;
                double minX = tx * tileBlocks;
                double minZ = tz * tileBlocks;
                double distance = distanceToRectangle(blockX, blockZ,
                        minX, minZ, minX + tileBlocks, minZ + tileBlocks);
                if (distance <= radiusBlocks) result.add(new TileProbe(tx, tz, distance));
            }
        }
        result.sort(Comparator.comparingDouble(TileProbe::lowerBoundBlocks)
                .thenComparingInt(TileProbe::tileX)
                .thenComparingInt(TileProbe::tileZ));
        return List.copyOf(result);
    }

    /**
     * Lower bound from a point to an inclusive chunk-coordinate envelope.
     * The actual river bank is contained in this envelope, so its exact bank
     * distance can never be smaller than this value.
     */
    public static double distanceToChunkEnvelope(double blockX, double blockZ,
                                                 int minChunkX, int minChunkZ,
                                                 int maxChunkX, int maxChunkZ) {
        if (minChunkX > maxChunkX || minChunkZ > maxChunkZ) {
            throw new IllegalArgumentException("Invalid chunk envelope");
        }
        double minX = (double) minChunkX * 16.0;
        double minZ = (double) minChunkZ * 16.0;
        double maxX = ((double) maxChunkX + 1.0) * 16.0;
        double maxZ = ((double) maxChunkZ + 1.0) * 16.0;
        return distanceToRectangle(blockX, blockZ, minX, minZ, maxX, maxZ);
    }

    private static double distanceToRectangle(double x, double z,
                                              double minX, double minZ,
                                              double maxX, double maxZ) {
        double dx = x < minX ? minX - x : (x > maxX ? x - maxX : 0.0);
        double dz = z < minZ ? minZ - z : (z > maxZ ? z - maxZ : 0.0);
        return Math.hypot(dx, dz);
    }
}
