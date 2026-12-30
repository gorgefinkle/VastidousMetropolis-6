package ch.k42.metropolis.grid.urbanGrid;

/** Exhaustive truth-table probe for the four-sided creek district wrapper gate. */
public final class CreekFrameCapacityProbe {
    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        require(CreekFrameCapacity.fullyWrapped(true, true, true, true),
                "four real roads must admit a schematic district");
        require(!CreekFrameCapacity.fullyWrapped(false, true, true, true),
                "missing north road must reject a schematic district");
        require(!CreekFrameCapacity.fullyWrapped(true, false, true, true),
                "missing south road must reject a schematic district");
        require(!CreekFrameCapacity.fullyWrapped(true, true, false, true),
                "missing east road must reject a schematic district");
        require(!CreekFrameCapacity.fullyWrapped(true, true, true, false),
                "missing west road must reject a schematic district");
        require(!CreekFrameCapacity.fullyWrapped(false, false, false, false),
                "an entirely unwrapped shoulder must reject a schematic district");
        System.out.println("PASS: creek district wrapper requires all four road sides");
    }
}
