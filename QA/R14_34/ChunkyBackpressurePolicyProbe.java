package ch.k42.metropolis.generator;

/** Regression tests for the current two-queue Chunky recovery gate. */
public final class ChunkyBackpressurePolicyProbe {
    private static final long SECOND = 1_000_000_000L;
    private static final long MIB = 1024L * 1024L;

    private ChunkyBackpressurePolicyProbe() {}

    public static void main(String[] args) {
        int checks = 0;
        long now = 120L * SECOND;
        long stableSince = now - 30L * SECOND;
        long free = 1024L * MIB;

        require(ChunkyBackpressurePolicy.activeQueueSize(70, 80, 5) == 155,
                "ACTIVE queue must combine population, placement/branch and metadata work"); checks++;
        require(ChunkyBackpressurePolicy.activeQueueSize(Integer.MAX_VALUE, Integer.MAX_VALUE, 1)
                        == Integer.MAX_VALUE,
                "ACTIVE queue sum must saturate safely"); checks++;
        require(ChunkyBackpressurePolicy.waitingQueueSize(70, 80) == 150,
                "WAITING dependencies must remain separately accounted"); checks++;
        require(ChunkyBackpressurePolicy.waitingQueueSize(Integer.MAX_VALUE, Integer.MAX_VALUE)
                        == Integer.MAX_VALUE,
                "WAITING queue sum must saturate safely"); checks++;

        require(ChunkyBackpressurePolicy.queuesLowEnough(0),
                "an empty ACTIVE queue must be low enough"); checks++;
        require(ChunkyBackpressurePolicy.queuesLowEnough(0, 50_000),
                "WAITING dependencies must not block an empty ACTIVE queue"); checks++;
        require(!ChunkyBackpressurePolicy.queuesLowEnough(1, 0),
                "one remaining ACTIVE item must block recovery"); checks++;
        require(ChunkyBackpressurePolicy.queueRecoveryReady(0, stableSince, 10, now),
                "empty ACTIVE queue with ten stable samples and ten seconds must recover"); checks++;
        require(ChunkyBackpressurePolicy.queueRecoveryReady(0, 50_000, stableSince, 10, now),
                "WAITING queue must not block recovery through the compatibility overload"); checks++;
        require(!ChunkyBackpressurePolicy.queueRecoveryReady(1, stableSince, 10, now),
                "non-empty ACTIVE queue must block recovery"); checks++;
        require(!ChunkyBackpressurePolicy.queueRecoveryReady(0, stableSince, 9, now),
                "fewer than ten stable samples must block recovery"); checks++;
        require(!ChunkyBackpressurePolicy.queueRecoveryReady(0, now - 9L * SECOND, 10, now),
                "less than ten seconds of stability must block recovery"); checks++;

        require(ChunkyBackpressurePolicy.hasEmergencyHeadroom(0.80, free),
                "80% heap with ample free memory should pass the independent heap gate"); checks++;
        require(!ChunkyBackpressurePolicy.hasEmergencyHeadroom(0.801, free),
                "heap above the 80% resume ceiling must block recovery"); checks++;
        require(!ChunkyBackpressurePolicy.hasEmergencyHeadroom(0.80, 511L * MIB),
                "less than 512 MiB free must block recovery"); checks++;

        require(ChunkyBackpressurePolicy.canResume(0, 50_000, 0.80, free,
                        stableSince, 10, false, 0L, now),
                "WAITING work must not block resume when ACTIVE is empty and heap is safe"); checks++;
        require(!ChunkyBackpressurePolicy.canResume(1, 0.40, free,
                        stableSince, 10, false, 0L, now),
                "remaining ACTIVE work must block resume even with low heap"); checks++;
        require(!ChunkyBackpressurePolicy.canResume(0, 0.80, free,
                        stableSince, 10, true, now + SECOND, now),
                "future recovery cooldown must block resume"); checks++;
        require(ChunkyBackpressurePolicy.canResume(0, 0.80, free,
                        stableSince, 10, true, now - SECOND, now),
                "expired recovery cooldown must permit otherwise healthy resume"); checks++;

        require(!ChunkyBackpressurePolicy.shouldPause(0.91, 1023),
                "queue pressure below 1024 and heap below 92% must not pause"); checks++;
        require(ChunkyBackpressurePolicy.shouldPause(0.50, 1024),
                "1024 ACTIVE items must trigger queue back-pressure"); checks++;
        require(ChunkyBackpressurePolicy.shouldPause(0.92, 0),
                "92% heap must remain an independent hard pause safeguard"); checks++;
        require(!ChunkyBackpressurePolicy.shouldPause(0.50, 0, 50_000),
                "WAITING dependencies must not trigger Chunky pause"); checks++;
        require(ChunkyBackpressurePolicy.shouldPauseForPlayers(0.10, 0, 1),
                "any live player must pause bulk pre-generation"); checks++;
        require(!ChunkyBackpressurePolicy.canResumeForPlayers(0, 0.40, free,
                        stableSince, 10, false, 0L, now, 1),
                "Chunky must not resume bulk pre-generation while a player is online"); checks++;
        require(ChunkyBackpressurePolicy.canResumeForPlayers(0, 0.40, free,
                        stableSince, 10, false, 0L, now, 0),
                "Chunky may resume after players leave and ACTIVE/heap gates pass"); checks++;

        require(ChunkyBackpressurePolicy.shouldApplyRapidRePauseCooldown(
                        true, 10L * SECOND, 22L * SECOND),
                "12-second rapid re-pause must trigger cooldown"); checks++;
        require(ChunkyBackpressurePolicy.shouldApplyRapidRePauseCooldown(
                        true, 10L * SECOND, 25L * SECOND),
                "15-second rapid re-pause boundary must trigger cooldown"); checks++;
        require(!ChunkyBackpressurePolicy.shouldApplyRapidRePauseCooldown(
                        true, 10L * SECOND, 25L * SECOND + 1L),
                "pause outside the rapid re-pause window must not trigger cooldown"); checks++;
        require(!ChunkyBackpressurePolicy.shouldApplyRapidRePauseCooldown(
                        false, 10L * SECOND, 11L * SECOND),
                "first pause must not trigger rapid re-pause cooldown"); checks++;

        System.out.println("R14.34 ChunkyBackpressurePolicyProbe: " + checks + "/" + checks + " PASS");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
