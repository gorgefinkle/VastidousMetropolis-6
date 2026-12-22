package ch.k42.metropolis.grid.urbanGrid.provider;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import ch.k42.metropolis.generator.ChunkyMemoryValve;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

/**
 * Opportunistic, prioritized drain for deferred branch-growth builds.
 *
 * Branch growth never requests a chunk load and never holds a chunk ticket.
 * It runs only when every exact dependency chunk is already loaded and has
 * completed the full Metropolis population lifecycle. Population-completion
 * events wake only the builds that depend on that chunk.
 *
 * Newly eligible work is prioritized, but ordinary retries retain a reserved
 * share of each tick so a stream of fresh events cannot starve older work.
 * All world access remains on the server thread and the drain has a separate,
 * bounded per-tick work budget.
 */
public final class BranchGrowthDrain implements Runnable {
    private static final int BUILDS_PER_TICK = BranchGrowthQueuePolicy.BUILDS_PER_TICK;
    private static final int MAX_PRIORITY_BUILDS_PER_TICK =
            BranchGrowthQueuePolicy.MAX_PRIORITY_BUILDS_PER_TICK;
    private static final int SCANS_PER_TICK = 256;
    private static final long SOFT_WORK_BUDGET_NS = 12_000_000L;
    private static final long RETRY_TICKS = 20L;
    private static BranchGrowthDrain instance;

    private final Plugin plugin;
    private BukkitTask ticker;
    private volatile boolean closed;
    private long tick;
    /** Just-enqueued or event-woken work; drained before the ordinary retry queue. */
    private final ArrayDeque<Job> priorityQueue = new ArrayDeque<>();
    /** Failed flushes and incomplete-ready retries; never allowed to starve. */
    private final ArrayDeque<Job> rotation = new ArrayDeque<>();
    private final IdentityHashMap<Object, IdentityHashMap<Object, Job>> jobs = new IdentityHashMap<>();
    /** Reverse index: a completed chunk wakes only builds that actually depend on it. */
    private final Map<UUID, BranchGrowthWaitIndex<Job>> populationWaiters = new HashMap<>();
    /** Notifications may originate off-thread; queue mutations happen in run(). */
    private final ConcurrentLinkedQueue<Job> completedPopulationSignals = new ConcurrentLinkedQueue<>();
    private int pendingJobs;

    private Method flushMethod;
    private Field pendingField;
    private Field waitingField;
    private Field worldField;

    private BranchGrowthDrain(Plugin plugin) { this.plugin = plugin; }

    public static void shutdownNow() {
        BranchGrowthDrain current = instance;
        if (current != null) current.shutdown();
    }

    /** Jobs queued for immediate drain; parked future-chunk waiters are excluded. */
    public static int pendingRunnableCount(World world) {
        BranchGrowthDrain current = instance;
        return current == null || current.closed || world == null ? 0 : current.queuedFor(world);
    }

    private int queuedFor(World world) {
        int count = 0;
        for (Job job : this.priorityQueue) if (job.queued && job.world == world) count++;
        for (Job job : this.rotation) if (job.queued && job.world == world) count++;
        return count;
    }

    private void reportRunnableCounts() {
        for (World world : Bukkit.getWorlds()) {
            ChunkyMemoryValve.growthRunnablePending(world, this.queuedFor(world));
        }
    }

    private static World resolveWorld(Object acc) {
        try {
            Field field = acc.getClass().getDeclaredField("world");
            field.setAccessible(true);
            Object value = field.get(acc);
            return value instanceof World ? (World) value : null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return null;
        }
    }

    public static void enqueue(Object owner, Object build, Object acc) {
        if (owner == null || build == null || acc == null) return;
        BranchGrowthDrain current = instance;
        if (current != null && (current.closed || !current.plugin.isEnabled())) {
            current.shutdown();
            return;
        }
        if (current == null) {
            Plugin plugin = Bukkit.getPluginManager().getPlugin("Metropolis");
            if (plugin == null || !plugin.isEnabled()) return;
            current = new BranchGrowthDrain(plugin);
            instance = current;
        }

        IdentityHashMap<Object, Job> ownerJobs =
                current.jobs.computeIfAbsent(owner, ignored -> new IdentityHashMap<>());
        Job existing = ownerJobs.get(build);
        if (existing != null) {
            existing.retryAt = Math.min(existing.retryAt, current.tick);
            current.queueReady(existing, true);
            current.reportRunnableCounts();
            return;
        }

        Job job = new Job(owner, build, acc);
        ownerJobs.put(build, job);
        current.pendingJobs++;
        current.queueReady(job, true);
        current.reportRunnableCounts();
        if (current.ticker == null) {
            try {
                current.ticker = Bukkit.getScheduler().runTaskTimer(current.plugin, current, 1L, 1L);
            } catch (RuntimeException rejectedDuringDisable) {
                if (current.closed || !current.plugin.isEnabled()) {
                    current.shutdown();
                    return;
                }
                throw rejectedDuringDisable;
            }
        }
    }

    private void reflect(Job job) throws ReflectiveOperationException {
        if (flushMethod != null) return;
        ClassLoader loader = job.owner.getClass().getClassLoader();
        Class<?> parcelClass = Class.forName(
                "ch.k42.metropolis.grid.urbanGrid.parcel.Parcel", false, loader);
        Class<?> accumulatorClass = job.acc.getClass();
        flushMethod = job.owner.getClass().getDeclaredMethod(
                "flushBuildNow", parcelClass, accumulatorClass);
        flushMethod.setAccessible(true);
        pendingField = job.owner.getClass().getDeclaredField("pendingBuilds");
        pendingField.setAccessible(true);
        waitingField = accumulatorClass.getDeclaredField("waitingChunks");
        waitingField.setAccessible(true);
        worldField = accumulatorClass.getDeclaredField("world");
        worldField.setAccessible(true);
    }

    private boolean stillPending(Job job) throws ReflectiveOperationException {
        @SuppressWarnings("unchecked")
        Map<Object, Object> pending = (Map<Object, Object>) pendingField.get(job.owner);
        return pending.get(job.build) == job.acc;
    }

    @SuppressWarnings("unchecked")
    private Set<Long> missing(Job job) throws ReflectiveOperationException {
        return (Set<Long>) waitingField.get(job.acc);
    }

    private World world(Job job) throws ReflectiveOperationException {
        if (job.world == null) job.world = (World) worldField.get(job.acc);
        return job.world;
    }

    private void removeFromQueue(Job job) {
        if (!job.queued) return;
        if (job.priorityQueued) priorityQueue.remove(job);
        else rotation.remove(job);
        job.queued = false;
        job.priorityQueued = false;
    }

    private void queueReady(Job job, boolean priority) {
        clearPopulationWait(job);
        if (job.queued) {
            if (priority && !job.priorityQueued) {
                rotation.remove(job);
                priorityQueue.addLast(job);
                job.priorityQueued = true;
            }
            job.parked = false;
            return;
        }
        job.queued = true;
        job.parked = false;
        job.priorityQueued = priority;
        (priority ? priorityQueue : rotation).addLast(job);
    }

    private void park(Job job, World world, Set<Long> waiting) {
        removeFromQueue(job);
        job.parked = true;
        clearPopulationWait(job);
        if (world != null && waiting != null && !waiting.isEmpty()) {
            populationWaiters.computeIfAbsent(world.getUID(),
                    ignored -> new BranchGrowthWaitIndex<>()).register(job, waiting);
        }
    }

    private void clearPopulationWait(Job job) {
        Iterator<Map.Entry<UUID, BranchGrowthWaitIndex<Job>>> iterator =
                populationWaiters.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<UUID, BranchGrowthWaitIndex<Job>> entry = iterator.next();
            entry.getValue().clear(job);
            if (entry.getValue().waiterCount() == 0) iterator.remove();
        }
    }

    /**
     * A normal chunk load or completed Metropolis population pass wakes only
     * dependent jobs. No chunk is loaded, generated, ticketed, or retained here.
     */
    public static void notifyChunkPopulationComplete(World world, int chunkX, int chunkZ) {
        BranchGrowthDrain current = instance;
        if (current == null || current.closed || world == null || !current.plugin.isEnabled()) return;
        Runnable publish = () -> {
            if (instance != current || current.closed || !current.plugin.isEnabled()) return;
            BranchGrowthWaitIndex<Job> index = current.populationWaiters.get(world.getUID());
            if (index == null) return;
            long key = ((long) chunkX << 32) ^ (chunkZ & 0xffffffffL);
            for (Job job : index.waitingForCell(key)) {
                if (current.isCurrentJob(job)) current.completedPopulationSignals.add(job);
            }
        };
        if (Bukkit.isPrimaryThread()) {
            publish.run();
        } else {
            try {
                current.plugin.getServer().getScheduler().runTask(current.plugin, publish);
            } catch (RuntimeException rejectedDuringDisable) {
                // A completion callback may race with onDisable(). The
                // notification is disposable once the drain is closing.
                if (!current.closed && current.plugin.isEnabled()) throw rejectedDuringDisable;
            }
        }
    }

    private boolean allWaitingChunksReady(World world, Set<Long> waiting) {
        for (long key : waiting) {
            int chunkX = (int) (key >> 32);
            int chunkZ = (int) key;
            if (!BranchGrowthQueuePolicy.chunkReady(
                    world.isChunkLoaded(chunkX, chunkZ),
                    ChunkPopulationFlags.isComplete(world, chunkX, chunkZ,
                            ChunkPopulationFlags.key(plugin)))) {
                return false;
            }
        }
        return true;
    }

    private boolean isCurrentJob(Job job) {
        IdentityHashMap<Object, Job> ownerJobs = jobs.get(job.owner);
        return ownerJobs != null && ownerJobs.get(job.build) == job;
    }

    private void wakeCompletedPopulationSignals() {
        int processed = 0;
        while (processed < 512) {
            Job job = completedPopulationSignals.poll();
            if (job == null) break;
            processed++;
            if (!isCurrentJob(job)) continue;
            job.retryAt = Math.min(job.retryAt, tick);
            if (job.parked) queueReady(job, true);
            else if (job.queued && !job.priorityQueued) queueReady(job, true);
        }
    }

    private void complete(Job job) {
        clearPopulationWait(job);
        removeFromQueue(job);
        IdentityHashMap<Object, Job> ownerJobs = jobs.get(job.owner);
        if (ownerJobs != null) {
            ownerJobs.remove(job.build);
            if (ownerJobs.isEmpty()) jobs.remove(job.owner);
        }
        job.parked = false;
        pendingJobs = Math.max(0, pendingJobs - 1);
    }

    private void logError(String detail, Throwable error) {
        plugin.getLogger().severe(detail + ": " + error);
        error.printStackTrace();
    }

    private void process(Job job) {
        try {
            reflect(job);
            if (!stillPending(job)) {
                complete(job);
                return;
            }
            if (tick < job.retryAt) {
                queueReady(job, false);
                return;
            }

            World world = world(job);
            if (world == null) {
                job.retryAt = tick + RETRY_TICKS;
                queueReady(job, false);
                return;
            }

            Set<Long> waiting = missing(job);
            if (!waiting.isEmpty() && !allWaitingChunksReady(world, waiting)) {
                park(job, world, waiting);
                return;
            }

            // flushBuildNow checks and records the exact source/target chunk
            // dependencies. This drain invokes it only when those dependencies
            // are already loaded and have completed the Metropolis population pass.
            flushMethod.invoke(job.owner, job.build, job.acc);
            if (!stillPending(job)) {
                complete(job);
                return;
            }

            Set<Long> afterFlush = missing(job);
            if (!afterFlush.isEmpty()) {
                if (allWaitingChunksReady(world, afterFlush)) queueReady(job, true);
                else park(job, world, afterFlush);
            } else {
                job.retryAt = tick + RETRY_TICKS;
                queueReady(job, false);
            }
        } catch (InvocationTargetException error) {
            logError("Branch growth build flush failed; retaining it for retry", error.getCause());
            job.retryAt = tick + RETRY_TICKS;
            queueReady(job, false);
        } catch (Throwable error) {
            logError("Branch growth scheduler failed; retaining build for retry", error);
            job.retryAt = tick + RETRY_TICKS;
            queueReady(job, false);
        }
    }

    private int drainQueue(ArrayDeque<Job> queue, int allowance,
                           long started, int alreadyProcessed) {
        if (allowance <= 0 || queue.isEmpty()) return 0;
        int scanLimit = Math.min(SCANS_PER_TICK, queue.size());
        int scanned = 0;
        int processed = 0;
        while (scanned < scanLimit && processed < allowance) {
            if (alreadyProcessed + processed > 0
                    && System.nanoTime() - started >= SOFT_WORK_BUDGET_NS) break;
            Job job = queue.pollFirst();
            if (job == null) break;
            scanned++;
            if (!job.queued) continue;
            job.queued = false;
            job.priorityQueued = false;
            process(job);
            processed++;
        }
        return processed;
    }

    @Override
    public void run() {
        if (closed || !plugin.isEnabled()) {
            shutdown();
            return;
        }
        tick++;
        wakeCompletedPopulationSignals();

        if (pendingJobs > 20 && tick % 400L == 0L) {
            int parked = Math.max(0, pendingJobs - priorityQueue.size() - rotation.size());
            plugin.getLogger().info("Branch growth queue: priority=" + priorityQueue.size()
                    + ", retry=" + rotation.size() + ", waitingForNaturalChunks=" + parked
                    + ", total=" + pendingJobs);
        }

        long started = System.nanoTime();
        int priorityAllowance = BranchGrowthQueuePolicy.priorityAllowance(priorityQueue.size());
        int priorityProcessed = drainQueue(priorityQueue, priorityAllowance, started, 0);
        int regularAllowance = BranchGrowthQueuePolicy.regularAllowance(
                priorityAllowance, rotation.size());
        drainQueue(rotation, regularAllowance, started, priorityProcessed);

        if (pendingJobs == 0) shutdown();
        else reportRunnableCounts();
    }

    private void shutdown() {
        if (closed) return;
        closed = true;
        if (ticker != null) {
            try {
                ticker.cancel();
            } catch (RuntimeException ignoredDuringDisable) {
                // Bukkit may already have cancelled this plugin's tasks.
            }
            ticker = null;
        }
        completedPopulationSignals.clear();
        jobs.clear();
        populationWaiters.clear();
        priorityQueue.clear();
        rotation.clear();
        pendingJobs = 0;
        for (World world : Bukkit.getWorlds()) ChunkyMemoryValve.growthRunnablePending(world, 0);
        if (instance == this) instance = null;
    }

    static final class Job {
        final Object owner;
        final Object build;
        final Object acc;
        World world;
        long retryAt;
        boolean queued;
        boolean priorityQueued;
        boolean parked;

        Job(Object owner, Object build, Object acc) {
            this.owner = owner;
            this.build = build;
            this.acc = acc;
            this.world = BranchGrowthDrain.resolveWorld(acc);
        }
    }
}
