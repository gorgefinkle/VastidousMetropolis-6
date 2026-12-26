package ch.k42.metropolis.generator;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

/**
 * The one placement-work scheduler for a world.
 *
 * A placement is represented in exactly one of two queues:
 * ACTIVE means it can be attempted now; WAITING means a dependency is
 * outstanding or a bounded retry delay has not elapsed. A task is removed
 * only when its Work returns complete after confirming placement.
 *
 * Durable subsystems keep their job records on disk; these records are
 * backing storage for the same logical jobs, not additional scheduling queues.
 */
public final class PlacementWorkQueue {
    public interface Work {
        Result drain() throws Exception;
    }

    public static final class Result {
        private final boolean complete;
        private final Set<Long> dependencies;
        private final long retryTicks;

        private Result(boolean complete, Set<Long> dependencies, long retryTicks) {
            this.complete = complete;
            this.dependencies = dependencies == null ? Set.of() : Set.copyOf(dependencies);
            this.retryTicks = Math.max(0L, retryTicks);
        }

        public static Result complete() {
            return new Result(true, Set.of(), 0L);
        }

        public static Result waitingFor(Set<Long> dependencies) {
            if (dependencies == null || dependencies.isEmpty()) {
                throw new IllegalArgumentException("WAITING dependencies cannot be empty");
            }
            return new Result(false, dependencies, 0L);
        }

        public static Result retryAfter(long ticks) {
            return new Result(false, Set.of(), Math.max(1L, ticks));
        }

        /** Wait until the owning subsystem explicitly reactivates this handle. */
        public static Result waitForSignal() {
            return new Result(false, Set.of(), Long.MAX_VALUE);
        }
    }

    public static final class Handle {
        private final Scope scope;
        private final Object key;
        private final Work work;
        private final Runnable onComplete;
        private State state = State.WAITING;
        private final Set<Long> dependencies = new HashSet<>();
        private long retryAt;
        private boolean complete;

        private Handle(Scope scope, Object key, Work work, Runnable onComplete) {
            this.scope = scope;
            this.key = key;
            this.work = work;
            this.onComplete = onComplete;
        }

        public boolean isComplete() { return complete; }
        public boolean isActive() { return state == State.ACTIVE; }
        public boolean isWaiting() { return state == State.WAITING; }
    }

    private enum State { ACTIVE, WAITING, COMPLETE }

    private static final Map<UUID, Scope> SCOPES = new HashMap<>();
    private static final int MAX_DRAINS_PER_TICK = 32;
    private static final int MAX_RETRY_SCANS_PER_TICK = 256;
    private static final long DRAIN_BUDGET_NS = 12_000_000L;
    private static final long ERROR_RETRY_TICKS = 20L;

    private PlacementWorkQueue() { }

    public static synchronized Handle submit(Plugin plugin, World world, Object key,
                                             Work work, boolean initiallyActive,
                                             Runnable onComplete) {
        if (plugin == null || !plugin.isEnabled() || world == null || key == null || work == null) {
            throw new IllegalArgumentException("Active plugin, world, key and work are required");
        }
        Scope scope = SCOPES.computeIfAbsent(world.getUID(), ignored -> new Scope(plugin, world));
        Handle existing = scope.jobs.get(key);
        if (existing != null && !existing.complete) {
            if (initiallyActive) scope.activate(existing);
            // Existing handles may outlive a transiently rejected timer registration.
            scope.ensureTicker();
            return existing;
        }
        Handle handle = new Handle(scope, key, work, onComplete);
        scope.jobs.put(key, handle);
        if (initiallyActive) scope.activate(handle);
        else scope.waitFor(handle, Set.of(), 1L);
        scope.ensureTicker();
        return handle;
    }

    /**
     * Ensure that a durable payload has a scheduler handle without restarting
     * an existing job's retry delay or dependency wait. Existing dependency
     * waits are reconciled against the prerequisites that are now satisfied;
     * timer-based retries and wait-for-signal jobs are never promoted here.
     *
     * This is the only registration API for periodic recovery/watchdog sweeps.
     * Event handlers that have actually observed readiness should continue to
     * use submit()/activate()/wake().
     */
    public static synchronized Handle ensure(Plugin plugin, World world, Object key,
                                              Work work, Set<Long> requiredDependencies,
                                              Set<Long> satisfiedDependencies,
                                              Runnable onComplete) {
        if (plugin == null || !plugin.isEnabled() || world == null || key == null || work == null) {
            throw new IllegalArgumentException("Active plugin, world, key and work are required");
        }
        Set<Long> required = requiredDependencies == null
                ? Set.of() : Set.copyOf(requiredDependencies);
        Set<Long> satisfied = satisfiedDependencies == null
                ? Set.of() : Set.copyOf(satisfiedDependencies);
        Scope scope = SCOPES.computeIfAbsent(world.getUID(), ignored -> new Scope(plugin, world));
        Handle existing = scope.jobs.get(key);
        if (existing != null && !existing.complete) {
            scope.reconcileDependencyReadiness(existing, required, satisfied);
            scope.ensureTicker();
            return existing;
        }

        Handle handle = new Handle(scope, key, work, onComplete);
        scope.jobs.put(key, handle);
        Set<Long> unresolved = unresolvedDependencies(required, satisfied);
        if (unresolved.isEmpty()) scope.activate(handle);
        else scope.waitFor(handle, unresolved, Long.MAX_VALUE);
        scope.ensureTicker();
        return handle;
    }

    /** Pure state predicate shared with the R121 recovery regression probe. */
    static boolean shouldActivateExistingDependencyWait(boolean waiting,
                                                         Set<Long> existingDependencies,
                                                         Set<Long> unresolvedRequiredDependencies) {
        return waiting && existingDependencies != null && !existingDependencies.isEmpty()
                && unresolvedRequiredDependencies != null && unresolvedRequiredDependencies.isEmpty();
    }

    private static Set<Long> unresolvedDependencies(Set<Long> required, Set<Long> satisfied) {
        Set<Long> unresolved = new HashSet<>(required);
        unresolved.removeAll(satisfied);
        return unresolved;
    }

    public static synchronized void activate(Handle handle) {
        if (handle == null || handle.complete) return;
        handle.scope.activate(handle);
        handle.scope.ensureTicker();
    }

    public static synchronized void waitFor(Handle handle, Set<Long> dependencies, long retryTicks) {
        if (handle == null || handle.complete) return;
        handle.scope.waitFor(handle, dependencies, retryTicks);
        handle.scope.ensureTicker();
    }

    public static synchronized void wake(Object key, World world) {
        if (key == null || world == null) return;
        Scope scope = SCOPES.get(world.getUID());
        if (scope == null) return;
        Handle handle = scope.jobs.get(key);
        if (handle != null) {
            scope.activate(handle);
            scope.ensureTicker();
        }
    }

    /** Complete a chunk dependency and release only tasks waiting on that exact chunk. */
    public static synchronized void dependencyCompleted(World world, int chunkX, int chunkZ) {
        if (world == null) return;
        Scope scope = SCOPES.get(world.getUID());
        if (scope == null) return;
        long key = chunkKey(chunkX, chunkZ);
        Set<Handle> waiting = scope.waitersByChunk.remove(key);
        if (waiting == null || waiting.isEmpty()) return;
        for (Handle handle : new HashSet<>(waiting)) {
            if (handle.complete || handle.state != State.WAITING) continue;
            handle.dependencies.remove(key);
            if (handle.dependencies.isEmpty()) {
                scope.activate(handle);
                scope.ensureTicker();
            }
        }
    }

    /** Move jobs waiting on an async chunk load to a bounded retry delay after that load fails. */
    public static synchronized void retryDependency(World world, int chunkX, int chunkZ, long retryTicks) {
        if (world == null) return;
        Scope scope = SCOPES.get(world.getUID());
        if (scope == null) return;
        long key = chunkKey(chunkX, chunkZ);
        Set<Handle> waiting = scope.waitersByChunk.get(key);
        if (waiting == null || waiting.isEmpty()) return;
        for (Handle handle : new HashSet<>(waiting)) {
            if (!handle.complete && handle.state == State.WAITING) {
                // Recheck every dependency after the cooldown. A subsequent
                // drain will re-register only the still-unfulfilled chunks.
                scope.waitFor(handle, Set.of(), Math.max(1L, retryTicks));
                scope.ensureTicker();
            }
        }
    }

    /** Re-arm every world ticker; queued jobs remain retained if Bukkit rejected a previous timer. */
    public static synchronized void ensureTickers(Plugin plugin) {
        if (plugin == null || !plugin.isEnabled()) return;
        for (Scope scope : SCOPES.values()) {
            if (scope.plugin == plugin) scope.ensureTicker();
        }
    }

    /** Count every placement operation that is drainable now in this world. */
    public static synchronized int activeCount(World world) {
        Scope scope = world == null ? null : SCOPES.get(world.getUID());
        return scope == null ? 0 : scope.active.size();
    }

    /** Count every retained placement operation whose prerequisites are not yet satisfied. */
    public static synchronized int waitingCount(World world) {
        Scope scope = world == null ? null : SCOPES.get(world.getUID());
        return scope == null ? 0 : scope.waiting.size();
    }

    /** Compact type counts for ACTIVE work only; WAITING jobs are intentionally excluded. */
    public static synchronized String activeWorkSummary(World world) {
        Scope scope = world == null ? null : SCOPES.get(world.getUID());
        if (scope == null || scope.active.isEmpty()) return "{}";
        Map<String, Integer> counts = new java.util.TreeMap<>();
        for (Handle handle : scope.active) {
            String type = handle.work.getClass().getSimpleName();
            if (type == null || type.isBlank()) type = handle.work.getClass().getName();
            counts.merge(type, 1, Integer::sum);
        }
        return counts.toString();
    }

    public static synchronized int pendingCount(World world) {
        return activeCount(world) + waitingCount(world);
    }

    /** Total ACTIVE work across currently loaded worlds. */
    public static synchronized int activeCountAll() {
        long total = 0L;
        for (Scope scope : SCOPES.values()) total += scope.active.size();
        return (int) Math.min(Integer.MAX_VALUE, total);
    }

    /** Total WAITING work across currently loaded worlds. */
    public static synchronized int waitingCountAll() {
        long total = 0L;
        for (Scope scope : SCOPES.values()) total += scope.waiting.size();
        return (int) Math.min(Integer.MAX_VALUE, total);
    }

    public static synchronized void shutdownNow(Plugin plugin) {
        Iterator<Map.Entry<UUID, Scope>> iterator = SCOPES.entrySet().iterator();
        while (iterator.hasNext()) {
            Scope scope = iterator.next().getValue();
            if (plugin == null || scope.plugin == plugin) {
                scope.shutdown();
                iterator.remove();
            }
        }
    }

    public static long chunkKey(int x, int z) {
        return ((long) x << 32) ^ (z & 0xffffffffL);
    }

    private static final class Scope implements Runnable {
        final Plugin plugin;
        final World world;
        final ArrayDeque<Handle> active = new ArrayDeque<>();
        final ArrayDeque<Handle> waiting = new ArrayDeque<>();
        final Map<Object, Handle> jobs = new HashMap<>();
        final Map<Long, Set<Handle>> waitersByChunk = new HashMap<>();
        BukkitTask ticker;
        long ticks;
        boolean closed;
        boolean tickerFailureLogged;

        Scope(Plugin plugin, World world) {
            this.plugin = plugin;
            this.world = world;
        }

        void ensureTicker() {
            if (closed || !plugin.isEnabled()) return;
            if (ticker != null && !ticker.isCancelled()) return;
            ticker = null;
            try {
                ticker = Bukkit.getScheduler().runTaskTimer(plugin, this, 1L, 1L);
                if (ticker == null) throw new IllegalStateException("Bukkit returned no placement queue ticker");
                tickerFailureLogged = false;
            } catch (RuntimeException rejected) {
                if (!tickerFailureLogged) {
                    tickerFailureLogged = true;
                    plugin.getLogger().warning("[PLACEMENT-QUEUE] Drain ticker registration failed for "
                            + world.getName() + "; all ACTIVE/WAITING jobs remain retained and the watchdog "
                            + "will retry: " + rejected.getClass().getSimpleName() + ": "
                            + String.valueOf(rejected.getMessage()));
                }
            }
        }

        /**
         * Periodic recovery may resolve an already-waiting chunk dependency,
         * but must not turn retry-delay or wait-for-signal jobs into ACTIVE work.
         */
        void reconcileDependencyReadiness(Handle handle, Set<Long> required,
                                           Set<Long> satisfied) {
            if (closed || handle.complete || handle.state != State.WAITING) return;
            Set<Long> unresolved = unresolvedDependencies(required, satisfied);
            if (shouldActivateExistingDependencyWait(true, handle.dependencies, unresolved)) {
                activate(handle);
            } else if (!handle.dependencies.isEmpty() && !unresolved.isEmpty()
                    && !unresolved.equals(handle.dependencies)) {
                // Remove dependencies already satisfied without losing the
                // remaining dependency registrations or inventing a retry.
                waitFor(handle, unresolved, Long.MAX_VALUE);
            }
            // Empty dependency sets represent retry deadlines or explicit
            // waitForSignal(); watchdog reconciliation must leave both alone.
        }

        void clearDependencies(Handle handle) {
            for (long dependency : handle.dependencies) {
                Set<Handle> found = waitersByChunk.get(dependency);
                if (found == null) continue;
                found.remove(handle);
                if (found.isEmpty()) waitersByChunk.remove(dependency);
            }
            handle.dependencies.clear();
        }

        void activate(Handle handle) {
            if (closed || handle.complete || handle.state == State.ACTIVE) return;
            if (handle.state == State.WAITING) waiting.remove(handle);
            clearDependencies(handle);
            handle.retryAt = 0L;
            handle.state = State.ACTIVE;
            active.addLast(handle);
        }

        void waitFor(Handle handle, Set<Long> dependencies, long retryTicks) {
            if (closed || handle.complete) return;
            if (handle.state == State.ACTIVE) active.remove(handle);
            else if (handle.state == State.WAITING) waiting.remove(handle);
            clearDependencies(handle);
            handle.state = State.WAITING;
            handle.retryAt = dependencies == null || dependencies.isEmpty()
                    ? (retryTicks == Long.MAX_VALUE ? Long.MAX_VALUE : ticks + Math.max(1L, retryTicks))
                    : Long.MAX_VALUE;
            if (dependencies != null && !dependencies.isEmpty()) {
                handle.dependencies.addAll(dependencies);
                for (long key : handle.dependencies) {
                    waitersByChunk.computeIfAbsent(key, ignored -> new HashSet<>()).add(handle);
                }
            }
            waiting.addLast(handle);
        }

        private void complete(Handle handle) {
            if (handle.state == State.ACTIVE) active.remove(handle);
            else if (handle.state == State.WAITING) waiting.remove(handle);
            clearDependencies(handle);
            handle.state = State.COMPLETE;
            handle.complete = true;
            jobs.remove(handle.key);
            if (handle.onComplete != null) {
                try {
                    handle.onComplete.run();
                } catch (RuntimeException failure) {
                    plugin.getLogger().severe("Placement completion callback failed for " + handle.key + ": " + failure);
                }
            }
        }

        private void promoteDueRetries() {
            int scans = Math.min(waiting.size(), MAX_RETRY_SCANS_PER_TICK);
            for (int i = 0; i < scans; i++) {
                Handle handle = waiting.pollFirst();
                if (handle == null) break;
                if (handle.complete || handle.state != State.WAITING) continue;
                if (handle.dependencies.isEmpty() && handle.retryAt > 0L && ticks >= handle.retryAt) {
                    activate(handle);
                } else {
                    waiting.addLast(handle);
                }
            }
        }

        @Override
        public void run() {
            synchronized (PlacementWorkQueue.class) {
                runLocked();
            }
        }

        private void runLocked() {
            if (closed || !plugin.isEnabled()) {
                shutdown();
                synchronized (PlacementWorkQueue.class) {
                    SCOPES.remove(world.getUID(), this);
                }
                return;
            }
            ticks++;
            promoteDueRetries();
            long started = System.nanoTime();
            int count = 0;
            int scans = Math.min(active.size(), MAX_DRAINS_PER_TICK);
            while (scans-- > 0 && count < MAX_DRAINS_PER_TICK) {
                if (count > 0 && System.nanoTime() - started >= DRAIN_BUDGET_NS) break;
                Handle handle = active.pollFirst();
                if (handle == null) break;
                if (handle.complete || handle.state != State.ACTIVE) continue;
                Result result;
                try {
                    result = handle.work.drain();
                    if (result == null) result = Result.retryAfter(ERROR_RETRY_TICKS);
                } catch (Throwable failure) {
                    plugin.getLogger().severe("Placement work remains queued after failure (" + handle.key + "): " + failure);
                    result = Result.retryAfter(ERROR_RETRY_TICKS);
                }
                if (result.complete) {
                    complete(handle);
                } else {
                    waitFor(handle, result.dependencies, result.retryTicks);
                }
                count++;
            }
            if (active.isEmpty() && waiting.isEmpty()) {
                shutdown();
                SCOPES.remove(world.getUID(), this);
            }
        }

        void shutdown() {
            if (closed) return;
            closed = true;
            if (ticker != null) {
                try { ticker.cancel(); } catch (RuntimeException ignoredDuringDisable) { }
                ticker = null;
            }
            // Durable subsystems retain their own records. Non-durable jobs are
            // deliberately not marked complete here; the owning world/provider
            // is shutting down and must reconstruct them on the next load.
            active.clear();
            waiting.clear();
            waitersByChunk.clear();
            jobs.clear();
        }
    }
}
