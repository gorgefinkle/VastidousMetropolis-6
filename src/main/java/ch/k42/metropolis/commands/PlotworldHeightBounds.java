package ch.k42.metropolis.commands;

/** Resolves the exported vertical extent from inferred bounds and optional author markers. */
final class PlotworldHeightBounds {
    private PlotworldHeightBounds() { }

    static Bounds resolve(int inferredMinY, int inferredMaxY,
                          Integer lowerMarkerY, Integer upperMarkerY) {
        if (inferredMinY > inferredMaxY) {
            throw new IllegalArgumentException("Inferred lower Y is above inferred upper Y.");
        }
        int minY = lowerMarkerY == null ? inferredMinY : lowerMarkerY;
        int maxY = upperMarkerY == null ? inferredMaxY : upperMarkerY;
        if (minY > maxY) {
            throw new IllegalArgumentException("LOWER marker Y=" + minY
                    + " is above UPPER marker Y=" + maxY + ". Reposition the markers before saving.");
        }
        return new Bounds(minY, maxY);
    }

    record Bounds(int minY, int maxY) { }
}
