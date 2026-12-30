package ch.k42.metropolis.grid.urbanGrid.signs;

/** Pure dependency policy for cutout STOP placement. */
public final class CutoutStopChunkReadiness {
    private CutoutStopChunkReadiness() { }

    /**
     * An unloaded-but-generated chunk may be activated so the queue can load
     * it and inspect its durable marker. A loaded chunk is ready only when
     * the full Metropolis population pass has completed.
     */
    public static boolean mayActivateDependency(boolean loaded, boolean generated,
                                                boolean populationComplete) {
        return loaded ? populationComplete : generated;
    }

    public static boolean dependenciesSatisfied(boolean roadFinished,
                                                boolean roadPopulationComplete,
                                                boolean anchorPopulationComplete) {
        return roadFinished && roadPopulationComplete && anchorPopulationComplete;
    }
}
