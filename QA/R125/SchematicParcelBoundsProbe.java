package ch.k42.metropolis.grid.urbanGrid.parcel;

/** Regression for oversized schematic content being clipped to declared parcel ownership. */
public final class SchematicParcelBoundsProbe {
    private SchematicParcelBoundsProbe() { }

    public static void main(String[] args) {
        var oversized = SchematicParcelBounds.clip(40, -12871, 2, 1, 96, 32);
        check(oversized.minX() == 640 && oversized.maxX() == 671,
                "oversized X content must stop at the declared two-chunk parcel boundary");
        check(oversized.minZ() == -205936 && oversized.maxZ() == -205921,
                "oversized Z content must stop at the declared one-chunk parcel boundary");
        check(oversized.contains(671, -205921), "last declared block must remain owned");
        check(!oversized.contains(672, -205921), "first overflow block must not be owned");
        check(!oversized.contains(640, -205920), "overflow in the Z direction must not be owned");

        var undersized = SchematicParcelBounds.clip(-10, -20, 3, 2, 9, 7);
        check(undersized.minX() == -160 && undersized.maxX() == -152,
                "small schematic X footprint must not expand to the parcel edge");
        check(undersized.minZ() == -320 && undersized.maxZ() == -314,
                "small schematic Z footprint must not expand to the parcel edge");

        var exact = SchematicParcelBounds.clip(-1, 2, 1, 1, 16, 16);
        check(exact.minX() == -16 && exact.maxX() == -1
                        && exact.minZ() == 32 && exact.maxZ() == 47,
                "exact one-chunk schematic footprint changed");

        boolean rejected = false;
        try {
            SchematicParcelBounds.clip(0, 0, 0, 1, 16, 16);
        } catch (IllegalArgumentException expected) {
            rejected = true;
        }
        check(rejected, "empty declared parcel bounds must be rejected");
        System.out.println("SchematicParcelBoundsProbe PASS: oversized, undersized, exact and invalid bounds");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
