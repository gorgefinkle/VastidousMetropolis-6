package ch.k42.metropolis.generator;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/**
 * Durable ledger for chunk-population retries.
 *
 * This class owns no work queue. The shared PlacementWorkQueue owns the two
 * logical states (ACTIVE and WAITING); this class only stores job markers,
 * retry deadlines and acknowledges completed population.
 */
public final class DiskDeferredChunkQueue implements AutoCloseable {
    private static final int SHARDS = 256;

    private final Path base;
    private long pending;
    private long waiting;
    private int scanShard;
    private DirectoryStream<Path> listing;
    private Iterator<Path> iterator;
    private boolean closed;
    private boolean sweepComplete;
    private long nextScanAtMillis;
    private long earliestRetryAtMillis;

    public record Chunk(int x, int z) { }
    public record Discovered(Chunk chunk, long retryDelayMillis) { }

    public DiskDeferredChunkQueue(Path base, Path legacyTsv) throws IOException {
        this.base = base;
        long now = System.currentTimeMillis();

        // Recover exact durable counts without loading the complete ledger into
        // RAM. A future retry sidecar is WAITING; every other job is ACTIVE.
        if (Files.isDirectory(base)) {
            for (int shard = 0; shard < SHARDS; shard++) {
                Path folder = shardDir(shard);
                if (!Files.isDirectory(folder)) continue;
                try (DirectoryStream<Path> files = Files.newDirectoryStream(folder, "*.job")) {
                    for (Path file : files) {
                        parseName(file);
                        pending++;
                        long retryAt = retryAfterMillis(file);
                        if (retryAt > now) {
                            waiting++;
                            if (earliestRetryAtMillis == 0L || retryAt < earliestRetryAtMillis)
                                earliestRetryAtMillis = retryAt;
                        } else if (Files.exists(retryMarker(file))) {
                            // Expired/invalid retry hints fail open to ACTIVE.
                            try { Files.deleteIfExists(retryMarker(file)); }
                            catch (IOException ignored) { }
                        }
                    }
                }
            }
        }

        // Migration is idempotent: unique markers prevent duplicate imports.
        // Keep the legacy TSV until every line has been imported successfully.
        if (legacyTsv != null && Files.isRegularFile(legacyTsv)) {
            try (BufferedReader lines = Files.newBufferedReader(legacyTsv, StandardCharsets.UTF_8)) {
                String line;
                while ((line = lines.readLine()) != null) {
                    if (line.isBlank()) continue;
                    String[] coords = line.trim().split("\\t", -1);
                    if (coords.length != 2) {
                        throw new IOException("Invalid legacy deferred-populates line: " + line);
                    }
                    try {
                        enqueue(Integer.parseInt(coords[0]), Integer.parseInt(coords[1]));
                    } catch (NumberFormatException ex) {
                        throw new IOException("Invalid legacy deferred-populates coordinates: " + line, ex);
                    }
                }
            }
            Files.delete(legacyTsv);
        }
    }

    private static long key(int x, int z) {
        return ((long) x << 32) | (z & 0xffffffffL);
    }

    private static int x(long key) { return (int) (key >> 32); }
    private static int z(long key) { return (int) key; }

    private static long mix(long value) {
        value ^= value >>> 33;
        value *= 0xff51afd7ed558ccdL;
        value ^= value >>> 33;
        value *= 0xc4ceb9fe1a85ec53L;
        return value ^ (value >>> 33);
    }

    private int shard(long key) { return (int) (mix(key) >>> 56); }

    private Path shardDir(int shard) {
        return base.resolve(String.format(Locale.ROOT, "%02x", shard));
    }

    private Path marker(long key) {
        return shardDir(shard(key)).resolve(String.format(Locale.ROOT, "%016x.job", key));
    }

    private static Path retryMarker(Path job) {
        return job.resolveSibling(job.getFileName().toString() + ".retry");
    }

    private long parseName(Path path) throws IOException {
        String name = path.getFileName().toString();
        if (!name.matches("[0-9a-f]{16}\\.job")) {
            throw new IOException("Invalid deferred-populate marker: " + path);
        }
        long result = Long.parseUnsignedLong(name.substring(0, 16), 16);
        if (!path.getParent().equals(shardDir(shard(result)))) {
            throw new IOException("Deferred-populate marker in wrong shard: " + path);
        }
        return result;
    }

    /** True when the durable marker for this exact coordinate exists. */
    public synchronized boolean contains(int x, int z) throws IOException {
        checkOpen();
        return Files.isRegularFile(marker(key(x, z)));
    }

    /**
     * Recover counters if an existing marker contradicts an empty in-memory
     * ledger. This exceptional reconciliation is intentionally only triggered
     * when pending==0; normal queue operations remain O(1).
     */
    private void reconcileCountsIfEmpty() throws IOException {
        if (pending != 0L || !Files.isDirectory(base)) return;
        long foundPending = 0L;
        long foundWaiting = 0L;
        long earliest = 0L;
        long now = System.currentTimeMillis();
        for (int shard = 0; shard < SHARDS; shard++) {
            Path folder = shardDir(shard);
            if (!Files.isDirectory(folder)) continue;
            try (DirectoryStream<Path> files = Files.newDirectoryStream(folder, "*.job")) {
                for (Path file : files) {
                    parseName(file);
                    foundPending++;
                    long retryAt = retryAfterMillis(file);
                    if (retryAt > now) {
                        foundWaiting++;
                        if (earliest == 0L || retryAt < earliest) earliest = retryAt;
                    }
                }
            }
        }
        pending = foundPending;
        waiting = foundWaiting;
        earliestRetryAtMillis = earliest;
    }

    /**
     * Idempotently create and fsync a population marker. A duplicate is not a
     * failed write: it is re-fsynced and returned as already pending. Counters
     * are updated as soon as the marker exists, even if a subsequent fsync
     * reports an I/O error, so diagnostics never report an existing job as 0.
     */
    public synchronized boolean enqueue(int x, int z) throws IOException {
        checkOpen();
        long id = key(x, z);
        Path record = marker(id);
        if (Files.exists(record)) {
            if (!Files.isRegularFile(record)) {
                throw new IOException("Deferred population marker path is not a regular file: " + record);
            }
            reconcileCountsIfEmpty();
            forceFile(record);
            forceDirectory(record.getParent());
            nextScanAtMillis = 0L;
            return false;
        }
        Files.createDirectories(record.getParent());
        Files.deleteIfExists(retryMarker(record));
        try {
            Files.createFile(record);
        } catch (java.nio.file.FileAlreadyExistsException duplicate) {
            reconcileCountsIfEmpty();
            forceFile(record);
            forceDirectory(record.getParent());
            nextScanAtMillis = 0L;
            return false;
        }
        // Count the marker before fsync. If fsync fails, the runtime still
        // knows the job exists and the shared scheduler keeps retrying it.
        pending++;
        nextScanAtMillis = 0L;
        forceFile(record);
        forceDirectory(record.getParent());
        return true;
    }

    /** Persist a WAITING retry deadline. Failure to write the optional hint fails open to ACTIVE. */
    public synchronized boolean retry(int x, int z, long delayMillis) throws IOException {
        checkOpen();
        Path record = marker(key(x, z));
        if (!Files.isRegularFile(record)) {
            throw new IOException("Cannot retry missing deferred population marker: " + record);
        }
        Path hint = retryMarker(record);
        boolean alreadyWaiting = Files.isRegularFile(hint);
        long deadline = System.currentTimeMillis() + Math.max(1L, delayMillis);
        if (!writeRetryAfter(record, deadline)) return false;
        if (!alreadyWaiting) waiting++;
        if (earliestRetryAtMillis == 0L || deadline < earliestRetryAtMillis)
            earliestRetryAtMillis = deadline;
        nextScanAtMillis = 0L;
        return true;
    }

    /** Clear an expired WAITING deadline when the central work item becomes ACTIVE. */
    public synchronized void clearRetry(int x, int z) throws IOException {
        checkOpen();
        Path hint = retryMarker(marker(key(x, z)));
        if (Files.deleteIfExists(hint)) {
            waiting = Math.max(0L, waiting - 1L);
            if (waiting == 0L) earliestRetryAtMillis = 0L;
        }
    }

    /** Acknowledge only after the complete population path has succeeded. */
    public synchronized void acknowledge(int x, int z) throws IOException {
        checkOpen();
        long id = key(x, z);
        Path record = marker(id);
        Path hint = retryMarker(record);
        if (Files.deleteIfExists(hint)) waiting = Math.max(0L, waiting - 1L);
        if (!Files.deleteIfExists(record)) {
            throw new IOException("Cannot acknowledge missing pending population: " + record);
        }
        try {
            forceDirectory(record.getParent());
        } catch (IOException forceFailure) {
            try {
                if (!Files.exists(record)) {
                    Files.createFile(record);
                    forceDirectory(record.getParent());
                }
            } catch (IOException restoreFailure) {
                forceFailure.addSuppressed(restoreFailure);
            }
            throw forceFailure;
        }
        pending = Math.max(0L, pending - 1L);
        nextScanAtMillis = 0L;
        if (waiting == 0L) earliestRetryAtMillis = 0L;
    }

    private static void forceFile(Path path) throws IOException {
        try (FileChannel file = FileChannel.open(path, StandardOpenOption.WRITE)) {
            file.force(true);
        }
    }

    private static void forceDirectory(Path path) throws IOException {
        forceDirectory(path, System.getProperty("os.name", ""), directory -> {
            try (FileChannel dir = FileChannel.open(directory, StandardOpenOption.READ)) {
                dir.force(true);
            }
        });
    }

    static void forceDirectory(Path path, String osName, DirectorySync sync) throws IOException {
        if (isWindowsDirectoryForceUnsupported(path, osName)) return;
        try {
            sync.force(path);
        } catch (UnsupportedOperationException unsupported) {
            // Windows and some filesystems do not expose directory handles.
            // The marker file itself is forced separately.
        }
    }

    static boolean isWindowsDirectoryForceUnsupported(Path path, String osName) {
        return path != null && Files.isDirectory(path) && osName != null
                && osName.toLowerCase(Locale.ROOT).startsWith("windows");
    }

    @FunctionalInterface
    interface DirectorySync {
        void force(Path directory) throws IOException;
    }

    private static long retryAfterMillis(Path job) {
        Path hint = retryMarker(job);
        if (!Files.isRegularFile(hint)) return 0L;
        try {
            return Long.parseLong(Files.readString(hint, StandardCharsets.UTF_8).trim());
        } catch (IOException | NumberFormatException ignored) {
            return 0L;
        }
    }

    private static boolean writeRetryAfter(Path job, long deadlineMillis) {
        Path hint = retryMarker(job);
        Path temporary = null;
        try {
            temporary = Files.createTempFile(job.getParent(), hint.getFileName().toString(), ".tmp");
            byte[] bytes = Long.toString(deadlineMillis).getBytes(StandardCharsets.UTF_8);
            try (FileChannel channel = FileChannel.open(temporary, StandardOpenOption.WRITE,
                    StandardOpenOption.TRUNCATE_EXISTING)) {
                ByteBuffer buffer = ByteBuffer.wrap(bytes);
                while (buffer.hasRemaining()) channel.write(buffer);
                channel.force(true);
            }
            try {
                Files.move(temporary, hint, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, hint, StandardCopyOption.REPLACE_EXISTING);
            }
            forceDirectory(job.getParent());
            return true;
        } catch (IOException failure) {
            if (temporary != null) {
                try { Files.deleteIfExists(temporary); } catch (IOException ignored) { }
            }
            return false;
        }
    }

    /**
     * Discover durable work for the shared PlacementWorkQueue. This is a
     * bounded disk scan, not another processing queue. Returned retry delays
     * tell the shared scheduler whether each item starts ACTIVE or WAITING.
     */
    public synchronized List<Discovered> discover(int maxRecords) throws IOException {
        checkOpen();
        if (maxRecords < 1) return List.of();
        long now = System.currentTimeMillis();
        if (nextScanAtMillis > now) return List.of();

        List<Discovered> found = new ArrayList<>(Math.min(maxRecords, 128));
        while (found.size() < maxRecords) {
            if (iterator != null && iterator.hasNext()) {
                Path candidate = iterator.next();
                long id = parseName(candidate);
                long retryAt = retryAfterMillis(candidate);
                if (retryAt > now) {
                    found.add(new Discovered(new Chunk(x(id), z(id)), retryAt - now));
                } else {
                    if (retryAt > 0L && Files.exists(retryMarker(candidate))) {
                        try {
                            if (Files.deleteIfExists(retryMarker(candidate))) {
                                waiting = Math.max(0L, waiting - 1L);
                            }
                        } catch (IOException failure) {
                            found.add(new Discovered(new Chunk(x(id), z(id)), 1000L));
                            continue;
                        }
                    }
                    found.add(new Discovered(new Chunk(x(id), z(id)), 0L));
                }
                continue;
            }

            closeListing();
            if (sweepComplete) {
                sweepComplete = false;
                nextScanAtMillis = now + 1000L;
                break;
            }
            int shard = scanShard;
            scanShard = (scanShard + 1) % SHARDS;
            if (scanShard == 0) sweepComplete = true;
            Path folder = shardDir(shard);
            if (Files.isDirectory(folder)) {
                listing = Files.newDirectoryStream(folder, "*.job");
                iterator = listing.iterator();
            }
        }
        return found;
    }

    /** Whether this exact durable record has a persisted WAITING retry marker. */
    public synchronized boolean isRetryWaiting(int x, int z) {
        checkOpen();
        return Files.isRegularFile(retryMarker(marker(key(x, z))));
    }

    /** Current number of durable jobs that are eligible to enter ACTIVE. */
    public synchronized int activeCount() {
        return (int) Math.max(0L, Math.min(Integer.MAX_VALUE, pending - waiting));
    }

    /** Current number of durable jobs in an explicit retry WAITING state. */
    public synchronized int waitingCount() {
        return (int) Math.max(0L, Math.min(Integer.MAX_VALUE, waiting));
    }

    public synchronized long pending() { return pending; }
    public synchronized int inMemory() { return 0; }
    public synchronized boolean hasPending() { return pending > 0L; }

    private void closeListing() throws IOException {
        if (listing != null) listing.close();
        listing = null;
        iterator = null;
    }

    private void checkOpen() {
        if (closed) throw new IllegalStateException("Deferred population ledger is closed");
    }

    @Override
    public synchronized void close() throws IOException {
        if (closed) return;
        closeListing();
        closed = true;
    }
}
