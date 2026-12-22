package ch.k42.metropolis.generator;

/** Queue-aware Chunky back-pressure. */
public final class ChunkyBackpressurePolicy {
    public static final double SOFT_PAUSE = 0.74; // post-GC retained heap
    public static final double RESUME_HEAP = 0.68;
    public static final double HARD_PAUSE = 0.92;  // instantaneous emergency ceiling
    public static final int QUEUE_PAUSE = 1024;
    public static final int QUEUE_RESUME = 64;
    /** Only jobs currently in the branch priority/retry queues; parked jobs do not count. */
    public static final int BRANCH_GROWTH_PAUSE = 128;
    public static final int BRANCH_GROWTH_RESUME = 16;
    public static final int BRANCH_GROWTH_WEIGHT = 2;
    public static final long MIN_FREE_RESUME_BYTES = 512L * 1024L * 1024L;
    public static final long QUEUE_STABILITY_NS = 10_000_000_000L;
    public static final int MIN_QUEUE_STABLE_SAMPLES = 10;
    public static final long RESUME_CONFIRM_NS = 30_000_000_000L;
    public static final long RAPID_REPAUSE_WINDOW_NS = 15_000_000_000L;
    public static final long RAPID_REPAUSE_COOLDOWN_NS = 5_000_000_000L;
    private ChunkyBackpressurePolicy() {}

    public static int populationQueueSize(int count) { return Math.max(0, count); }

    public static int weightedActiveQueueSize(int deferred, int runnableGrowth) {
        long total = (long) populationQueueSize(deferred)
                + (long) Math.max(0, runnableGrowth) * BRANCH_GROWTH_WEIGHT;
        return (int) Math.min(Integer.MAX_VALUE, total);
    }

    public static boolean queuesLowEnough(int deferred, int runnableGrowth) {
        return populationQueueSize(deferred) <= QUEUE_RESUME
                && Math.max(0, runnableGrowth) <= BRANCH_GROWTH_RESUME;
    }

    public static boolean queueRecoveryReady(int deferred, int runnableGrowth,
                                             long stableSince, int stableSamples, long now) {
        return queuesLowEnough(deferred, runnableGrowth)
                && stableSamples >= MIN_QUEUE_STABLE_SAMPLES
                && now - stableSince >= QUEUE_STABILITY_NS;
    }

    public static boolean hasEmergencyHeadroom(double retainedUsage, long remaining) {
        return retainedUsage <= RESUME_HEAP && remaining >= MIN_FREE_RESUME_BYTES;
    }

    public static boolean canResume(int deferred, int runnableGrowth,
                                    double retainedUsage, long remaining,
                                    long stableSince, int stableSamples,
                                    boolean cooldownActive, long recoveryNotBefore, long now) {
        return queuesLowEnough(deferred, runnableGrowth)
                && hasEmergencyHeadroom(retainedUsage, remaining)
                && (!cooldownActive || now - recoveryNotBefore >= 0L)
                && queueRecoveryReady(deferred, runnableGrowth, stableSince, stableSamples, now);
    }

    public static boolean shouldApplyRapidRePauseCooldown(boolean hasResumed,
                                                          long lastResumeAt, long pauseAt) {
        if (!hasResumed) return false;
        long elapsed = pauseAt - lastResumeAt;
        return elapsed >= 0L && elapsed <= RAPID_REPAUSE_WINDOW_NS;
    }

    public static boolean shouldEmergencyPause(double currentUsage) {
        return currentUsage >= HARD_PAUSE;
    }

    public static boolean shouldPause(double retainedUsage, int deferred, int runnableGrowth) {
        if (populationQueueSize(deferred) >= QUEUE_PAUSE
                || Math.max(0, runnableGrowth) >= BRANCH_GROWTH_PAUSE) return true;
        return retainedUsage >= SOFT_PAUSE;
    }
}
