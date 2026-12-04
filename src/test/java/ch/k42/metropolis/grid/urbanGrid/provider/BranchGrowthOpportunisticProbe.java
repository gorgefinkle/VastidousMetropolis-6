package ch.k42.metropolis.grid.urbanGrid.provider;

/** Verifies priority, fairness, and the loaded-and-populated eligibility gate. */
public final class BranchGrowthOpportunisticProbe {
    private BranchGrowthOpportunisticProbe() { }

    public static void main(String[] args) {
        require(BranchGrowthQueuePolicy.priorityAllowance(0) == 0,
                "empty priority queue must consume no budget");
        require(BranchGrowthQueuePolicy.priorityAllowance(100) == 16,
                "priority work must have a bounded per-tick allowance");
        require(BranchGrowthQueuePolicy.regularAllowance(16, 100) == 8,
                "ordinary retries must retain at least eight slots when priority work is saturated");
        require(BranchGrowthQueuePolicy.regularAllowance(4, 100) == 20,
                "unused priority capacity must be available to ordinary retries");
        require(BranchGrowthQueuePolicy.regularAllowance(16, 3) == 3,
                "regular allowance must not exceed queued work");

        require(!BranchGrowthQueuePolicy.chunkReady(false, false),
                "an unloaded chunk must never be branch-work eligible");
        require(!BranchGrowthQueuePolicy.chunkReady(false, true),
                "a loaded-state miss must reject a chunk even if its marker says complete");
        require(!BranchGrowthQueuePolicy.chunkReady(true, false),
                "a loaded but still-populating chunk must remain ineligible");
        require(BranchGrowthQueuePolicy.chunkReady(true, true),
                "only loaded, population-complete chunks may release branch work");

        System.out.println("BranchGrowthOpportunisticProbe PASS: priority is bounded and fair; branch work requires naturally loaded, population-complete chunks.");
    }

    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
