package ch.k42.metropolis.grid.urbanGrid.parcel;

/** Boundary probe for the complete vertical column OceanParcel replaces. */
public final class OceanBlockEntityCleanupProbe {
    public static void main(String[] args) {
        require(OceanBlockEntityCleanup.highestReplacedY(65, 65) == 67,
                "column clears through the same buildHeight+2 ceiling used by the water painter");
        require(OceanBlockEntityCleanup.highestReplacedY(92, 65) == 92,
                "a taller pre-carve terrain column is fully cleared");
        require(OceanBlockEntityCleanup.highestReplacedY(1, 65) == 67,
                "short terrain still clears through the configured water ceiling");
        System.out.println("OceanBlockEntityCleanupProbe PASS: cleanup range covers every water-painter replacement block.");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
