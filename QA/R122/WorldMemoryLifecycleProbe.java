package ch.k42.metropolis.grid.urbanGrid.parcel;

import ch.k42.metropolis.grid.urbanGrid.wild.SpatialCache;
import java.util.concurrent.ConcurrentHashMap;

/** R122 regression: compact cutout markers and bounded recomputable cache pruning. */
public final class WorldMemoryLifecycleProbe {
    private WorldMemoryLifecycleProbe() { }

    public static void main(String[] args) {
        int mask = 0;
        mask = PlacedParcels.withCutoutDirection(mask, 1); // NORTH
        mask = PlacedParcels.withCutoutDirection(mask, 2); // EAST
        mask = PlacedParcels.withCutoutDirection(mask, 4); // SOUTH
        mask = PlacedParcels.withCutoutDirection(mask, 8); // WEST
        check(mask == 15, "all four adjacent cutouts must fit in one persisted byte");
        check(PlacedParcels.withCutoutDirection(mask, 2) == 15,
                "replaying an already-complete cutout must be idempotent");
        check((mask & 1) != 0 && (mask & 2) != 0 && (mask & 4) != 0 && (mask & 8) != 0,
                "each cutout direction must have an independent bit");

        ConcurrentHashMap<Long, Integer> cache = new ConcurrentHashMap<>();
        for (long i = 0; i < 101; i++) cache.put(i, (int) (i * 7));
        SpatialCache.prune(cache, 100, 75);
        check(cache.size() <= 75, "spatial cache must prune below its high watermark");
        for (var entry : cache.entrySet()) {
            check(entry.getValue() == (int) (entry.getKey() * 7),
                    "cache eviction must not mutate surviving deterministic values");
        }

        for (long i = 200; i < 250; i++) cache.put(i, (int) (i * 7));
        SpatialCache.prune(cache, 100, 75);
        check(cache.size() <= 100, "cache must remain under its hard maximum after subsequent growth");
        System.out.println("R122 compact parcel markers and bounded cache pruning: PASS");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
