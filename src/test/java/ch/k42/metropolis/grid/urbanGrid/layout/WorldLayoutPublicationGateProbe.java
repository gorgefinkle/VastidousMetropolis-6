package ch.k42.metropolis.grid.urbanGrid.layout;

/** Regression for the production preflight that prevents partially solved city domains from rendering. */
public final class WorldLayoutPublicationGateProbe {
    private static int checks;

    private static void ok(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }

    private static String failure(Runnable action) {
        try {
            action.run();
            return null;
        } catch (IllegalStateException expected) {
            return expected.getMessage();
        }
    }

    public static void main(String[] args) {
        WorldLayout.Domain incomplete = new WorldLayout.Domain(17, -99, 198, -1, 296, 4);
        incomplete.solved = false;
        incomplete.failNote = "incomplete subdivision: 3 dry interior cells left UNCLAIMED";

        String rejected = failure(() -> WorldLayout.requirePublishable(
                incomplete, false, -64, 192, -1, 255));
        ok(rejected != null, "production preflight rejects an incomplete domain");
        ok(rejected.contains("domain 17"), "rejection identifies the failed domain");
        ok(rejected.contains("incomplete subdivision"), "rejection preserves the ownership failure reason");
        ok(rejected.contains("[-64..-1,192..255]"), "rejection identifies the tile area being published");

        // The multi-seed self-audit intentionally traverses bad domains so it
        // can report all failures in one run; that exception must not weaken
        // ordinary server generation.
        ok(failure(() -> WorldLayout.requirePublishable(
                incomplete, true, -64, 192, -1, 255)) == null,
                "diagnostic audit may inspect an incomplete domain");

        incomplete.solved = true;
        incomplete.failNote = "";
        ok(failure(() -> WorldLayout.requirePublishable(
                incomplete, false, -64, 192, -1, 255)) == null,
                "a complete domain remains publishable in production");

        System.out.println("WorldLayoutPublicationGateProbe PASS checks=" + checks);
    }
}
