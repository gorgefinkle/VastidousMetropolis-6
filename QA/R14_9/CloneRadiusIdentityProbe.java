import ch.k42.metropolis.grid.urbanGrid.config.CloneRadiusIdentity;

/** Pure-Java regression checks for the explicit hard clone-radius family key. */
public final class CloneRadiusIdentityProbe {
    private static int checks;

    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        String churchA = CloneRadiusIdentity.variantGroupKey(" Church ");
        String churchB = CloneRadiusIdentity.variantGroupKey("church");
        String chapel = CloneRadiusIdentity.variantGroupKey("chapel");

        check("variantGroup:church".equals(churchA), "trim and case-normalize explicit family tag");
        check(churchA.equals(churchB), "separate configs share one explicit family key");
        check(!churchA.equals(chapel), "different family tags stay distinct");
        check(CloneRadiusIdentity.variantGroupKey(null) == null, "missing tag has no family key");
        check(CloneRadiusIdentity.variantGroupKey("  ") == null, "blank tag has no family key");

        check(CloneRadiusIdentity.sameFamily("schem-A", null, "schem-A", null),
                "untagged exact schematic retains existing hard duplicate behavior");
        check(CloneRadiusIdentity.sameFamily("church-A", churchA, "church-B", churchB),
                "separately imported family members hard-block one another");
        check(!CloneRadiusIdentity.sameFamily("church-A", churchA, "chapel-A", chapel),
                "different explicit families do not block one another");
        check(CloneRadiusIdentity.sameFamily("legacy-id", churchA, "legacy-id", null),
                "same exact schematic remains protected across config-tag migration");
        check(!CloneRadiusIdentity.sameFamily("ordinary-A", null, "ordinary-B", null),
                "unrelated untagged schematics remain independent");

        System.out.println("CloneRadiusIdentityProbe PASS checks=" + checks);
    }
}
