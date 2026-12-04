package ch.k42.metropolis.grid.urbanGrid.provider;

/**
 * Pure scheduling rules for opportunistic branch work.
 * Priority work leads, but at least one third of the per-tick build allowance
 * remains available to ordinary retries whenever both queues have work.
 */
final class BranchGrowthQueuePolicy {
    static final int BUILDS_PER_TICK = 24;
    static final int MAX_PRIORITY_BUILDS_PER_TICK = 16;

    private BranchGrowthQueuePolicy() { }

    static int priorityAllowance(int priorityQueueDepth) {
        return Math.min(MAX_PRIORITY_BUILDS_PER_TICK, Math.max(0, priorityQueueDepth));
    }

    static int regularAllowance(int priorityAllowance, int regularQueueDepth) {
        int reservedPriority = Math.min(MAX_PRIORITY_BUILDS_PER_TICK,
                Math.max(0, priorityAllowance));
        int remaining = Math.max(0, BUILDS_PER_TICK - reservedPriority);
        return Math.min(Math.max(0, regularQueueDepth), remaining);
    }

    static boolean chunkReady(boolean loaded, boolean populationComplete) {
        return loaded && populationComplete;
    }
}
