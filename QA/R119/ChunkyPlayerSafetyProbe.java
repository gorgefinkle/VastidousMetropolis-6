package ch.k42.metropolis.generator;

/** R119 regression probe: live players protect blocking chunk access from bulk pre-generation. */
public final class ChunkyPlayerSafetyProbe {
    private ChunkyPlayerSafetyProbe() { }

    public static void main(String[] args) {
        check(ChunkyBackpressurePolicy.shouldPauseForPlayers(0.25, 0, 1),
                "Chunky must pause while a player is online even when ACTIVE queue and heap are low");
        check(!ChunkyBackpressurePolicy.shouldPauseForPlayers(0.25, 0, 0),
                "an empty world with low pressure must not be paused");
        check(ChunkyBackpressurePolicy.shouldPauseForPlayers(0.25, 1024, 0),
                "ACTIVE queue pressure must still pause an empty world");
        check(ChunkyBackpressurePolicy.shouldPauseForPlayers(0.92, 0, 0),
                "the heap safety rail must still pause an empty world");

        long now = ChunkyBackpressurePolicy.QUEUE_STABILITY_NS;
        check(!ChunkyBackpressurePolicy.canResumeForPlayers(
                        0, 0.50, ChunkyBackpressurePolicy.MIN_FREE_RESUME_BYTES,
                        0L, ChunkyBackpressurePolicy.MIN_QUEUE_STABLE_SAMPLES,
                        false, 0L, now, 1),
                "a player online on the server must prevent Chunky resume");
        check(ChunkyBackpressurePolicy.canResumeForPlayers(
                        0, 0.50, ChunkyBackpressurePolicy.MIN_FREE_RESUME_BYTES,
                        0L, ChunkyBackpressurePolicy.MIN_QUEUE_STABLE_SAMPLES,
                        false, 0L, now, 0),
                "Chunky must resume after player departure when ordinary recovery conditions pass");

        System.out.println("R119 Chunky player-safety policy: PASS");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
