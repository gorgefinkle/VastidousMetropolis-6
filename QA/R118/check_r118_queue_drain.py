from pathlib import Path
ROOT = Path(__file__).resolve().parents[2]
meta = (ROOT / "src/main/java/ch/k42/metropolis/grid/urbanGrid/clipboard/DeferredSchematicMetadata.java").read_text(encoding="utf-8")
drain = (ROOT / "src/main/java/ch/k42/metropolis/grid/urbanGrid/provider/BranchGrowthDrain.java").read_text(encoding="utf-8")
normal = (ROOT / "src/main/java/ch/k42/metropolis/grid/urbanGrid/provider/DecayProviderNormal.java").read_text(encoding="utf-8")
valve = (ROOT / "src/main/java/ch/k42/metropolis/generator/ChunkyMemoryValve.java").read_text(encoding="utf-8")
policy = (ROOT / "src/main/java/ch/k42/metropolis/generator/ChunkyBackpressurePolicy.java").read_text(encoding="utf-8")
assert "MAX_ASYNC_LOADS=DeferredMetadataQueuePolicy.MAX_ASYNC_LOADS" in meta
assert "slot.loading" in meta and "activeLoads" in meta and "staging" not in meta
assert "DeferredMetadataQueuePolicy.mayStartLoad(activeLoads)" in meta
assert "pendingRunnableCount(World world)" in drain and "queuedFor(world)" in drain
assert "priorityQueue" in drain and "rotation" in drain
assert "BranchGrowthDrain.pendingRunnableCount(world)" in normal and "reportRunnableCounts()" in drain
assert "BRANCH_GROWTH_PAUSE = 128" in policy and "BRANCH_GROWTH_RESUME = 16" in policy
assert "&& Math.max(0, runnableBranchGrowthBuilds) <= BRANCH_GROWTH_RESUME" in policy
assert "shouldEmergencyPause(usage)" in valve and "shouldPause(retainedUsage, deferred, growthRunnable)" in valve
assert "deferred, growthRunnable, retainedUsage, remaining" in valve
print("PASS R118 queue drain checker.")
