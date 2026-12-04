package ch.k42.metropolis.grid.urbanGrid.provider;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Geometry waiting for every chunk touched by branch/slime writes to finish. */
final class BranchPaintPlan {
    private final BranchSupportBuffer blocks = new BranchSupportBuffer(0);
    private final Set<Long> requiredChunks = new HashSet<>();
    private final Map<Long, Integer> plannedByChunk = new HashMap<>();

    void add(int x, int y, int z) {
        this.blocks.add(x, y, z, false);
        long key = chunkKey(x >> 4, z >> 4);
        this.requiredChunks.add(key);
        this.plannedByChunk.merge(key, 1, Integer::sum);
    }

    void requireChunk(int chunkX, int chunkZ) {
        this.requiredChunks.add(chunkKey(chunkX, chunkZ));
    }

    boolean isEmpty() { return this.blocks.isEmpty(); }
    int size() { return this.blocks.size(); }
    int requiredChunkCount() { return this.requiredChunks.size(); }
    long retainedBytes() {
        return this.blocks.retainedBytes()
                + (long) this.requiredChunks.size() * Long.BYTES
                + (long) this.plannedByChunk.size() * 32L;
    }

    BranchSupportBuffer blocks() { return this.blocks; }
    Set<Long> requiredChunks() { return Collections.unmodifiableSet(this.requiredChunks); }
    Map<Long, Integer> plannedByChunk() { return Collections.unmodifiableMap(this.plannedByChunk); }

    void releaseStorage() {
        this.blocks.releaseStorage();
        this.requiredChunks.clear();
        this.plannedByChunk.clear();
    }

    static long chunkKey(int chunkX, int chunkZ) {
        return ((long) chunkX << 32) ^ (chunkZ & 0xffffffffL);
    }
}
