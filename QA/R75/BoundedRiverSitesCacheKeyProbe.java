package ch.k42.metropolis.grid.urbanGrid.river;

import java.util.HashSet;
import java.util.Set;

/** Checks the reversible packed-coordinate key used by bounded-creek spatial caches. */
public final class BoundedRiverSitesCacheKeyProbe {
    public static void main(String[] args) {
        Set<Long> keys = new HashSet<>();
        Set<Integer> hashes = new HashSet<>();
        int collisions = 0;
        for (int x = -48; x <= 48; x++) {
            for (int z = -48; z <= 48; z++) {
                long key = BoundedRiverSites.key(x, z);
                require(keys.add(key), "coordinate pairs must remain uniquely keyed");
                if (!hashes.add(Long.hashCode(key))) collisions++;
            }
        }
        require(collisions < 16, "mixed spatial keys should avoid large x^z diagonal hash buckets; collisions=" + collisions);
        System.out.println("BoundedRiverSitesCacheKeyProbe PASS: " + keys.size()
                + " unique tile keys, " + collisions + " 32-bit hash collision(s).");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
