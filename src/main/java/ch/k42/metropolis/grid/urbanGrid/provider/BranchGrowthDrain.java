package ch.k42.metropolis.grid.urbanGrid.provider;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

/**
 * Two-state branch-growth scheduler.
 *
 * Every pending build is in exactly one queue:
 *  - ACTIVE: its known prerequisites are satisfied and the bounded drain may run it.
 *  - WAITING: it has an unfulfilled chunk/cutout/retry dependency.
 *
 * Chunk completion and cutout completion move the same Job back to ACTIVE.
 * Jobs are removed only after the owning provider confirms completion.
 */
public final class BranchGrowthDrain implements Runnable {
    private static final int BUILDS_PER_TICK = BranchGrowthQueuePolicy.BUILDS_PER_TICK;
    private static final int SCANS_PER_TICK = 256;
    private static final int WAITING_RECHECKS_PER_TICK = 256;
    private static final long SOFT_WORK_BUDGET_NS = 12_000_000L;
    private static final long RETRY_TICKS = 20L;
    private static BranchGrowthDrain instance;

    private enum QueueState { ACTIVE, WAITING, COMPLETE }

    private final Plugin plugin;
    private BukkitTask ticker;
    private volatile boolean closed;
    private long tick;

    /** Exactly one active queue; FIFO rotation prevents fresh work starving retries. */
    private final ArrayDeque<Job> activeQueue = new ArrayDeque<>();
    /** Exactly one waiting queue; dependency index is only a wake-up index, not another queue. */
    private final ArrayDeque<Job> waitingQueue = new ArrayDeque<>();
    private final IdentityHashMap<Object, IdentityHashMap<Object, Job>> jobs = new IdentityHashMap<>();
    private final Map<UUID, BranchGrowthWaitIndex<Job>> populationWaiters = new HashMap<>();
    private int pendingJobs;

    private Method flushMethod;
    private Field pendingField;
    private Field waitingField;
    private Field worldField;
    private Field growthReadyField;
    private Field cutoutsReadyField;

    private BranchGrowthDrain(Plugin plugin) { this.plugin = plugin; }

    public static void shutdownNow() {
        BranchGrowthDrain current = instance;
        if (current != null) current.shutdown();
    }

    public static void enqueue(Object owner, Object build, Object acc) {
        BranchGrowthDrain current = getOrCreate();
        if (current == null || owner == null || build == null || acc == null) return;
        Job job = current.findOrCreate(owner, build, acc);
        current.moveToActive(job);
        current.ensureTicker();
    }

    /** Retain a build before it is drainable (for example, while its source or cutouts are pending). */
    public static void enqueueWaiting(Object owner, Object build, Object acc) {
        BranchGrowthDrain current = getOrCreate();
        if (current == null || owner == null || build == null || acc == null) return;
        Job job = current.findOrCreate(owner, build, acc);
        if (job.state != QueueState.ACTIVE) current.moveToWaiting(job, current.tick + RETRY_TICKS,
                job.world, Set.of());
        current.ensureTicker();
    }

    /** Explicit prerequisite completion (such as reciprocal cutout completion). */
    public static void wake(Object owner, Object build) {
        BranchGrowthDrain current = instance;
        if (current == null || current.closed || owner == null || build == null) return;
        IdentityHashMap<Object, Job> ownerJobs = current.jobs.get(owner);
        Job job = ownerJobs == null ? null : ownerJobs.get(build);
        if (job != null) current.moveToActive(job);
    }

    /** Current ACTIVE count for one provider; used by the Chunky queue accounting. */
    public static int activeCount(Object owner) {
        BranchGrowthDrain current = instance;
        return current == null ? 0 : current.countFor(current.activeQueue, owner);
    }

    /** Current WAITING count for one provider; retained but does not hold Chunky. */
    public static int waitingCount(Object owner) {
        BranchGrowthDrain current = instance;
        return current == null ? 0 : current.countFor(current.waitingQueue, owner);
    }

    private static BranchGrowthDrain getOrCreate() {
        BranchGrowthDrain current = instance;
        if (current != null && (current.closed || !current.plugin.isEnabled())) {
            current.shutdown();
            current = null;
        }
        if (current == null) {
            Plugin plugin = Bukkit.getPluginManager().getPlugin("Metropolis");
            if (plugin == null || !plugin.isEnabled()) return null;
            current = new BranchGrowthDrain(plugin);
            instance = current;
        }
        return current;
    }

    private Job findOrCreate(Object owner, Object build, Object acc) {
        IdentityHashMap<Object, Job> ownerJobs =
                jobs.computeIfAbsent(owner, ignored -> new IdentityHashMap<>());
        Job existing = ownerJobs.get(build);
        if (existing != null) {
            existing.retryAt = Math.min(existing.retryAt, tick);
            return existing;
        }
        Job job = new Job(owner, build, acc);
        ownerJobs.put(build, job);
        pendingJobs++;
        try {
            reflect(job);
            job.world = (World) worldField.get(job.acc);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // The job remains retained in WAITING; process() will retry reflection.
        }
        return job;
    }

    private void ensureTicker() {
        if (ticker != null || closed || !plugin.isEnabled()) return;
        try {
            ticker = Bukkit.getScheduler().runTaskTimer(plugin, this, 1L, 1L);
        } catch (RuntimeException rejectedDuringDisable) {
            if (closed || !plugin.isEnabled()) {
                shutdown();
                return;
            }
            throw rejectedDuringDisable;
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
        growthReadyField = accumulatorClass.getDeclaredField("growthReady");
        growthReadyField.setAccessible(true);
        cutoutsReadyField = accumulatorClass.getDeclaredField("cutoutsReady");
        cutoutsReadyField.setAccessible(true);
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

    private boolean prerequisitesReady(Job job) throws ReflectiveOperationException {
        return Boolean.TRUE.equals(growthReadyField.get(job.acc))
                && Boolean.TRUE.equals(cutoutsReadyField.get(job.acc));
    }

    private int countFor(ArrayDeque<Job> queue, Object owner) {
        int count = 0;
        for (Job job : queue) if (job.owner == owner && job.state != QueueState.COMPLETE) count++;
        return count;
    }

    private void reportOwner(Object owner) {
        if (owner instanceof DecayProviderNormal normal) normal.reportQueueState();
    }

    private void moveToActive(Job job) {
        if (closed || !isCurrentJob(job) || job.state == QueueState.COMPLETE) return;
        if (job.state == QueueState.ACTIVE) return;
        if (job.state == QueueState.WAITING) {
            waitingQueue.remove(job);
            clearPopulationWait(job);
        }
        job.state = QueueState.ACTIVE;
        job.retryAt = 0L;
        job.waitingChunks.clear();
        activeQueue.addLast(job);
        reportOwner(job.owner);
    }

    private void moveToWaiting(Job job, long retryAt, World world, Set<Long> dependencies) {
        if (closed || !isCurrentJob(job) || job.state == QueueState.COMPLETE) return;
        if (job.state == QueueState.ACTIVE) activeQueue.remove(job);
        else if (job.state == QueueState.WAITING) waitingQueue.remove(job);
        clearPopulationWait(job);
        job.state = QueueState.WAITING;
        job.retryAt = retryAt;
        job.waitingChunks.clear();
        if (dependencies != null) job.waitingChunks.addAll(dependencies);
        waitingQueue.addLast(job);
        if (world != null && !job.waitingChunks.isEmpty()) {
            populationWaiters.computeIfAbsent(world.getUID(),
                    ignored -> new BranchGrowthWaitIndex<>()).register(job, job.waitingChunks);
        }
        reportOwner(job.owner);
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
     * A completed chunk wakes only builds that registered that exact dependency.
     * Off-thread notifications are marshalled to the main thread; the waiting
     * job remains present until that transition actually happens.
     */
    public static void notifyChunkPopulationComplete(World world, int chunkX, int chunkZ) {
        BranchGrowthDrain current = instance;
        if (current == null || current.closed || world == null || !current.plugin.isEnabled()) return;
        Runnable publish = () -> {
            if (instance != current || current.closed || !current.plugin.isEnabled()) return;
            current.wakeCompletedChunk(world, chunkX, chunkZ);
        };
        if (Bukkit.isPrimaryThread()) {
            publish.run();
        } else {
            try {
                current.plugin.getServer().getScheduler().runTask(current.plugin, publish);
            } catch (RuntimeException rejectedDuringDisable) {
                if (!current.closed && current.plugin.isEnabled()) throw rejectedDuringDisable;
            }
        }
    }

    private void wakeCompletedChunk(World world, int chunkX, int chunkZ) {
        BranchGrowthWaitIndex<Job> index = populationWaiters.get(world.getUID());
        if (index == null) return;
        long key = ((long) chunkX << 32) ^ (chunkZ & 0xffffffffL);
        for (Job job : index.waitingForCell(key)) {
            if (job.state != QueueState.WAITING || !isCurrentJob(job)) continue;
            try {
                if (allWaitingChunksReady(world, job.waitingChunks)) moveToActive(job);
            } catch (RuntimeException | LinkageError error) {
                // Leave it in WAITING; the bounded fallback scan retries.
            }
        }
    }

    private boolean allWaitingChunksReady(World world, Set<Long> waiting) {
        if (waiting == null || waiting.isEmpty()) return true;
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

    private void promoteWaiting() {
        int scans = Math.min(waitingQueue.size(), WAITING_RECHECKS_PER_TICK);
        for (int i = 0; i < scans; i++) {
            Job job = waitingQueue.pollFirst();
            if (job == null) break;
            if (job.state != QueueState.WAITING || !isCurrentJob(job)) continue;
            boolean due = job.retryAt > 0L && tick >= job.retryAt;
            boolean dependenciesReady = false;
            if (!due && !job.waitingChunks.isEmpty()) {
                try {
                    World world = world(job);
                    dependenciesReady = world != null && allWaitingChunksReady(world, job.waitingChunks);
                } catch (ReflectiveOperationException | RuntimeException ignored) {
                    // Recheck after the next bounded waiting-queue rotation.
                }
            }
            if (due || dependenciesReady) {
                moveToActive(job);
            } else {
                waitingQueue.addLast(job);
            }
        }
    }

    private void complete(Job job) {
        if (job.state == QueueState.ACTIVE) activeQueue.remove(job);
        else if (job.state == QueueState.WAITING) waitingQueue.remove(job);
        clearPopulationWait(job);
        IdentityHashMap<Object, Job> ownerJobs = jobs.get(job.owner);
        if (ownerJobs != null) {
            ownerJobs.remove(job.build);
            if (ownerJobs.isEmpty()) jobs.remove(job.owner);
        }
        job.state = QueueState.COMPLETE;
        job.waitingChunks.clear();
        pendingJobs = Math.max(0, pendingJobs - 1);
        reportOwner(job.owner);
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

            World world = world(job);
            if (!prerequisitesReady(job)) {
                moveToWaiting(job, tick + RETRY_TICKS, world, Set.of());
                return;
            }
            if (world == null) {
                moveToWaiting(job, tick + RETRY_TICKS, null, Set.of());
                return;
            }

            Set<Long> waiting = missing(job);
            if (!waiting.isEmpty() && !allWaitingChunksReady(world, waiting)) {
                moveToWaiting(job, Long.MAX_VALUE, world, waiting);
                return;
            }

            flushMethod.invoke(job.owner, job.build, job.acc);
            if (!stillPending(job)) {
                complete(job);
                return;
            }

            Set<Long> afterFlush = missing(job);
            if (!afterFlush.isEmpty() && !allWaitingChunksReady(world, afterFlush)) {
                moveToWaiting(job, Long.MAX_VALUE, world, afterFlush);
            } else {
                // A still-pending build is not completed work. Retain it in
                // WAITING and retry only after a short bounded cooldown.
                moveToWaiting(job, tick + RETRY_TICKS, world, Set.of());
            }
        } catch (InvocationTargetException error) {
            logError("Branch growth build flush failed; retaining it in WAITING for retry", error.getCause());
            moveToWaiting(job, tick + RETRY_TICKS, job.world, Set.of());
        } catch (Throwable error) {
            logError("Branch growth scheduler failed; retaining build in WAITING for retry", error);
            moveToWaiting(job, tick + RETRY_TICKS, job.world, Set.of());
        }
    }

    @Override
    public void run() {
        if (closed || !plugin.isEnabled()) {
            shutdown();
            return;
        }
        tick++;
        promoteWaiting();

        if (pendingJobs > 20 && tick % 400L == 0L) {
            plugin.getLogger().info("Branch growth queues: active=" + activeQueue.size()
                    + ", waiting=" + waitingQueue.size() + ", total=" + pendingJobs);
        }

        long started = System.nanoTime();
        int processed = 0;
        int scans = Math.min(SCANS_PER_TICK, activeQueue.size());
        while (scans-- > 0 && processed < BUILDS_PER_TICK) {
            if (processed > 0 && System.nanoTime() - started >= SOFT_WORK_BUDGET_NS) break;
            Job job = activeQueue.pollFirst();
            if (job == null) break;
            if (job.state != QueueState.ACTIVE || !isCurrentJob(job)) continue;
            process(job);
            processed++;
        }

        if (pendingJobs == 0) shutdown();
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
        if (instance == this) {
            instance = null;
            // On a normal empty-queue shutdown these are already empty. During
            // plugin disable the provider/world itself is also going away.
            // Do not clear retained Job state before the owning provider shuts down.
        }
    }

    static final class Job {
        final Object owner;
        final Object build;
        final Object acc;
        World world;
        long retryAt;
        QueueState state = QueueState.WAITING;
        final Set<Long> waitingChunks = new HashSet<>();

        Job(Object owner, Object build, Object acc) {
            this.owner = owner;
            this.build = build;
            this.acc = acc;
        }
    }
}
