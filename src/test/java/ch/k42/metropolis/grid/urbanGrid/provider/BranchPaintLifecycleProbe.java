package ch.k42.metropolis.grid.urbanGrid.provider;

/** Deterministic probes for nested chunk completion and exact branch paint footprints. */
public final class BranchPaintLifecycleProbe {
    private BranchPaintLifecycleProbe() { }

    public static void main(String[] args) {
        populationCompletionIsNestedAndFailClosed();
        paintPlanIndexesEveryTouchedChunk();
        System.out.println("BranchPaintLifecycleProbe PASS: nested population and exact multi-chunk write footprint.");
    }

    private static void populationCompletionIsNestedAndFailClosed() {
        ChunkPopulationLifecycle state = new ChunkPopulationLifecycle();
        require(state.begin(), "first pass must start a new cycle");
        require(!state.isComplete(), "an in-progress chunk was marked complete");
        require(!state.begin(), "nested pass must join the current cycle");
        require(!state.finish(true) && state.isInProgress(),
                "inner pass released the chunk before the outer pass");
        require(state.finish(true) && state.isComplete(),
                "last successful pass did not complete the chunk");

        require(state.begin(), "repopulate must start a new cycle");
        require(!state.isComplete(), "begin must invalidate the prior completion flag");
        require(!state.finish(false) && !state.isComplete(),
                "a failed pass must leave the chunk incomplete");

        require(state.begin(), "retry must start another cycle");
        require(state.finish(true) && state.isComplete(),
                "successful retry did not restore completion");
    }

    private static void paintPlanIndexesEveryTouchedChunk() {
        BranchPaintPlan plan = new BranchPaintPlan();
        plan.add(15, 70, 15);
        plan.add(22, 70, 15); // seven blocks beyond the source chunk edge
        plan.add(31, 72, 15);
        plan.add(32, 72, 15);
        plan.requireChunk(4, -3);

        require(plan.size() == 4, "planned write count mismatch");
        require(plan.requiredChunkCount() == 4, "not all write/support chunks were indexed");
        require(plan.plannedByChunk().get(BranchPaintPlan.chunkKey(0, 0)) == 1,
                "source edge write was not indexed");
        require(plan.plannedByChunk().get(BranchPaintPlan.chunkKey(1, 0)) == 2,
                "seven-block extension/target writes were not indexed");
        require(plan.plannedByChunk().get(BranchPaintPlan.chunkKey(2, 0)) == 1,
                "second target chunk write was not indexed");
        plan.releaseStorage();
        require(plan.isEmpty() && plan.requiredChunkCount() == 0,
                "completed paint plan did not release retained geometry");
    }

    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
