package ch.k42.metropolis.generator;

import java.nio.file.Files;
import java.nio.file.Path;

/** Regression probe for Windows directory-handle behavior in the disk queue. */
public final class DeferredQueueWindowsCompatibilityProbe {
    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("metropolis-deferred-queue-r65");
        try {
            Path directory = Files.createDirectory(root.resolve("3d"));
            if (!DiskDeferredChunkQueue.isWindowsDirectoryForceUnsupported(directory, "Windows 11")) {
                throw new AssertionError("Windows directory-handle denial must be classified as unsupported directory fsync");
            }
            if (DiskDeferredChunkQueue.isWindowsDirectoryForceUnsupported(directory, "Linux")) {
                throw new AssertionError("Linux directory fsync errors must not be ignored");
            }

            Path regularFile = Files.createFile(root.resolve("marker.job"));
            if (DiskDeferredChunkQueue.isWindowsDirectoryForceUnsupported(regularFile, "Windows 11")) {
                throw new AssertionError("A file AccessDeniedException must never be treated as unsupported directory fsync");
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
            System.out.println("DeferredQueueWindowsCompatibilityProbe PASS: Windows directory fsync is best-effort; file access failures remain fatal; enqueue/poll/complete/recovery lifecycle succeeds");
        } finally {
            try (var walk = Files.walk(root)) {
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
                    try { Files.deleteIfExists(path); } catch (Exception ignored) {}
                });
            }
        }
    }
}
