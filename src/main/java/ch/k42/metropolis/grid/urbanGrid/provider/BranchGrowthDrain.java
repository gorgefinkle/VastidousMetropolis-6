package ch.k42.metropolis.grid.urbanGrid.provider;

import ch.k42.metropolis.generator.PlacementWorkQueue;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.bukkit.World;

/**
 * Branch-growth adapter for the shared two-queue placement scheduler.
 *
 * This class owns no queue. Every branch build is represented by a handle in
 * PlacementWorkQueue, alongside deferred metadata restores and overflow
 * schematic slices. An incomplete branch build remains WAITING; it is removed
 * only after its owning DecayProviderNormal removes the pending build after
 * all intended paint/vine placement has completed.
 */
public final class BranchGrowthDrain {
    private BranchGrowthDrain() { }

    public static void shutdownNow() {
        PlacementWorkQueue.shutdownNow(null);
    }

    public static void enqueue(Object owner, Object build, Object acc) {
        submit(owner, build, acc, true);
    }

    public static void enqueueWaiting(Object owner, Object build, Object acc) {
        PlacementWorkQueue.Handle handle = submit(owner, build, acc, false);
        if (handle != null) PlacementWorkQueue.waitFor(handle, Set.of(), Long.MAX_VALUE);
    }

    public static void wake(Object owner, Object build) {
        if (!(owner instanceof DecayProviderNormal normal) || build == null) return;
        PlacementWorkQueue.wake(build, normal.worldForQueue());
    }

    private static PlacementWorkQueue.Handle submit(Object owner, Object build, Object acc, boolean active) {
        if (!(owner instanceof DecayProviderNormal normal) || build == null || acc == null) return null;
        World world = normal.worldForQueue();
        if (world == null) return null;
        return PlacementWorkQueue.submit(normal.pluginForQueue(), world, build,
                new BranchWork(owner, build, acc), active, normal::reportQueueState);
    }

    /** Called by ChunkPopulationFlags when a chunk's complete population becomes durable. */
    public static void notifyChunkPopulationComplete(World world, int chunkX, int chunkZ) {
        PlacementWorkQueue.dependencyCompleted(world, chunkX, chunkZ);
    }

    private static final class BranchWork implements PlacementWorkQueue.Work {
        private final Object owner;
        private final Object build;
        private final Object pending;
        private Method flushMethod;
        private Field pendingField;
        private Field waitingField;
        private Field worldField;
        private Field growthReadyField;
        private Field cutoutsReadyField;
        private World world;

        BranchWork(Object owner, Object build, Object pending) {
            this.owner = owner;
            this.build = build;
            this.pending = pending;
        }

        private void reflect() throws ReflectiveOperationException {
            if (flushMethod != null) return;
            ClassLoader loader = owner.getClass().getClassLoader();
            Class<?> parcelClass = Class.forName(
                    "ch.k42.metropolis.grid.urbanGrid.parcel.Parcel", false, loader);
            Class<?> accumulatorClass = pending.getClass();
            flushMethod = owner.getClass().getDeclaredMethod(
                    "flushBuildNow", parcelClass, accumulatorClass);
            flushMethod.setAccessible(true);
            pendingField = owner.getClass().getDeclaredField("pendingBuilds");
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

        @SuppressWarnings("unchecked")
        private boolean stillPending() throws ReflectiveOperationException {
            Map<Object, Object> builds = (Map<Object, Object>) pendingField.get(owner);
            return builds.get(build) == pending;
        }

        @SuppressWarnings("unchecked")
        private Set<Long> dependencies() throws ReflectiveOperationException {
            return new HashSet<>((Set<Long>) waitingField.get(pending));
        }

        @Override
        public PlacementWorkQueue.Result drain() throws Exception {
            try {
                reflect();
                if (!stillPending()) return PlacementWorkQueue.Result.complete();

                world = (World) worldField.get(pending);
                boolean growthReady = Boolean.TRUE.equals(growthReadyField.get(pending));
                boolean cutoutsReady = Boolean.TRUE.equals(cutoutsReadyField.get(pending));
                if (!growthReady || !cutoutsReady || world == null) {
                    // Cutout completion is event-driven through onCutoutsCompleted().
                    // Do not cycle a blocked branch through ACTIVE once per second.
                    return PlacementWorkQueue.Result.waitForSignal();
                }

                Set<Long> waiting = dependencies();
                if (!waiting.isEmpty()) {
                    Set<Long> incomplete = incompleteChunks(waiting);
                    if (!incomplete.isEmpty()) return PlacementWorkQueue.Result.waitingFor(incomplete);
                }

                flushMethod.invoke(owner, build, pending);
                if (!stillPending()) return PlacementWorkQueue.Result.complete();

                waiting = dependencies();
                if (!waiting.isEmpty()) {
                    Set<Long> incomplete = incompleteChunks(waiting);
                    if (!incomplete.isEmpty()) return PlacementWorkQueue.Result.waitingFor(incomplete);
                }

                // A retained job with no explicit chunk dependency is still
                // owned by this queue. Recheck its source/cutout readiness later.
                return PlacementWorkQueue.Result.retryAfter(20L);
            } catch (InvocationTargetException error) {
                Throwable cause = error.getCause();
                if (cause instanceof Exception exception) throw exception;
                if (cause instanceof Error fatal) throw fatal;
                throw new IllegalStateException(cause);
            }
        }

        private Set<Long> incompleteChunks(Set<Long> candidates) {
            Set<Long> incomplete = new HashSet<>();
            for (long key : candidates) {
                int chunkX = (int) (key >> 32);
                int chunkZ = (int) key;
                if (!world.isChunkLoaded(chunkX, chunkZ)
                        || !ChunkPopulationFlags.isComplete(world, chunkX, chunkZ,
                                ChunkPopulationFlags.key(((DecayProviderNormal) owner).pluginForQueue()))) {
                    incomplete.add(key);
                }
            }
            return incomplete;
        }
    }
}
