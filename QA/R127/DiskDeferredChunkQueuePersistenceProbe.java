package ch.k42.metropolis.generator;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;

/** Restart, duplicate-marker and counter-reconciliation regression for the durable job ledger. */
public final class DiskDeferredChunkQueuePersistenceProbe {
    private DiskDeferredChunkQueuePersistenceProbe() {}

    public static void main(String[] args) throws Exception {
        Path root=Files.createTempDirectory("metro-r127-deferred-");
        Path ledger=root.resolve("deferred-populates");
        int x=-173,z=289;
        try {
            try(DiskDeferredChunkQueue queue=new DiskDeferredChunkQueue(ledger,null)) {
                require(queue.enqueue(x,z),"first enqueue must create a durable marker");
                require(queue.contains(x,z),"new marker must be visible");
                require(queue.pending()==1L,"new marker must increment pending once");
                require(!queue.enqueue(x,z),"duplicate marker must be distinguished from a write failure");
                require(queue.pending()==1L,"duplicate enqueue must not double-count the job");
                require(queue.retry(x,z,60_000L),"retry deadline must persist");
                require(queue.waitingCount()==1,"retry deadline must place job in WAITING");
            }

            try(DiskDeferredChunkQueue recovered=new DiskDeferredChunkQueue(ledger,null)) {
                require(recovered.pending()==1L,"restart must recover the durable pending marker");
                require(recovered.waitingCount()==1,"restart must recover WAITING deadline");
                require(recovered.activeCount()==0,"waiting marker must not be reported ACTIVE");
                require(recovered.contains(x,z),"recovered marker must still exist");
                recovered.clearRetry(x,z);
                require(recovered.waitingCount()==0,"clearing retry must release WAITING count");
                require(recovered.activeCount()==1,"clearing retry must make the job ACTIVE");
                recovered.acknowledge(x,z);
                require(recovered.pending()==0L,"acknowledge must decrement pending");
                require(!recovered.contains(x,z),"acknowledge must remove the durable marker");
            }

            // Reproduce the reported counter contradiction: the marker exists,
            // but the in-memory pending counter is zero. A duplicate enqueue
            // must reconcile from durable disk state before reporting success.
            try(DiskDeferredChunkQueue reconcile=new DiskDeferredChunkQueue(ledger,null)) {
                require(reconcile.enqueue(x,z),"marker must be creatable for the reconciliation test");
                Field pending=DiskDeferredChunkQueue.class.getDeclaredField("pending");
                pending.setAccessible(true);
                pending.setLong(reconcile,0L);
                require(!reconcile.enqueue(x,z),"existing marker remains an idempotent duplicate");
                require(reconcile.pending()==1L,
                        "duplicate marker with pending=0 must repair the in-memory ledger count");
            }
            System.out.println("DiskDeferredChunkQueuePersistenceProbe: PASS");
        } finally {
            deleteTree(root);
        }
    }

    private static void deleteTree(Path root) throws Exception {
        if(!Files.exists(root))return;
        try(var paths=Files.walk(root)) {
            paths.sorted(java.util.Comparator.reverseOrder()).forEach(path->{
                try{Files.deleteIfExists(path);}catch(Exception failure){
                    throw new RuntimeException(failure);
                }
            });
        }
    }

    private static void require(boolean value,String message) {
        if(!value)throw new AssertionError(message);
    }
}
