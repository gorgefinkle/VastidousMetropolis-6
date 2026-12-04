#!/usr/bin/env python3
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]

def read(path: str) -> str:
    return (ROOT / path).read_text(encoding="utf-8")

def must(condition: bool, message: str) -> None:
    if not condition:
        raise AssertionError(message)

version = "0.1.65-R49-Population-Failure-Recovery"
plugin_yml = read("src/main/resources/plugin.yml")
must(f"version: {version}" in plugin_yml, "plugin.yml must identify R49")

we = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/clipboard/ClipboardWE.java")
file_clip = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/clipboard/FileClipboard.java")
parcel = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/ClipboardParcel.java")
highway = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/HighwayParcel.java")
road = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/RoadParcel.java")
bridge = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/BridgeParcel.java")
generator = read("src/main/java/ch/k42/metropolis/generator/MetropolisGenerator.java")
flags = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/provider/ChunkPopulationFlags.java")
drain = read("src/main/java/ch/k42/metropolis/generator/DiskDeferredChunkQueue.java")

# The old ClipboardWE path swallowed WorldEditException, allowing road and
# highway callers to mark a chunk populated after a failed paste.
must("throw new IllegalStateException(\"Schematic paste failed for \" + this.groupId, e);" in we,
     "ClipboardWE must propagate a failed WorldEdit paste")
must("throw new IllegalStateException(\"Schematic paste failed for \" + this.groupId, e);" in file_clip,
     "FileClipboard must continue to propagate failed sliced pastes")

# A chunk-sliced building must not acknowledge a slice whose decay/finalization
# failed. The non-sliced compatibility path must follow the same rule.
must("Schematic slice post-population failed for" in parcel
     and "Schematic post-population decay failed for" in parcel,
     "both sliced and non-sliced building finalization failures must propagate")
must("return;  // Do not acknowledge a failed decay completion." not in parcel,
     "a failed slice decay must not silently return as a successful chunk")
post_start = parcel.index("public void postPopulate(")
post_end = parcel.index("public boolean hasCutoutsToward(", post_start)
post = parcel[post_start:post_end]
must("boolean decayComplete" not in post and "decayComplete =" not in post,
     "remove the old best-effort finalization flag that allowed outer completion")

urban = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/UrbanGrid.java")
must("plannedRoads.roadTypeAt(chunk.getX(), chunk.getZ()) != null" in urban
     and "Planned road/highway cell has no parcel" in urban,
     "an immutable planned road cell with no owning parcel must not be silently completed")

slice_start = parcel.index("public void populate(")
slice_end = parcel.index("private boolean isEligiblePopulationBuild(", slice_start)
slice_populate = parcel[slice_start:slice_end]
post_start = parcel.index("public void postPopulate(")
post_end = parcel.index("public boolean hasCutoutsToward(", post_start)
slice_post = parcel[post_start:post_end]
must("Schematic parcel received chunk outside its declared footprint" in slice_populate
     and "Schematic post-population received chunk outside its declared footprint" in slice_post
     and "Schematic slice reached post-population without a successful paste" in slice_post,
     "invalid or never-pasted multi-chunk slices must not silently complete")

# Road-like parcels may become branch-ready only after an actual successful
# schematic paste (or the bridge's deliberate procedural deck fallback).
must("if (this.isPopulated()) return;" in highway
     and "if (!this.findAndPlaceClip(generator, chunk, type))" in highway
     and "return true;" in highway,
     "highways must reject empty selection and only publish success after paste")
must("if (this.isPopulated()) return;" in road
     and "No road schematic could be selected" in road,
     "roads must not mark an unpainted road parcel populated")
must("if (this.isPopulated()) return;" in bridge
     and "Cannot populate bridge parcel without an initialized world" in bridge,
     "bridge retries must be idempotent and null-world failures must be visible")

# Runtime failures in either populate or postPopulate are durably queued before
# ChunkPopulationFlags can publish a completed state.
populate_start = generator.index("private boolean populateComplete(")
populate_end = generator.index("private void reportPending()", populate_start)
populate = generator[populate_start:populate_end]
must("catch (RuntimeException failure)" in populate
     and "this.deferFailed(chunk, failure);" in populate
     and "return false;" in populate,
     "failed population passes must be retained and reported as incomplete")

defer_start = generator.index("private void deferFailed(")
defer_end = generator.index("/**\n       * Stages one durable job", defer_start)
defer_failed = generator[defer_start:defer_end]
must("this.deferred.enqueue(chunk.getX(), chunk.getZ())" in defer_failed
     and "this.scheduleDrain();" in defer_failed,
     "failed chunks must enter the durable retry spool and wake its drain")
must("ChunkPopulationFlags.finish(chunk, MetropolisGenerator.this.chunkPopulationCompleteKey,"
     in populate and "populationSucceeded);" in populate,
     "completion flag must remain tied to the actual successful full pass")

# Branch growth remains downstream of successful chunk completion, and the
# disk queue retains at-least-once jobs through retry rather than acknowledging.
must("ChunkPopulationFlags.isComplete" in read("src/main/java/ch/k42/metropolis/grid/urbanGrid/provider/BranchGrowthDrain.java")
     and "notifyChunkPopulationComplete" in flags,
     "population completion must continue to wake exact dependent branch jobs")
must("Files.deleteIfExists(retryMarker(record))" in drain
     and "Files.deleteIfExists(record)" in drain
     and "public synchronized void retry(" in drain,
     "the durable job marker must survive failed attempts and only be removed on complete")

print("PASS R49 population integrity: WorldEdit failures propagate, building slices fail closed, road/highway/bridge parcels cannot false-complete, failed chunk passes durably retry, branch readiness remains completion-gated")
