package ch.k42.metropolis.grid.urbanGrid.clipboard;

/** Regression checks for bounded parallel async-load scheduling. */
public final class DeferredMetadataQueuePolicyProbe {
    public static void main(String[] args) {
        require(DeferredMetadataQueuePolicy.mayStartLoad(0), "empty loader accepts a request");
        require(DeferredMetadataQueuePolicy.mayStartLoad(7), "one slot below cap accepts a request");
        require(!DeferredMetadataQueuePolicy.mayStartLoad(8), "loader cannot exceed eight concurrent chunk loads");
        require(!DeferredMetadataQueuePolicy.mayStartLoad(-1), "invalid negative count is rejected");
        require(!DeferredMetadataQueuePolicy.loadTimedOut(100, 0), "100 ticks is not yet expired");
        require(DeferredMetadataQueuePolicy.loadTimedOut(101, 0), "101 ticks expires a stalled request");
        System.out.println("DeferredMetadataQueuePolicyProbe: PASS");
    }
    private static void require(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
