package ch.k42.metropolis.grid.urbanGrid.river;

import ch.k42.metropolis.grid.urbanGrid.highway.HighwayNetwork;

import java.util.List;

/** Efficient route-wide test for a complete district berth beside a creek. */
public final class CreekRouteDistrictFitPolicy {
    private CreekRouteDistrictFitPolicy() { }

    @FunctionalInterface
    public interface AdditionalRoadAxis {
        int axesAt(int x,int z);
    }

    /**
     * Returns the minimum number of fully clear chunk columns between the
     * outer creek-bank envelope and any same-axis highway along the entire
     * course. A perpendicular highway crossing is intentionally ignored:
     * BoundedRiverReservation validates those crossings and their bridges.
     *
     * The rectangle list should cover the route plus requiredChunks of margin.
     * Lanes are rasterized once so the per-course scan is constant-time per cell.
     */
    public static int minimumParallelClearance(RiverProvider river,
                                               List<HighwayNetwork.Rect> rectangles,
                                               int requiredChunks) {
        return minimumParallelClearance(river,rectangles,requiredChunks,null);
    }

    public static int minimumParallelClearance(RiverProvider river,
                                               List<HighwayNetwork.Rect> rectangles,
                                               int requiredChunks,
                                               AdditionalRoadAxis additionalRoads) {
        if (river == null || rectangles == null || requiredChunks < 0)
            throw new IllegalArgumentException("River, highway rectangles and non-negative clearance are required");

        int alongLo = river.getAlongLoChunk();
        int alongHi = river.getAlongHiChunk();
        double outerExtent = Math.max(0.0, river.getEnvelopeHalfWidth() - 1.0);
        double minAcross = Double.POSITIVE_INFINITY, maxAcross = Double.NEGATIVE_INFINITY;
        for (int along = alongLo; along <= alongHi; along++) {
            double across = river.spineAcross(along);
            if (!Double.isFinite(across)) return 0;
            minAcross = Math.min(minAcross, across);
            maxAcross = Math.max(maxAcross, across);
        }
        int margin = (int)Math.ceil(outerExtent + requiredChunks + 2.0);
        int minX = river.isZBound() ? (int)Math.floor(minAcross) - margin : alongLo;
        int maxX = river.isZBound() ? (int)Math.ceil(maxAcross) + margin : alongHi;
        int minZ = river.isZBound() ? alongLo : (int)Math.floor(minAcross) - margin;
        int maxZ = river.isZBound() ? alongHi : (int)Math.ceil(maxAcross) + margin;
        int width = maxX - minX + 1;
        int height = maxZ - minZ + 1;
        if (width <= 0 || height <= 0 || (long)width * height > 2_000_000L)
            throw new IllegalArgumentException("Creek route raster bounds are invalid or excessive");

        byte[] axes = new byte[width * height];
        if (rectangles != null) {
            for (HighwayNetwork.Rect rect : rectangles) {
                int dx = rect.maxX - rect.minX + 1;
                int dz = rect.maxZ - rect.minZ + 1;
                int mask;
                if (dz > 2 && dz > dx) mask = BoundedHighwayAxis.NORTH_SOUTH;
                else if (dx > 2 && dx > dz) mask = BoundedHighwayAxis.EAST_WEST;
                else mask = BoundedHighwayAxis.NORTH_SOUTH | BoundedHighwayAxis.EAST_WEST;

                int x0 = Math.max(minX, rect.minX), x1 = Math.min(maxX, rect.maxX);
                int z0 = Math.max(minZ, rect.minZ), z1 = Math.min(maxZ, rect.maxZ);
                for (int z = z0; z <= z1; z++) {
                    int row = (z - minZ) * width;
                    for (int x = x0; x <= x1; x++) axes[row + x - minX] |= (byte)mask;
                }
            }
        }

        int parallelMask = river.isZBound()
                ? BoundedHighwayAxis.NORTH_SOUTH : BoundedHighwayAxis.EAST_WEST;
        int minimum = requiredChunks + 1;
        for (int along = alongLo; along <= alongHi; along++) {
            double spine = river.spineAcross(along);
            for (int side : new int[]{-1, 1}) {
                int clearance = requiredChunks + 1;
                // step 0 means the highway directly touches the creek-bank
                // envelope; step 1 leaves one complete chunk for a district.
                for (int step = 0; step <= requiredChunks; step++) {
                    int across = (int)Math.floor(spine + side * (outerExtent + step + 0.5));
                    int x = river.isZBound() ? across : along;
                    int z = river.isZBound() ? along : across;
                    if (x < minX || x > maxX || z < minZ || z > maxZ) continue;
                    int axisMask=axes[(z-minZ)*width+x-minX]&0xff;
                    if(additionalRoads!=null) axisMask|=additionalRoads.axesAt(x,z);
                    if((axisMask&parallelMask)!=0) {
                        clearance=step;
                        break;
                    }
                }
                minimum = Math.min(minimum, clearance);
                if (minimum < requiredChunks) return minimum;
            }
        }
        return minimum;
    }
}
