package ch.k42.metropolis.generator;

/** R120 regression: resume only after ACTIVE is empty; WAITING is not a gate. */
public final class ActiveQueueDrainProbe {
    private ActiveQueueDrainProbe() { }

    public static void main(String[] args) {
        long now = ChunkyBackpressurePolicy.QUEUE_STABILITY_NS;
        long free = ChunkyBackpressurePolicy.MIN_FREE_RESUME_BYTES;
        int stable = ChunkyBackpressurePolicy.MIN_QUEUE_STABLE_SAMPLES;

        check(ChunkyBackpressurePolicy.queuesLowEnough(0),
                "an empty ACTIVE queue must be considered drained");
        check(!ChunkyBackpressurePolicy.queuesLowEnough(1),
                "even one ACTIVE job must prevent resume");
        check(!ChunkyBackpressurePolicy.canResume(
                        1, 50_000, 0.50, free, 0L, stable, false, 0L, now),
                "a nonempty ACTIVE queue must block resume regardless of WAITING depth");
        check(ChunkyBackpressurePolicy.canResume(
                        0, 50_000, 0.50, free, 0L, stable, false, 0L, now),
                "a large WAITING backlog must not block resume after ACTIVE clears");
        check(!ChunkyBackpressurePolicy.canResume(
                        0, 50_000, 0.81, free, 0L, stable, false, 0L, now),
                "the independent heap recovery ceiling must remain in force");
        check(!ChunkyBackpressurePolicy.shouldPause(0.25, 0, 100_000),
                "WAITING backlog must not cause a protective pause");
        check(ChunkyBackpressurePolicy.shouldPause(0.25, 1024, 0),
                "ACTIVE pressure must still cause a protective pause");

        System.out.println("R120 ACTIVE queue must drain to zero; WAITING ignored: PASS");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
