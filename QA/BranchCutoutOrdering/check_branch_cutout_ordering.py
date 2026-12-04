#!/usr/bin/env python3
"""Static regression checks for the branch-after-cutouts lifecycle."""

from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]


def source(path: str) -> str:
    return (ROOT / path).read_text(encoding="utf-8")


normal = source("src/main/java/ch/k42/metropolis/grid/urbanGrid/provider/DecayProviderNormal.java")
branch = source("src/main/java/ch/k42/metropolis/grid/urbanGrid/provider/DecayProviderBranch.java")
placed = source("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/PlacedParcels.java")
clipboard = source("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/ClipboardParcel.java")
morphomos = source("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/MorphomosParcel.java")
provider = source("src/main/java/ch/k42/metropolis/grid/urbanGrid/provider/DecayProvider.java")
drain = source("src/main/java/ch/k42/metropolis/grid/urbanGrid/provider/BranchGrowthDrain.java")
flags = source("src/main/java/ch/k42/metropolis/grid/urbanGrid/provider/ChunkPopulationFlags.java")
lifecycle = source("src/main/java/ch/k42/metropolis/grid/urbanGrid/provider/ChunkPopulationLifecycle.java")
paint_plan = source("src/main/java/ch/k42/metropolis/grid/urbanGrid/provider/BranchPaintPlan.java")
generator = source("src/main/java/ch/k42/metropolis/generator/MetropolisGenerator.java")
damage_watch = source("src/main/java/ch/k42/metropolis/grid/urbanGrid/provider/BranchDamageWatch.java")

# Growth remains staged on the existing per-build queue. It may be enqueued
# only after the cutout dependency has been confirmed complete.
flush_start = normal.index("private void flushBuild(Parcel build, PendingBuild pending)")
flush_end = normal.index("@Override\n   public void onCutoutsCompleted", flush_start)
flush = normal[flush_start:flush_end]
assert "if (!pending.growthReady) return;" in flush
assert "areAdjacentCutoutsComplete(build, this.generator)" in flush
assert flush.index("areAdjacentCutoutsComplete") < flush.index("BranchGrowthDrain.enqueue")
assert "return;" in flush[flush.index("if (!pending.cutoutsReady)") : flush.index("BranchGrowthDrain.enqueue")]

# Cutout completion is recorded only after the destructive cutout painter has
# run, then both affected parcel queues are notified.
apply_start = placed.index("private void applyCutout(")
apply = placed[apply_start:]
assert apply.index("makeCutoutsToward(road, generator)") < apply.index("this.cut.add(pair)")
assert apply.index("this.cut.add(pair)") < apply.index("onCutoutsCompleted(building)")
assert "onCutoutsCompleted(road)" in apply

# Only actual configured cutouts are dependencies; an unrelated adjacent road
# must not hold growth indefinitely.
assert "boolean hasCutoutsToward(StreetParcel road)" in clipboard
assert "spanTouchesChunk" in clipboard
assert "isMirrored()" in clipboard and "reflectStartPoint" in clipboard
assert "FarmGenerator.roadOpening" in morphomos
assert "this.hasCutoutsToward(parcel, (StreetParcel) neighbour, generator)" in placed
assert "this.hasCutoutsToward(neighbour, (StreetParcel) parcel, generator)" in placed

# The provider hook is intentionally a no-op for implementations without
# deferred branch growth.
assert "public void onCutoutsCompleted(Parcel parcel)" in provider
assert "public void onCutoutsCompleted(Parcel parcel)" in normal

# Parcel.isPopulated() only means its own paste ran. A chunk is available to
# branch painting only after the full Metropolis populator path has returned.
assert generator.index("ChunkPopulationFlags.begin(chunk") < generator.index("grid.populate(chunk);")
assert generator.index("LodCompletionSync.changed(aWorld") < generator.index("ChunkPopulationFlags.finish(chunk")
assert "populationSucceeded = true;" in generator
assert "event.isNewChunk() ? (byte) 0 : (byte) 1" in flags
assert "state.finish(success)" in flags

# Build the exact footprint from every branch and branch-attached slime write.
assert "BranchPaintPlan generateGrowth(" in branch
assert "this.activePaintPlan.add(block.getX(), block.getY(), block.getZ())" in branch
assert "pending.paintPlan = this.branchGrower.generateGrowth" in normal
assert "ChunkPopulationFlags.isComplete(world, chunkX, chunkZ, this.populationCompleteKey)" in normal
assert "pending.waitingChunks.addAll(incompleteTargets);" in normal
assert "private int commitBranchPaintPlan(" in normal
assert "BranchGrowthQueuePolicy.chunkReady(" in drain
assert "world.isChunkLoaded(chunkX, chunkZ)" in drain
assert "ChunkPopulationFlags.isComplete(world, chunkX, chunkZ" in drain
assert "notifyChunkPopulationComplete" in drain and "populationWaiters" in drain

# Actual writes carry source origin and a persistent per-target-chunk confirmation.
assert "BranchDamageWatch.watch(block, originChunkX, originChunkZ)" in normal
assert "originBuildChunk=(" in damage_watch
assert "branchPaintConfirmationKey" in normal
assert "PersistentDataType.STRING, String.join" in normal

# Existing street/district traversal remains untouched; only writes are deferred.
assert "return this.isPopulatedNeighbourParcel(ctx.grid, point.x, point.z);" in normal
assert "return neighbour != null && neighbour.isPopulated();" in normal
assert "private void commitBranchGeometry" in branch
assert "private boolean commitBranchGeometry" not in branch


# Road/highway parcels must publish the same pasted-state marker used by
# withinBounds(), otherwise a street remains a false branch barrier forever.
road = source("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/RoadParcel.java")
highway = source("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/HighwayParcel.java")
bridge = source("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/BridgeParcel.java")
def method_body(text: str, signature: str) -> str:
    start = text.index(signature)
    end = text.index("\\n   /**", start)
    return text[start:end]
road_populate = method_body(road, "public void populate(MetropolisGenerator generator, Chunk chunk)")
highway_populate = method_body(highway, "public void populate(MetropolisGenerator generator, Chunk chunk)")
bridge_populate = method_body(bridge, "public void populate(MetropolisGenerator generator, Chunk chunk)")
assert road_populate.rfind("this.markPopulated();") > road_populate.rfind("this.road.paste(")
assert highway_populate.rfind("this.markPopulated();") > highway_populate.rfind("findAndPlaceClip(generator, chunk, this.resolveRoadType())")
assert "this.markPopulated();" in bridge_populate
assert "if (!neighbour.isPopulated())" in normal
assert "waitingCells.add(growthChunkKey(x, z));" in normal
assert "frontier.add(new ParcelDepth(neighbour, depth));" in normal
# Even the watchdog must preserve known street dependencies instead of
# generating geometry while withinBounds() would still reject the road span.
timeout_start = normal.index("private void flushBuildOnTimeout")
timeout_end = normal.index("private boolean pluginEnabled", timeout_start)
timeout = normal[timeout_start:timeout_end]
assert "Set<Long> streetWaits = new HashSet<>();" in timeout
assert "Parcel.isStreet(neighbour) && !neighbour.isPopulated()" in timeout
assert "this.scheduleGrowthTimeout(build, pending, 200);" in timeout
assert timeout.index("streetWaits") < timeout.index("pending.growthReady = true;")

print("PASS: branches wait for populated street parcels, preserve cutout ordering, and only paint after target chunks complete.")
