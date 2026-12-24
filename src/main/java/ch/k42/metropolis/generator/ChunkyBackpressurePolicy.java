package ch.k42.metropolis.generator;

/**
 * Two-queue back-pressure policy.
 *
 * Chunky follows only the ACTIVE queue: every item there is drainable now.
 * The WAITING queue is work with one or more unmet dependencies. It must
 * remain accounted for, but must not stop Chunky from generating the chunks
 * that may satisfy those dependencies.
 */
public final class ChunkyBackpressurePolicy {
    /** Queue pressure is primary; heap pressure is an independent hard safety rail. */
    public static final double HARD_PAUSE = 0.92;
    public static final double RESUME_HEAP = 0.80;

    public static final int QUEUE_PAUSE = 1024;
    public static final int QUEUE_RESUME = 0; // resume only when ACTIVE is completely empty

    public static final long MIN_FREE_RESUME_BYTES = 512L * 1024L * 1024L;
    public static final long QUEUE_STABILITY_NS = 10_000_000_000L;
    public static final int MIN_QUEUE_STABLE_SAMPLES = 10;
    public static final long RESUME_CONFIRM_NS = 30_000_000_000L;
    public static final long RAPID_REPAUSE_WINDOW_NS = 15_000_000_000L;
    public static final long RAPID_REPAUSE_COOLDOWN_NS = 15_000_000_000L;

    private ChunkyBackpressurePolicy() {}

    /** Saturating sum of every subsystem's drainable work. */
    public static int activeQueueSize(int populationActive, int branchActive, int metadataActive) {
        long total = (long) Math.max(0, populationActive)
                + Math.max(0, branchActive)
                + Math.max(0, metadataActive);
        return (int) Math.min(Integer.MAX_VALUE, total);
    }

    /** Waiting work is reported separately and deliberately excluded from Chunky's gate. */
    public static int waitingQueueSize(int branchWaiting, int metadataWaiting) {
        long total = (long) Math.max(0, branchWaiting) + Math.max(0, metadataWaiting);
        return (int) Math.min(Integer.MAX_VALUE, total);
    }

    public static boolean queuesLowEnough(int activeQueue) {
        return Math.max(0, activeQueue) == 0;
    }

    /** Compatibility overload; waiting dependencies never gate population recovery. */
    public static boolean queuesLowEnough(int activeQueue, int waitingQueue) {
        return queuesLowEnough(activeQueue);
    }

    public static boolean queueRecoveryReady(int activeQueue, long stableSince,
                                             int stableSamples, long now) {
        return queuesLowEnough(activeQueue)
                && stableSamples >= MIN_QUEUE_STABLE_SAMPLES
                && now - stableSince >= QUEUE_STABILITY_NS;
    }

    /** Compatibility overload; waiting dependencies never gate population recovery. */
    public static boolean queueRecoveryReady(int activeQueue, int waitingQueue,
                                             long stableSince, int stableSamples, long now) {
        return queueRecoveryReady(activeQueue, stableSince, stableSamples, now);
    }

    public static boolean hasEmergencyHeadroom(double currentUsage, long remaining) {
        return currentUsage <= RESUME_HEAP && remaining >= MIN_FREE_RESUME_BYTES;
    }

    public static boolean canResume(int activeQueue, double currentUsage, long remaining,
                                    long stableSince, int stableSamples,
                                    boolean cooldownActive, long recoveryNotBefore, long now) {
        return queuesLowEnough(activeQueue)
                && hasEmergencyHeadroom(currentUsage, remaining)
                && (!cooldownActive || now - recoveryNotBefore >= 0L)
                && queueRecoveryReady(activeQueue, stableSince, stableSamples, now);
    }

    /** Compatibility overload: waiting jobs stay retained but do not block resume. */
    public static boolean canResume(int activeQueue, int waitingQueue,
                                    double currentUsage, long remaining,
                                    long stableSince, int stableSamples,
                                    boolean cooldownActive, long recoveryNotBefore, long now) {
        return canResume(activeQueue, currentUsage, remaining, stableSince,
                stableSamples, cooldownActive, recoveryNotBefore, now);
    }

    public static boolean shouldApplyRapidRePauseCooldown(boolean hasResumed,
                                                          long lastResumeAt, long pauseAt) {
        if (!hasResumed) return false;
        long elapsed = pauseAt - lastResumeAt;
        return elapsed >= 0L && elapsed <= RAPID_REPAUSE_WINDOW_NS;
    }

    /** Only drainable work can pause for queue pressure; heap remains a hard safeguard. */
    public static boolean shouldPause(double currentUsage, int activeQueue) {
        return Math.max(0, activeQueue) >= QUEUE_PAUSE
                || currentUsage >= HARD_PAUSE;
    }

    /**
     * Any live player session takes priority over bulk pre-generation because Paper's chunk workers are shared across worlds. Chunky can
     * otherwise occupy the chunk workers while a movement packet is waiting
     * synchronously for a not-yet-generated chunk.
     */
    public static boolean shouldPauseForPlayers(double currentUsage, int activeQueue, int onlinePlayers) {
        return Math.max(0, onlinePlayers) > 0 || shouldPause(currentUsage, activeQueue);
    }

    /** Every player must leave the server before a plugin-owned pre-generation pause can resume. */
    public static boolean canResumeForPlayers(int activeQueue, double currentUsage, long remaining,
                                              long stableSince, int stableSamples,
                                              boolean cooldownActive, long recoveryNotBefore,
                                              long now, int onlinePlayers) {
        return Math.max(0, onlinePlayers) == 0
                && canResume(activeQueue, currentUsage, remaining, stableSince, stableSamples,
                        cooldownActive, recoveryNotBefore, now);
    }

    /** Compatibility overload; the third argument is the WAITING queue and is ignored. */
    public static boolean shouldPause(double currentUsage, int activeQueue, int waitingQueue) {
        return shouldPause(currentUsage, activeQueue);
    }
}
