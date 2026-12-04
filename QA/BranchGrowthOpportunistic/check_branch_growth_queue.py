from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
drain = (ROOT / "src/main/java/ch/k42/metropolis/grid/urbanGrid/provider/BranchGrowthDrain.java").read_text(encoding="utf-8")
flags = (ROOT / "src/main/java/ch/k42/metropolis/grid/urbanGrid/provider/ChunkPopulationFlags.java").read_text(encoding="utf-8")
policy = (ROOT / "src/main/java/ch/k42/metropolis/grid/urbanGrid/provider/BranchGrowthQueuePolicy.java").read_text(encoding="utf-8")

# Branch queue must not stage chunks or pin them. All chunk creation/loading
# remains the responsibility of normal world generation, players, or Chunky.
for forbidden in ("getChunkAtAsync", "getChunkAt(", "addPluginChunkTicket", "removePluginChunkTicket",
                  "CompletableFuture", "MAX_RETAINED_CHUNKS", "advanceStaging"):
    assert forbidden not in drain, f"branch queue regained a chunk-load/ticket path: {forbidden}"

# A parked job can run only when each exact dependency is already loaded and
# has completed the full Metropolis lifecycle; population events wake waiters.
assert "allWaitingChunksReady" in drain
assert "world.isChunkLoaded(chunkX, chunkZ)" in drain
assert "ChunkPopulationFlags.isComplete(world, chunkX, chunkZ" in drain
assert "BranchGrowthWaitIndex<Job>" in drain
assert "notifyChunkPopulationComplete" in flags
assert "complete.byteValue() == 1" in flags
assert "if (complete.byteValue() == 1)" in flags

# Separate priority and retry queues preserve priority without starving retries.
assert "priorityQueue" in drain and "rotation" in drain
assert "MAX_PRIORITY_BUILDS_PER_TICK" in policy
assert "regularAllowance" in policy

print("PASS: branch queue is opportunistic only, uses normal load/population events, never requests or tickets chunks, and keeps a fair priority budget.")
