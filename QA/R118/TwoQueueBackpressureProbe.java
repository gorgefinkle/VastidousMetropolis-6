package ch.k42.metropolis.generator;

/** Focused regression checks for the shared two-queue Chunky contract. */
public final class TwoQueueBackpressureProbe {
    private static final long SECOND = 1_000_000_000L;
    private static final long MIB = 1024L * 1024L;

    private TwoQueueBackpressureProbe() { }

    public static void main(String[] args) {
        int checks = 0;
        require(ChunkyBackpressurePolicy.activeQueueSize(12, 34, 56) == 102,
                "active count did not aggregate all producers"); checks++;
        require(ChunkyBackpressurePolicy.activeQueueSize(Integer.MAX_VALUE, 10, 10)
                        == Integer.MAX_VALUE,
                "active count did not saturate"); checks++;
        require(ChunkyBackpressurePolicy.waitingQueueSize(1000, 2000) == 3000,
                "waiting count mismatch"); checks++;

        require(!ChunkyBackpressurePolicy.shouldPause(0.50, 1023),
                "active queue paused below the high-water mark"); checks++;
        require(ChunkyBackpressurePolicy.shouldPause(0.50, 1024),
                "active queue did not pause at the high-water mark"); checks++;
        require(!ChunkyBackpressurePolicy.shouldPause(0.50, 0, 100_000),
                "waiting work incorrectly paused Chunky"); checks++;
        require(!ChunkyBackpressurePolicy.shouldPause(0.91, 0),
                "transient heap use below the hard safety rail paused Chunky"); checks++;
        require(ChunkyBackpressurePolicy.shouldPause(0.92, 0),
                "heap hard safety threshold did not pause"); checks++;

        require(ChunkyBackpressurePolicy.queuesLowEnough(64),
                "active queue at low-water boundary was rejected"); checks++;
        require(!ChunkyBackpressurePolicy.queuesLowEnough(65),
                "active queue above low-water boundary was accepted"); checks++;
        require(ChunkyBackpressurePolicy.queuesLowEnough(64, 100_000),
                "waiting backlog incorrectly blocked queue recovery"); checks++;

        long now = 120L * SECOND;
        long stableSince = now - 10L * SECOND;
        require(ChunkyBackpressurePolicy.canResume(64, 0.80, 512L * MIB,
                        stableSince, 10, false, 0L, now),
                "healthy low ACTIVE queue did not resume"); checks++;
        require(ChunkyBackpressurePolicy.canResume(64, 100_000, 0.80, 512L * MIB,
                        stableSince, 10, false, 0L, now),
                "WAITING dependencies incorrectly blocked resume"); checks++;
        require(!ChunkyBackpressurePolicy.canResume(65, 0.80, 512L * MIB,
                        stableSince, 10, false, 0L, now),
                "resume ignored ACTIVE low-water mark"); checks++;
        require(!ChunkyBackpressurePolicy.canResume(64, 0.81, 512L * MIB,
                        stableSince, 10, false, 0L, now),
                "resume crossed heap ceiling"); checks++;
        require(!ChunkyBackpressurePolicy.canResume(64, 0.80, 512L * MIB - 1,
                        stableSince, 10, false, 0L, now),
                "resume crossed absolute free-memory floor"); checks++;
        require(!ChunkyBackpressurePolicy.canResume(64, 0.80, 512L * MIB,
                        now - 9L * SECOND, 10, false, 0L, now),
                "resume ignored stable-queue dwell time"); checks++;

        require(!ChunkyBackpressurePolicy.shouldApplyRapidRePauseCooldown(
                        true, 10L * SECOND, 26L * SECOND),
                "pause outside rapid re-pause window incorrectly triggered cooldown"); checks++;
        require(ChunkyBackpressurePolicy.shouldApplyRapidRePauseCooldown(
                        true, 10L * SECOND, 25L * SECOND),
                "rapid re-pause boundary was not detected"); checks++;

        System.out.println("R118 TwoQueueBackpressureProbe: " + checks + "/" + checks + " PASS");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
