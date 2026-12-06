package ch.k42.metropolis.generator;

import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Regression probe for Windows directory-handle behavior in the disk queue. */
public final class DeferredQueueWindowsCompatibilityProbe {
    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("metropolis-deferred-queue-r65");
        try {
            Path directory = Files.createDirectory(root.resolve("3d"));

            // Simulate the exact FileChannel.open(directory) denial reported by
            // the Windows server, even though CI itself runs on Linux.
            DiskDeferredChunkQueue.forceDirectory(directory, "Windows 11", path -> {
                throw new AccessDeniedException(path.toString());
            });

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

            Path spool = root.resolve("spool");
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
            System.out.println("DeferredQueueWindowsCompatibilityProbe PASS: simulated Windows directory denial is best-effort; Linux and file access failures propagate; enqueue/poll/complete/recovery succeeds");
        } finally {
            try (var walk = Files.walk(root)) {
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
                    try { Files.deleteIfExists(path); } catch (Exception ignored) {}
                });
            }
        }
    }
}
