package ch.k42.metropolis.grid.urbanGrid.clipboard;

/** Bounded scheduling rules for deferred tile-entity metadata loads. */
final class DeferredMetadataQueuePolicy {
    static final int WINDOW = 96;
    static final int SCANS_PER_TICK = 48;
    static final int COMPLETES_PER_TICK = 8;
    static final int MAX_ASYNC_LOADS = 8;
    static final int CAP_RETRY_TICKS = 4;
    static final long LOAD_TIMEOUT_TICKS = 100L;
    private DeferredMetadataQueuePolicy() {}
    static boolean mayStartLoad(int activeLoads) {
        return activeLoads >= 0 && activeLoads < MAX_ASYNC_LOADS;
    }
    static boolean loadTimedOut(long tick, long startedAt) {
        return tick - startedAt > LOAD_TIMEOUT_TICKS;
    }
}
