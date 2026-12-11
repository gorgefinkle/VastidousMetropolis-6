package ch.k42.metropolis.grid.urbanGrid.parcel;

import ch.k42.metropolis.generator.MetropolisGenerator;
import ch.k42.metropolis.generator.PopulationFailureLog;
import ch.k42.metropolis.grid.common.Grid;
import ch.k42.metropolis.grid.urbanGrid.UrbanGrid;
import ch.k42.metropolis.grid.urbanGrid.clipboard.Clipboard;
import ch.k42.metropolis.grid.urbanGrid.clipboard.FileClipboard;
import ch.k42.metropolis.minions.Cartesian2D;
import ch.k42.metropolis.minions.Cartesian3D;
import ch.k42.metropolis.minions.Minions;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.World;

/** Durable world-scoped queue for schematic slices extending beyond a parcel's declared footprint. */
public final class SchematicOverflowDrain {
    private static final Map<UUID, Scope> SCOPES = new HashMap<>();
    private static volatile boolean shuttingDown;

    private SchematicOverflowDrain() { }

    public static void resume() {
        shuttingDown = false;
    }

    /** Restore pending slices after the world plan and GridProvider have been initialized. */
    public static synchronized void restore(MetropolisGenerator generator) {
        if (shuttingDown || generator == null || generator.getPlugin() == null
                || !generator.getPlugin().isEnabled() || generator.getWorld() == null) return;
        Path file = queuePath(generator);
        if (!Files.isRegularFile(file)) return;
        Scope scope = SCOPES.computeIfAbsent(generator.getWorld().getUID(), ignored -> new Scope(generator));
        scope.restorePending();
        scope.schedule(1L);
    }

    public static synchronized void shutdownNow() {
        shuttingDown = true;
        for (Scope scope : SCOPES.values()) scope.shutdown();
        SCOPES.clear();
    }

    public static synchronized int register(ClipboardParcel building, MetropolisGenerator generator) {
        if (shuttingDown || generator == null || generator.getPlugin() == null
                || !generator.getPlugin().isEnabled()) return 0;
        Clipboard clipboard = building.getClipboard();
        if (!(clipboard instanceof FileClipboard file)) return 0;
        Cartesian3D size = file.getSize();
        int actualChunksX = Math.floorDiv(size.X + 15, 16);
        int actualChunksZ = Math.floorDiv(size.Z + 15, 16);
        int declaredX = building.getChunkSizeX();
        int declaredZ = building.getChunkSizeZ();
        if (actualChunksX <= declaredX && actualChunksZ <= declaredZ) return 0;
        World world = generator.getWorld();
        if (world == null) throw new IllegalStateException("Cannot schedule schematic overflow before world init");

        Scope scope = SCOPES.computeIfAbsent(world.getUID(), ignored -> new Scope(generator));
        scope.restorePending();
        if (!scope.diskLoaded) {
            throw new IllegalStateException("Cannot safely add schematic overflow while its existing durable queue is unreadable: "
                    + scope.queueFile);
        }
        for (int dz = 0; dz < actualChunksZ; dz++) {
            for (int dx = 0; dx < actualChunksX; dx++) {
                if (dx < declaredX && dz < declaredZ) continue;
                int x = building.getChunkX() + dx;
                int z = building.getChunkZ() + dz;
                if (!scope.contains(building.getChunkX(), building.getChunkZ(), x, z)) {
                    scope.jobs.addLast(new Job(building, file, building.getChunkX(), building.getChunkZ(), x, z));
                }
            }
        }
        // Always retry the write: a previous attempt may have added the jobs
        // in memory before its durable journal write failed.
        scope.persistQueue();
        int outstanding = scope.count(building.getChunkX(), building.getChunkZ());
        if (outstanding > 0) {
            Minions.i("[SCHEMATIC-OVERFLOW] %d pending slices for %s at [%d,%d] actual=%dx%d declared=%dx%d",
                    outstanding, file.getGroupId(), building.getChunkX(), building.getChunkZ(),
                    size.X, size.Z, declaredX * 16, declaredZ * 16);
            scope.schedule(1L);
        }
        return outstanding;
    }

    private static Path queuePath(MetropolisGenerator generator) {
        return generator.getPlugin().getDataFolder().toPath().resolve("schematic-overflow")
                .resolve(generator.getWorld().getUID() + ".queue");
    }

    private static final class Scope {
        final MetropolisGenerator generator;
        final ArrayDeque<Job> jobs = new ArrayDeque<>();
        final List<String> unresolved = new ArrayList<>();
        final Path queueFile;
        volatile boolean scheduled;
        volatile boolean loading;
        volatile boolean closed;
        boolean diskLoaded;

        Scope(MetropolisGenerator generator) {
            this.generator = generator;
            this.queueFile = queuePath(generator);
        }

        boolean contains(int rootX, int rootZ, int x, int z) {
            return this.jobs.stream().anyMatch(job ->
                    job.rootX == rootX && job.rootZ == rootZ && job.x == x && job.z == z);
        }

        int count(int rootX, int rootZ) {
            int count = 0;
            for (Job job : this.jobs) if (job.rootX == rootX && job.rootZ == rootZ) count++;
            return count;
        }

        void restorePending() {
            if (closed || shuttingDown) return;
            if (!diskLoaded) {
                diskLoaded = true;
                try {
                    if (Files.isRegularFile(queueFile)) {
                        unresolved.addAll(Files.readAllLines(queueFile, StandardCharsets.UTF_8));
                    }
                } catch (IOException failure) {
                    diskLoaded = false;
                    PopulationFailureLog.recordFailure(generator.getPlugin(), generator.getWorld(),
                            -1, -1, "schematic overflow queue restore", null, null, failure,
                            "queue was left untouched at " + queueFile + "; slice callbacks remain unavailable");
                    Minions.w("[SCHEMATIC-OVERFLOW] Could not read durable queue %s; details saved to population-failures.log",
                            queueFile);
                    return;
                }
            }
            if (unresolved.isEmpty()) return;
            List<String> remaining = new ArrayList<>();
            for (String record : unresolved) {
                try {
                    String[] fields = record.split(",", -1);
                    if (fields.length != 5) throw new IllegalArgumentException("expected rootX,rootZ,chunkX,chunkZ,failures");
                    int rootX = Integer.parseInt(fields[0]);
                    int rootZ = Integer.parseInt(fields[1]);
                    int x = Integer.parseInt(fields[2]);
                    int z = Integer.parseInt(fields[3]);
                    int failures = Integer.parseInt(fields[4]);
                    Job job = resolve(rootX, rootZ, x, z, failures);
                    if (job == null) {
                        remaining.add(record);
                        PopulationFailureLog.recordFailure(generator.getPlugin(), generator.getWorld(),
                                x, z, "schematic overflow owner resolution", null, null,
                                new IllegalStateException("No current UrbanGrid ClipboardParcel/FileClipboard "
                                        + "could be resolved for root [" + rootX + "," + rootZ + "]"),
                                "durable record retained for later owner-resolution retry; root=["
                                        + rootX + "," + rootZ + "]");
                    } else if (!contains(rootX, rootZ, x, z)) {
                        job.building.registerRestoredOverflow();
                        jobs.addLast(job);
                    }
                } catch (Throwable failure) {
                    remaining.add(record);
                    PopulationFailureLog.recordWarning(generator.getPlugin(), generator.getWorld(),
                            -1, -1, "schematic overflow queue record parsing", null, null, failure,
                            "malformed queue record retained for manual inspection: " + record);
                    Minions.w("[SCHEMATIC-OVERFLOW] Cannot restore a queue record; details saved to population-failures.log");
                }
            }
            unresolved.clear();
            unresolved.addAll(remaining);
            persistQueueQuietly();
            if (!unresolved.isEmpty()) {
                Minions.w("[SCHEMATIC-OVERFLOW] %d record(s) await their owning parcel; resolution will retry.",
                        unresolved.size());
            }
        }

        Job resolve(int rootX, int rootZ, int x, int z, int failures) {
            if (generator.getGridProvider() == null) return null;
            Grid grid = generator.getGridProvider().getGrid(rootX, rootZ);
            if (!(grid instanceof UrbanGrid urban)) return null;
            Parcel parcel = urban.getParcel(rootX, rootZ);
            if (!(parcel instanceof ClipboardParcel building)) return null;
            if (!(building.getClipboard() instanceof FileClipboard file)) return null;
            return new Job(building, file, rootX, rootZ, x, z, failures);
        }

        void schedule(long delayTicks) {
            if (closed || shuttingDown || scheduled || loading
                    || (jobs.isEmpty() && unresolved.isEmpty() && diskLoaded)) return;
            if (!generator.getPlugin().isEnabled()) {
                shutdown();
                return;
            }
            scheduled = true;
            try {
                Bukkit.getScheduler().runTaskLater(generator.getPlugin(), () -> {
                    scheduled = false;
                    if (!closed && !shuttingDown && generator.getPlugin().isEnabled()) pump();
                }, delayTicks);
            } catch (RuntimeException rejectedDuringDisable) {
                scheduled = false;
                if (closed || shuttingDown || !generator.getPlugin().isEnabled()) {
                    shutdown();
                    return;
                }
                throw rejectedDuringDisable;
            }
        }

        void pump() {
            if (closed || shuttingDown || loading || !generator.getPlugin().isEnabled()) return;
            if (jobs.isEmpty()) {
                restorePending();
                if (jobs.isEmpty()) {
                    if (!unresolved.isEmpty() || !diskLoaded) schedule(100L);
                    return;
                }
            }
            World world = generator.getWorld();
            if (world == null) {
                schedule(100L);
                return;
            }
            Job job = jobs.peekFirst();
            if (!world.isChunkLoaded(job.x, job.z)) {
                loading = true;
                CompletableFuture<Chunk> loaded;
                try {
                    loaded = world.getChunkAtAsync(job.x, job.z, true);
                } catch (RuntimeException failure) {
                    loading = false;
                    fail(job, failure);
                    return;
                }
                loaded.whenComplete((chunk, problem) -> {
                    if (closed || shuttingDown || !generator.getPlugin().isEnabled()) return;
                    try {
                        Bukkit.getScheduler().runTask(generator.getPlugin(), () -> {
                            if (closed || shuttingDown || !generator.getPlugin().isEnabled()) {
                                loading = false;
                                return;
                            }
                            loading = false;
                            if (problem != null) {
                                fail(job, problem);
                            } else {
                                try {
                                    job.hasTicket = chunk.addPluginChunkTicket(generator.getPlugin());
                                    job.pinnedChunk = chunk;
                                    schedule(1L);
                                } catch (RuntimeException failure) {
                                    fail(job, failure);
                                }
                            }
                        });
                    } catch (RuntimeException rejectedDuringDisable) {
                        if (!closed && !shuttingDown && generator.getPlugin().isEnabled()) throw rejectedDuringDisable;
                    }
                });
                return;
            }
            try {
                job.file.pasteChunk(generator, new Cartesian2D(job.rootX, job.rootZ),
                        job.building.effectiveBuildHeight(), job.x, job.z);
                job.building.overflowCompleted(job.x, job.z, generator);
                jobs.removeFirst();
                persistQueueQuietly();
            } catch (Throwable failure) {
                fail(job, failure);
                return;
            } finally {
                release(job);
            }
            schedule(1L);
        }

        void shutdown() {
            if (closed) return;
            closed = true;
            scheduled = false;
            loading = false;
            persistQueueQuietly();
            for (Job job : jobs) release(job);
            jobs.clear();
        }

        void persistQueue() {
            if (!diskLoaded) throw new IllegalStateException(
                    "Refusing to overwrite unreadable schematic overflow queue " + queueFile);
            List<String> records = new ArrayList<>();
            for (Job job : jobs) {
                records.add(job.rootX + "," + job.rootZ + "," + job.x + "," + job.z + "," + job.failures);
            }
            records.addAll(unresolved);
            try {
                if (records.isEmpty()) {
                    Files.deleteIfExists(queueFile);
                    return;
                }
                Files.createDirectories(queueFile.getParent());
                Path temporary = queueFile.resolveSibling(queueFile.getFileName() + ".tmp");
                Files.write(temporary, records, StandardCharsets.UTF_8);
                try {
                    Files.move(temporary, queueFile, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException unsupported) {
                    Files.move(temporary, queueFile, StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (IOException failure) {
                throw new IllegalStateException("Cannot persist schematic overflow queue " + queueFile, failure);
            }
        }

        void persistQueueQuietly() {
            if (!diskLoaded) {
                Minions.w("[SCHEMATIC-OVERFLOW] Leaving unreadable queue untouched at %s; it was not safe to rewrite.",
                        queueFile);
                return;
            }
            try {
                persistQueue();
            } catch (RuntimeException failure) {
                PopulationFailureLog.recordFailure(generator.getPlugin(), generator.getWorld(),
                        -1, -1, "schematic overflow queue persistence", null, null, failure,
                        "durable queue may not reflect the in-memory retry state; queue=" + queueFile);
                Minions.w("[SCHEMATIC-OVERFLOW] Durable queue write failed for %s; details saved to population-failures.log",
                        queueFile);
            }
        }

        void release(Job job) {
            if (!job.hasTicket) return;
            job.hasTicket = false;
            Chunk pinned = job.pinnedChunk;
            job.pinnedChunk = null;
            if (pinned != null) {
                try {
                    pinned.removePluginChunkTicket(generator.getPlugin());
                } catch (RuntimeException failure) {
                    Minions.w("[SCHEMATIC-OVERFLOW] Failed to release ticket for [%d,%d]: %s",
                            job.x, job.z, failure.toString());
                }
            }
        }

        void fail(Job job, Throwable problem) {
            if (closed || shuttingDown) {
                release(job);
                return;
            }
            release(job);
            ++job.failures;
            PopulationFailureLog.recordFailure(generator.getPlugin(), generator.getWorld(),
                    job.x, job.z, "schematic overflow slice",
                    null, job.building, problem,
                    "slice remains queued for retry; failed attempts=" + job.failures);
            if (job.failures == 1 || job.failures % 20 == 0) {
                Minions.w("[SCHEMATIC-OVERFLOW] Slice [%d,%d] for root [%d,%d] remains queued after %d failed attempt(s); details saved to population-failures.log",
                        job.x, job.z, job.rootX, job.rootZ, job.failures);
            }
            if (jobs.peekFirst() == job) jobs.removeFirst();
            else jobs.remove(job);
            jobs.addLast(job);
            persistQueueQuietly();
            schedule(Math.min(200L, 10L + 10L * job.failures));
        }
    }

    private static final class Job {
        final ClipboardParcel building;
        final FileClipboard file;
        final int rootX;
        final int rootZ;
        final int x;
        final int z;
        int failures;
        boolean hasTicket;
        Chunk pinnedChunk;

        Job(ClipboardParcel building, FileClipboard file, int rootX, int rootZ, int x, int z) {
            this(building, file, rootX, rootZ, x, z, 0);
        }

        Job(ClipboardParcel building, FileClipboard file, int rootX, int rootZ, int x, int z, int failures) {
            this.building = building;
            this.file = file;
            this.rootX = rootX;
            this.rootZ = rootZ;
            this.x = x;
            this.z = z;
            this.failures = failures;
        }
    }
}
