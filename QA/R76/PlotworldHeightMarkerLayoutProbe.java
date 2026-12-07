package ch.k42.metropolis.commands;

/** Geometry probe for Peaceful-compatible sign block-entity height markers. */
public final class PlotworldHeightMarkerLayoutProbe {
    public static void main(String[] args) {
        var lower = PlotworldHeightMarkerLayout.position(100, 200, 115, 215, 66, "lower");
        var upper = PlotworldHeightMarkerLayout.position(100, 200, 115, 215, 66, "upper");
        require(lower.x() == 123 && upper.x() == 123, "both markers use the same outside-east gutter column");
        require(lower.y() == 66 && upper.y() == 66, "physical sign blocks sit at the PlotWorld floor");
        require(lower.z() == 199 && upper.z() == 201, "LOWER and UPPER have distinct deterministic sign positions");
        require(lower.x() > 115 && upper.x() > 115, "neither block entity intersects the schematic cuboid");
        require(!lower.equals(upper), "LOWER and UPPER markers never occupy the same block");
        var narrowLower = PlotworldHeightMarkerLayout.position(-8, -3, -8, -3, 66, "lower");
        var narrowUpper = PlotworldHeightMarkerLayout.position(-8, -3, -8, -3, 66, "upper");
        require(!narrowLower.equals(narrowUpper), "one-block source footprints still receive two distinct marker positions");
        boolean overflow = false;
        try {
            PlotworldHeightMarkerLayout.position(0, 0, Integer.MAX_VALUE, 0, 66, "lower");
        } catch (ArithmeticException expected) {
            overflow = true;
        }
        require(overflow, "coordinate overflow is rejected rather than wrapping into a schematic");
        System.out.println("PlotworldHeightMarkerLayoutProbe PASS: Peaceful sign block-entity positions remain outside schematic bounds.");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
