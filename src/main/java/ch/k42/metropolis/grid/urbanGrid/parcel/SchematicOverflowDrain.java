package ch.k42.metropolis.grid.urbanGrid.parcel;

import ch.k42.metropolis.generator.PlacementWorkQueue;
import ch.k42.metropolis.generator.PopulationFailureLog;
import ch.k42.metropolis.generator.MetropolisGenerator;
import ch.k42.metropolis.grid.common.Grid;
import ch.k42.metropolis.grid.urbanGrid.UrbanGrid;
import ch.k42.metropolis.grid.urbanGrid.clipboard.Clipboard;
import ch.k42.metropolis.grid.urbanGrid.clipboard.FileClipboard;
import ch.k42.metropolis.minions.Cartesian2D;
import ch.k42.metropolis.minions.Cartesian3D;
import ch.k42.metropolis.minions.Minions;
import ch.k42.metropolis.grid.urbanGrid.provider.ChunkPopulationFlags;
import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.World;
import org.bukkit.scheduler.BukkitTask;

/**
 * Durable oversized-schematic slice ledger.
 *
 * The queue file is persistence only. Every slice is scheduled through the
 * shared PlacementWorkQueue's ACTIVE/WAITING deques; this class owns no
 * processing queue. A slice remains in the durable ledger until its paste,
 * owning-parcel acknowledgement and ledger removal have all succeeded.
 */
public final class SchematicOverflowDrain {
    private static final Map<UUID, Scope> SCOPES = new HashMap<>();
    private static volatile boolean shuttingDown;

    private SchematicOverflowDrain() { }

    public static void resume() {
        shuttingDown = false;
    }

    /** Restore pending slices after the world plan and GridProvider are initialized. */
    public static synchronized void restore(MetropolisGenerator generator) {
        if (!ready(generator)) return;
        Scope scope = SCOPES.computeIfAbsent(generator.getWorld().getUID(), ignored -> new Scope(generator));
        scope.restorePending();
    }

    public static synchronized void shutdownNow() {
        shuttingDown = true;
        for (Scope scope : SCOPES.values()) scope.shutdown();
        SCOPES.clear();
    }

    public static synchronized int register(ClipboardParcel building, MetropolisGenerator generator) {
        if (!ready(generator)) return 0;
        Clipboard clipboard = building.getClipboard();
        if (!(clipboard instanceof FileClipboard file)) return 0;

        Cartesian3D size = file.getSize();
        int actualChunksX = Math.floorDiv(size.X + 15, 16);
        int actualChunksZ = Math.floorDiv(size.Z + 15, 16);
        int declaredX = building.getChunkSizeX();
        int declaredZ = building.getChunkSizeZ();
        if (actualChunksX <= declaredX && actualChunksZ <= declaredZ) return 0;

        Scope scope = SCOPES.computeIfAbsent(generator.getWorld().getUID(), ignored -> new Scope(generator));
        scope.restorePending();
        if (!scope.diskLoaded) {
            throw new IllegalStateException("Cannot safely add schematic overflow while its durable ledger is unreadable: "
                    + scope.queueFile);
        }

        List<Job> added = new ArrayList<>();
        synchronized (scope) {
            for (int dz = 0; dz < actualChunksZ; dz++) {
                for (int dx = 0; dx < actualChunksX; dx++) {
                    if (dx < declaredX && dz < declaredZ) continue;
                    int x = building.getChunkX() + dx;
                    int z = building.getChunkZ() + dz;
                    JobKey key = new JobKey(building.getChunkX(), building.getChunkZ(), x, z);
                    if (!scope.jobs.containsKey(key)) {
                        Job job = new Job(scope, key, 0);
                        scope.jobs.put(key, job);
                        added.add(job);
                    }
                }
            }
            scope.persistQueue();
        }

        for (Job job : added) scope.submit(job);
        int outstanding = scope.countUncompleted(building.getChunkX(), building.getChunkZ());
        if (outstanding > 0) {
            Minions.i("[SCHEMATIC-OVERFLOW] %d pending slices for %s at [%d,%d] actual=%dx%d declared=%dx%d",
                    outstanding, file.getGroupId(), building.getChunkX(), building.getChunkZ(),
                    size.X, size.Z, declaredX * 16, declaredZ * 16);
        }
        return outstanding;
    }

    private static boolean ready(MetropolisGenerator generator) {
        return !shuttingDown && generator != null && generator.getPlugin() != null
                && generator.getPlugin().isEnabled() && generator.getWorld() != null;
    }

    private static Path queuePath(MetropolisGenerator generator) {
        return generator.getPlugin().getDataFolder().toPath().resolve("schematic-overflow")
                .resolve(generator.getWorld().getUID() + ".queue");
    }

    private record JobKey(int rootX, int rootZ, int x, int z) {
        String encode(int failures) {
            return rootX + "," + rootZ + "," + x + "," + z + "," + failures;
        }
    }

    private static final class Scope {
        // One tile plan can legitimately spend 45–50 seconds on the server
        // thread. Do not discard its in-flight async load after only five
        // seconds; keep a durable WAITING record and allow a 90-second window.
        // Limit concurrent forced chunk requests so overflow repair cannot
        // flood Paper's chunk workers while normal world generation is busy.
        private static final int MAX_CONCURRENT_LOADS = 2;
        private static final long CHUNK_LOAD_TIMEOUT_TICKS = 1800L;
        private static final long CHUNK_LOAD_RETRY_BACKOFF_TICKS = 100L;
        final MetropolisGenerator generator;
        final World world;
        final Path queueFile;
        /** Index of durable slice records, not a scheduler queue. */
        final Map<JobKey, Job> jobs = new HashMap<>();
        /** Chunk-load futures are deduplicated by target coordinate, not queued as work. */
        final Map<Long, CompletableFuture<Chunk>> loads = new HashMap<>();
        final Map<Long, BukkitTask> loadTimeouts = new HashMap<>();
        final List<String> malformedRecords = new ArrayList<>();
        boolean diskLoaded;
        boolean closed;
        long lastRestoreFailureLog;

        Scope(MetropolisGenerator generator) {
            this.generator = generator;
            this.world = generator.getWorld();
            this.queueFile = queuePath(generator);
        }

        synchronized int countUncompleted(int rootX, int rootZ) {
            int count = 0;
            for (Job job : jobs.values()) {
                if (job.key.rootX != rootX || job.key.rootZ != rootZ) continue;
                if (!ClipboardParcel.overflowCallbackComplete(world, job.key.x, job.key.z,
                        generator.getPlugin())) {
                    count++;
                }
            }
            return count;
        }

        synchronized void restorePending() {
            if (closed || !generator.getPlugin().isEnabled() || diskLoaded) return;
            if (Files.isRegularFile(queueFile)) {
                try (BufferedReader reader = Files.newBufferedReader(queueFile, StandardCharsets.UTF_8)) {
                    String record;
                    while ((record = reader.readLine()) != null) {
                        if (record.isBlank()) continue;
                        try {
                            String[] fields = record.split(",", -1);
                            if (fields.length != 5) throw new IllegalArgumentException("expected rootX,rootZ,chunkX,chunkZ,failures");
                            JobKey key = new JobKey(Integer.parseInt(fields[0]), Integer.parseInt(fields[1]),
                                    Integer.parseInt(fields[2]), Integer.parseInt(fields[3]));
                            int failures = Integer.parseInt(fields[4]);
                            jobs.putIfAbsent(key, new Job(this, key, failures));
                        } catch (RuntimeException malformed) {
                            malformedRecords.add(record);
                            PopulationFailureLog.recordWarning(generator.getPlugin(), world, -1, -1,
                                    "schematic overflow ledger record parsing", null, null, malformed,
                                    "malformed durable record retained for inspection: " + record);
                        }
                    }
                } catch (IOException failure) {
                    PopulationFailureLog.recordFailure(generator.getPlugin(), world, -1, -1,
                            "schematic overflow ledger restore", null, null, failure,
                            "ledger was left untouched at " + queueFile + "; slice callbacks remain unavailable");
                    Minions.w("[SCHEMATIC-OVERFLOW] Could not read durable ledger %s; details saved to population-failures.log",
                            queueFile);
                    return;
                }
            }
            diskLoaded = true;
            for (Job job : jobs.values()) submit(job);
        }

        synchronized void submit(Job job) {
            if (closed || shuttingDown || !generator.getPlugin().isEnabled()) return;
            job.handle = PlacementWorkQueue.submit(generator.getPlugin(), world, job,
                    job, true, null);
        }

        synchronized boolean requestLoad(Job job) {
            if (closed || !generator.getPlugin().isEnabled()) return false;
            long key = PlacementWorkQueue.chunkKey(job.key.x, job.key.z);
            if (loads.containsKey(key)) return true;
            if (loads.size() >= MAX_CONCURRENT_LOADS) return false;

            CompletableFuture<Chunk> future;
            try {
                future = world.getChunkAtAsync(job.key.x, job.key.z, true);
            } catch (RuntimeException failure) {
                job.fail("schematic overflow chunk request", failure);
                return false;
            }
            loads.put(key, future);
            try {
                BukkitTask timeout = Bukkit.getScheduler().runTaskLater(generator.getPlugin(), () -> {
                    synchronized (Scope.this) {
                        if (!loads.remove(key, future)) return;
                        loadTimeouts.remove(key);
                    }
                    job.fail("schematic overflow chunk load timeout",
                            new IllegalStateException("async chunk load exceeded "
                                    + CHUNK_LOAD_TIMEOUT_TICKS + " ticks"));
                    PlacementWorkQueue.retryDependency(world, job.key.x, job.key.z,
                            CHUNK_LOAD_RETRY_BACKOFF_TICKS);
                }, CHUNK_LOAD_TIMEOUT_TICKS);
                loadTimeouts.put(key, timeout);
            } catch (RuntimeException rejected) {
                loads.remove(key, future);
                job.fail("schematic overflow timeout scheduling", rejected);
                return false;
            }

            future.whenComplete((chunk, error) -> {
                try {
                    Bukkit.getScheduler().runTask(generator.getPlugin(), () -> {
                        synchronized (Scope.this) {
                            if (!loads.remove(key, future)) return;
                            BukkitTask timeout = loadTimeouts.remove(key);
                            if (timeout != null) timeout.cancel();
                        }
                        if (closed || shuttingDown || !generator.getPlugin().isEnabled()) return;
                        if (error != null || chunk == null || !world.isChunkLoaded(job.key.x, job.key.z)) {
                            job.fail("schematic overflow async chunk load",
                                    error == null ? new IllegalStateException("async load returned no loaded chunk") : error);
                            PlacementWorkQueue.retryDependency(world, job.key.x, job.key.z,
                            CHUNK_LOAD_RETRY_BACKOFF_TICKS);
                        } else {
                            PlacementWorkQueue.dependencyCompleted(world, job.key.x, job.key.z);
                        }
                    });
                } catch (RuntimeException schedulingFailure) {
                    generator.getPlugin().getLogger().warning(
                            "Could not publish schematic-overflow load result; durable record remains: " + schedulingFailure);
                }
            });
            return true;
        }

        synchronized boolean acknowledge(Job job) {
            if (!diskLoaded) return false;
            List<String> records = new ArrayList<>();
            for (Job pending : jobs.values()) {
                if (pending != job) records.add(pending.key.encode(pending.failures));
            }
            records.addAll(malformedRecords);
            try {
                persistRecords(records);
                jobs.remove(job.key);
                return true;
            } catch (IOException failure) {
                job.fail("schematic overflow ledger acknowledgement", failure);
                return false;
            }
        }

        synchronized void persistQueue() throws IllegalStateException {
            if (!diskLoaded) {
                throw new IllegalStateException("Refusing to overwrite unreadable schematic overflow ledger " + queueFile);
            }
            List<String> records = new ArrayList<>();
            for (Job job : jobs.values()) records.add(job.key.encode(job.failures));
            records.addAll(malformedRecords);
            try {
                persistRecords(records);
            } catch (IOException failure) {
                throw new IllegalStateException("Cannot persist schematic overflow ledger " + queueFile, failure);
            }
        }

        private void persistRecords(List<String> records) throws IOException {
            if (records.isEmpty()) {
                Files.deleteIfExists(queueFile);
                return;
            }
            Files.createDirectories(queueFile.getParent());
            Path temporary = queueFile.resolveSibling(queueFile.getFileName() + ".tmp");
            try {
                Files.write(temporary, records, StandardCharsets.UTF_8);
                try {
                    Files.move(temporary, queueFile, StandardCopyOption.ATOMIC_MOVE,
                            StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException unsupported) {
                    Files.move(temporary, queueFile, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(temporary);
            }
        }

        synchronized void shutdown() {
            if (closed) return;
            closed = true;
            for (BukkitTask timeout : loadTimeouts.values()) {
                try { timeout.cancel(); } catch (RuntimeException ignored) { }
            }
            loadTimeouts.clear();
            for (Job job : jobs.values()) job.release();
            loads.clear();
        }
    }

    private static final class Job implements PlacementWorkQueue.Work {
        private record ResolvedOwner(ClipboardParcel building, FileClipboard file) { }

        final Scope scope;
        final JobKey key;
        int failures;
        boolean hasTicket;
        Chunk pinnedChunk;
        boolean placed;
        PlacementWorkQueue.Handle handle;

        Job(Scope scope, JobKey key, int failures) {
            this.scope = scope;
            this.key = key;
            this.failures = Math.max(0, failures);
        }

        /**
         * Resolve the owner from deterministic tile coordinates for this drain
         * only. Never cache ClipboardParcel or UrbanGrid in a static queue job:
         * the bounded GridProvider LRU must be able to release an old tile.
         */
        private ResolvedOwner resolveOwner() {
            if (scope.generator.getGridProvider() == null) return null;
            Grid grid = scope.generator.getGridProvider().getGrid(key.rootX, key.rootZ);
            if (!(grid instanceof UrbanGrid urban)) return null;
            Parcel parcel = urban.getParcel(key.rootX, key.rootZ);
            if (!(parcel instanceof ClipboardParcel owner)
                    || !(owner.getClipboard() instanceof FileClipboard source)) return null;
            owner.reconcileOutstandingOverflow(
                    scope.countUncompleted(key.rootX, key.rootZ), scope.generator);
            return new ResolvedOwner(owner, source);
        }

        @Override
        public PlacementWorkQueue.Result drain() {
            if (scope.closed || shuttingDown || !scope.generator.getPlugin().isEnabled()) {
                return PlacementWorkQueue.Result.retryAfter(100L);
            }
            ResolvedOwner resolved = resolveOwner();
            if (resolved == null) return PlacementWorkQueue.Result.retryAfter(100L);

            if (!placed) {
                World world = scope.world;
                long targetKey = PlacementWorkQueue.chunkKey(key.x, key.z);
                if (!world.isChunkLoaded(key.x, key.z)) {
                    if (scope.requestLoad(this)) {
                        return PlacementWorkQueue.Result.waitingFor(Set.of(targetKey));
                    }
                    return PlacementWorkQueue.Result.retryAfter(20L);
                }
                if (!ChunkPopulationFlags.isComplete(world, key.x, key.z,
                        ChunkPopulationFlags.key(scope.generator.getPlugin()))) {
                    return PlacementWorkQueue.Result.waitingFor(Set.of(targetKey));
                }

                try {
                    Chunk chunk = world.getChunkAt(key.x, key.z);
                    if (!hasTicket) {
                        hasTicket = chunk.addPluginChunkTicket(scope.generator.getPlugin());
                        if (hasTicket) pinnedChunk = chunk;
                    }
                    if (ClipboardParcel.overflowCallbackComplete(world, key.x, key.z,
                            scope.generator.getPlugin())) {
                        // The callback marker survived but ledger acknowledgement did not.
                        placed = true;
                    } else {
                        resolved.file().pasteChunk(scope.generator, new Cartesian2D(key.rootX, key.rootZ),
                                resolved.building().effectiveBuildHeight(), key.x, key.z);
                        resolved.building().overflowCompleted(key.x, key.z, scope.generator);
                        placed = true;
                    }
                } catch (Throwable failure) {
                    fail("schematic overflow slice placement", failure);
                    return PlacementWorkQueue.Result.retryAfter(Math.min(200L, 10L + 10L * failures));
                } finally {
                    release();
                }
            }

            if (scope.acknowledge(this)) {
                return PlacementWorkQueue.Result.complete();
            }
            return PlacementWorkQueue.Result.retryAfter(100L);
        }

        void fail(String stage, Throwable problem) {
            ++failures;
            PopulationFailureLog.recordFailure(scope.generator.getPlugin(), scope.world,
                    key.x, key.z, stage, null, null, problem,
                    "durable slice for owner [" + key.rootX + "," + key.rootZ
                            + "] remains in the shared WAITING queue; failed attempts=" + failures);
            if (failures == 1 || failures % 20 == 0) {
                Minions.w("[SCHEMATIC-OVERFLOW] Slice [%d,%d] for root [%d,%d] remains queued after %d failed attempt(s); details saved to population-failures.log",
                        key.x, key.z, key.rootX, key.rootZ, failures);
            }
        }

        void release() {
            if (!hasTicket) return;
            hasTicket = false;
            Chunk pinned = pinnedChunk;
            pinnedChunk = null;
            if (pinned != null) {
                try {
                    pinned.removePluginChunkTicket(scope.generator.getPlugin());
                } catch (RuntimeException failure) {
                    Minions.w("[SCHEMATIC-OVERFLOW] Failed to release ticket for [%d,%d]: %s",
                            key.x, key.z, failure.toString());
                }
            }
        }
    }
}
