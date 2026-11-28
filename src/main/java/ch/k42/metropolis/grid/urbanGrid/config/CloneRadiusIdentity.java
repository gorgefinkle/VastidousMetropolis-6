package ch.k42.metropolis.grid.urbanGrid.config;

/**
 * Identity rules for the hard clone-radius exclusion.
 *
 * Ordinary schematics retain their existing exact-file identity (groupId).
 * A non-empty variantGroup explicitly joins separately configured files into
 * one clone family. This identity is intentionally not a selection weight,
 * eligibility rule, or soft-penalty key.
 */
public final class CloneRadiusIdentity {
    private CloneRadiusIdentity() {
    }

    /** Returns a stable explicit family key, or null when no family is declared. */
    public static String variantGroupKey(String variantGroup) {
        if (variantGroup == null || variantGroup.trim().isEmpty()) {
            return null;
        }
        return "variantGroup:" + variantGroup.trim().toLowerCase(java.util.Locale.ROOT);
    }

    /** Same exact imported schematic or same explicitly declared variant family. */
    public static boolean sameFamily(
            String firstGroupId, String firstVariantKey,
            String secondGroupId, String secondVariantKey) {
        if (firstGroupId != null && firstGroupId.equals(secondGroupId)) {
            return true;
        }
        return firstVariantKey != null && firstVariantKey.equals(secondVariantKey);
    }
}
