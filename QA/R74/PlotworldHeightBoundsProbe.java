package ch.k42.metropolis.commands;

/** Deterministic acceptance probe for authored LOWER/UPPER vertical bounds. */
public final class PlotworldHeightBoundsProbe {
    public static void main(String[] args) {
        assertBounds(60, 74, null, null, 60, 74, "inferred bounds remain the default");
        assertBounds(60, 74, 52, null, 52, 74, "LOWER marker extends below the inferred base");
        assertBounds(60, 74, null, 88, 60, 88, "UPPER marker extends above the inferred roof");
        assertBounds(60, 74, 48, 91, 48, 91, "both markers define exact inclusive vertical bounds");
        assertBounds(60, 74, 66, 70, 66, 70, "both markers can crop excess air from an existing schematic");
        expectInvalid(60, 74, 80, 79, "LOWER marker Y=80", "UPPER marker Y=79");
        expectInvalid(75, 60, null, null, "Inferred lower Y");
        System.out.println("PlotworldHeightBoundsProbe PASS: inferred, overridden, extended, cropped and invalid vertical bounds verified.");
    }

    private static void assertBounds(int inferredMin, int inferredMax, Integer lower, Integer upper,
                                     int expectedMin, int expectedMax, String label) {
        PlotworldHeightBounds.Bounds actual = PlotworldHeightBounds.resolve(inferredMin, inferredMax, lower, upper);
        if (actual.minY() != expectedMin || actual.maxY() != expectedMax) {
            throw new AssertionError(label + ": expected " + expectedMin + ".." + expectedMax
                    + " but got " + actual.minY() + ".." + actual.maxY());
        }
    }

    private static void expectInvalid(int inferredMin, int inferredMax, Integer lower, Integer upper,
                                      String... messageParts) {
        try {
            PlotworldHeightBounds.resolve(inferredMin, inferredMax, lower, upper);
        } catch (IllegalArgumentException expected) {
            String message = expected.getMessage();
            for (String part : messageParts) {
                if (!message.contains(part)) throw new AssertionError("Missing '" + part + "' in " + message);
            }
            return;
        }
        throw new AssertionError("Invalid vertical bounds were accepted");
    }
}
