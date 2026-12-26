package ch.k42.metropolis.generator;

import java.util.Set;

/** R121 regression: watchdog reconciliation must not erase retry/dependency waits. */
public final class PlacementWatchdogRecoveryProbe {
    private PlacementWatchdogRecoveryProbe() { }

    public static void main(String[] args) {
        Set<Long> existingDependencies = Set.of(101L, 202L);

        check(PlacementWorkQueue.shouldActivateExistingDependencyWait(
                        true, existingDependencies, Set.of()),
                "a WAITING dependency job should activate when every required chunk is ready");

        check(!PlacementWorkQueue.shouldActivateExistingDependencyWait(
                        true, existingDependencies, Set.of(202L)),
                "a partially satisfied dependency job must remain WAITING");

        check(!PlacementWorkQueue.shouldActivateExistingDependencyWait(
                        true, Set.of(), Set.of()),
                "empty-dependency retry and wait-for-signal jobs must not be promoted by a watchdog");

        check(!PlacementWorkQueue.shouldActivateExistingDependencyWait(
                        false, existingDependencies, Set.of()),
                "an ACTIVE job must not be treated as a WAITING dependency job");

        check(!PlacementWorkQueue.shouldActivateExistingDependencyWait(
                        true, existingDependencies, null),
                "unknown readiness must fail closed and preserve the existing WAITING job");

        System.out.println("R121 placement watchdog preserves retry/dependency waits: PASS");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
