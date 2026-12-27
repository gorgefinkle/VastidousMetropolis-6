package ch.k42.metropolis.grid.urbanGrid.farm;

/** Public lifecycle bridge for bounded farm-plan and access-route caches. */
public final class FarmCacheLifecycle {
    private FarmCacheLifecycle() { }

    public static void clearAll() {
        FarmLayout.clearCache();
        FarmRoads.clearCache();
    }
}
