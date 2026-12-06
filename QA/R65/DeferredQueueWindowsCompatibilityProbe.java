package ch.k42.metropolis.generator;

import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;

/** Regression probe for Windows directory-handle behavior in the disk queue. */
public final class DeferredQueueWindowsCompatibilityProbe {
    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("metropolis-deferred-queue-r65");
        try {
            Path directory = Files.createDirectory(root.resolve("3d"));

            // Windows must skip the unsupported directory-handle fsync call.
            AtomicBoolean windowsSyncCalled = new AtomicBoolean();
            DiskDeferredChunkQueue.forceDirectory(directory, "Windows 11",
                    path -> windowsSyncCalled.set(true));
            if (windowsSyncCalled.get()) {
                throw new AssertionError("Windows must not attempt FileChannel directory fsync");
            }

            // The same exception must remain visible on a platform where
            // directory fsync is supported; this prevents broad suppression.
            boolean linuxDenied = false;
            try {
                DiskDeferredChunkQueue.forceDirectory(directory, "Linux", path -> {
                    throw new AccessDeniedException(path.toString());
                });
            } catch (AccessDeniedException expected) {
                linuxDenied = true;
            }
            if (!linuxDenied) {
                throw new AssertionError("Linux directory fsync errors must remain visible");
            }

            // A regular marker-file access denial must never be hidden, even
            // when the host platform is Windows.
            Path regularFile = Files.createFile(root.resolve("marker.job"));
            boolean fileDenied = false;
            try {
                DiskDeferredChunkQueue.forceDirectory(regularFile, "Windows 11", path -> {
                    throw new AccessDeniedException(path.toString());
                });
            } catch (AccessDeniedException expected) {
                fileDenied = true;
            }
            if (!fileDenied) {
                throw new AssertionError("File-level AccessDeniedException must never be hidden");
            }

            // Exercise the real queue entry points with the Windows platform
            // branch active; file forcing still runs, while only directory
            // forcing is skipped.
            String originalOs = System.getProperty("os.name");
            Path spool = root.resolve("spool");
            try {
                System.setProperty("os.name", "Windows 11");
                try (DiskDeferredChunkQueue queue = new DiskDeferredChunkQueue(spool, null)) {
                    if (!queue.enqueue(-49, -32)) {
                        throw new AssertionError("First enqueue unexpectedly reported a duplicate");
                    }
                    DiskDeferredChunkQueue.Chunk job = queue.poll(System.nanoTime());
                    if (job == null || job.x() != -49 || job.z() != -32) {
                        throw new AssertionError("The deferred chunk job was not returned intact");
                    }
                    queue.complete();
                    if (queue.pending() != 0L || queue.hasPending()) {
                        throw new AssertionError("Completed job remained pending");
                    }
                }
                try (DiskDeferredChunkQueue recovered = new DiskDeferredChunkQueue(spool, null)) {
                    if (recovered.pending() != 0L) {
                        throw new AssertionError("Acknowledged job reappeared after queue recovery");
                    }
                }
            } finally {
                if (originalOs == null) System.clearProperty("os.name");
                else System.setProperty("os.name", originalOs);
            }
            System.out.println("DeferredQueueWindowsCompatibilityProbe PASS: Windows skips unsupported directory fsync; Linux/file errors propagate; marker forcing and enqueue/poll/complete/recovery succeed");
        } finally {
            try (var walk = Files.walk(root)) {
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
                    try { Files.deleteIfExists(path); } catch (Exception ignored) {}
                });
            }
        }
    }
}
