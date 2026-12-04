package ch.k42.metropolis.grid.urbanGrid.provider;

/** Tracks nested Metropolis population passes for one chunk. */
final class ChunkPopulationLifecycle {
    private int inProgress;
    private boolean failed;
    private boolean complete;

    boolean begin() {
        boolean first = this.inProgress == 0;
        if (first) {
            this.failed = false;
            this.complete = false;
        }
        this.inProgress++;
        return first;
    }

    boolean finish(boolean success) {
        if (this.inProgress <= 0) {
            throw new IllegalStateException("No chunk population pass is in progress");
        }
        if (!success) this.failed = true;
        this.inProgress--;
        if (this.inProgress == 0) this.complete = !this.failed;
        return this.inProgress == 0 && this.complete;
    }

    boolean isInProgress() { return this.inProgress > 0; }
    boolean isIdle() { return this.inProgress == 0; }
    boolean isComplete() { return this.inProgress == 0 && this.complete; }
}
