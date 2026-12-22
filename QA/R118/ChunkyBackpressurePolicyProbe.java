package ch.k42.metropolis.generator;

/** Regression checks for the runnable-queue pause/resume thresholds. */
public final class ChunkyBackpressurePolicyProbe {
    public static void main(String[] args) {
        require(!ChunkyBackpressurePolicy.shouldPause(0.47, 0, 0), "low retained heap and empty queues should continue");
        require(ChunkyBackpressurePolicy.shouldPause(0.47, 0, 128), "128 runnable branch jobs must pause");
        require(!ChunkyBackpressurePolicy.queuesLowEnough(0, 17), "17 runnable branch jobs must block resume");
        require(ChunkyBackpressurePolicy.queuesLowEnough(0, 16), "16 runnable branch jobs should satisfy low water");
        require(!ChunkyBackpressurePolicy.queuesLowEnough(65, 0), "population backlog above 64 must block resume");
        require(!ChunkyBackpressurePolicy.queuesLowEnough(0, 1), "nonempty runnable queue must block resume");
        require(ChunkyBackpressurePolicy.queuesLowEnough(0, 0), "empty runnable queues should satisfy low water");
        require(ChunkyBackpressurePolicy.shouldPause(0.75, 0, 0), "75% retained heap should pause");
        require(!ChunkyBackpressurePolicy.shouldEmergencyPause(0.87), "87% instant spike should not trip 92% emergency ceiling");
        require(ChunkyBackpressurePolicy.shouldEmergencyPause(0.92), "92% instant occupancy must trip emergency ceiling");
        require(ChunkyBackpressurePolicy.canResume(0, 0, 0.60, 2L * 1024L * 1024L * 1024L,
                1L, 10, false, 0L, 20_000_000_000L), "stable 60% retained heap with empty queues should resume");
        require(!ChunkyBackpressurePolicy.canResume(0, 128, 0.60, 2L * 1024L * 1024L * 1024L,
                1L, 10, false, 0L, 20_000_000_000L), "runnable growth must block resume");
        require(ChunkyBackpressurePolicy.weightedActiveQueueSize(Integer.MAX_VALUE, Integer.MAX_VALUE)==Integer.MAX_VALUE,
                "weighted queue diagnostic must saturate");
        System.out.println("ChunkyBackpressurePolicyProbe: PASS");
    }
    private static void require(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
