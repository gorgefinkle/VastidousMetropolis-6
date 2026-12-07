package ch.k42.metropolis.commands;

/** Geometry regression probe for markers in the real one-chunk separator. */
public final class PlotworldHeightMarkerLayoutProbe {
    public static void main(String[] args) {
        // This matches the R76 failure shape: an 18-block-wide water asset
        // ending at X=129. R76's maxX+8 put the sign at X=137, still inside
        // the second occupied asset chunk. R77 moves it to the centre of the
        // following concrete gutter chunk.
        var lower = PlotworldHeightMarkerLayout.position(112, 2240, 129, 2255, 66, "lower");
        var upper = PlotworldHeightMarkerLayout.position(112, 2240, 129, 2255, 66, "upper");
        require(lower.x() == 152 && upper.x() == 152, "both signs use the centre of the next reserved gutter chunk");
        require(Math.floorDiv(lower.x(), 16) == 9, "markers are beyond the final occupied schematic chunk (chunk 8)");
        require(lower.x() != 137, "the previous half-chunk offset must not place signs over water-backed asset cells");
        require(lower.y() == 66 && upper.y() == 66, "physical sign blocks sit above the PlotWorld floor");
        require(lower.z() == 2247 && upper.z() == 2249, "LOWER and UPPER have distinct deterministic positions within the gutter");
        require(!lower.equals(upper), "LOWER and UPPER markers never occupy the same block");

        var oneChunk = PlotworldHeightMarkerLayout.position(112, 200, 127, 215, 66, "lower");
        require(oneChunk.x() == 136, "one-chunk asset places markers in the immediately adjacent chunk");
        require(Math.floorDiv(oneChunk.x(), 16) == Math.floorDiv(127, 16) + 1, "the marker column is exactly one chunk east");

        var narrowLower = PlotworldHeightMarkerLayout.position(-8, -3, -8, -3, 66, "lower");
        var narrowUpper = PlotworldHeightMarkerLayout.position(-8, -3, -8, -3, 66, "upper");
        require(narrowLower.x() == 8 && narrowUpper.x() == 8, "negative coordinates use floor division correctly");
        require(!narrowLower.equals(narrowUpper), "one-block source footprints still receive distinct markers");

        boolean overflow = false;
        try {
            PlotworldHeightMarkerLayout.position(0, 0, Integer.MAX_VALUE, 0, 66, "lower");
        } catch (ArithmeticException expected) {
            overflow = true;
        }
        require(overflow, "coordinate overflow is rejected rather than wrapping into a schematic");
        System.out.println("PlotworldHeightMarkerLayoutProbe PASS: signs occupy the explicit east concrete-gutter chunk, including water-backed and negative-coordinate assets.");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
