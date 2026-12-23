#!/usr/bin/env python3
from pathlib import Path

ROOT = Path("src/main/java")

def read(path):
    return (ROOT / path).read_text(encoding="utf-8")

queue = read("ch/k42/metropolis/generator/PlacementWorkQueue.java")
policy = read("ch/k42/metropolis/generator/ChunkyBackpressurePolicy.java")
valve = read("ch/k42/metropolis/generator/ChunkyMemoryValve.java")
generator = read("ch/k42/metropolis/generator/MetropolisGenerator.java")
branch = read("ch/k42/metropolis/grid/urbanGrid/provider/BranchGrowthDrain.java")
decay = read("ch/k42/metropolis/grid/urbanGrid/provider/DecayProviderNormal.java")
metadata = read("ch/k42/metropolis/grid/urbanGrid/clipboard/DeferredSchematicMetadata.java")
overflow = read("ch/k42/metropolis/grid/urbanGrid/parcel/SchematicOverflowDrain.java")
disk = read("ch/k42/metropolis/generator/DiskDeferredChunkQueue.java")

# One shared scheduler with exactly two scheduling deques.
assert queue.count("ArrayDeque<Handle> active") == 1
assert queue.count("ArrayDeque<Handle> waiting") == 1
queue_declarations = [line for line in queue.splitlines() if "ArrayDeque<" in line and "=" in line]
assert len(queue_declarations) == 2, f"expected only the two shared queue declarations, found {queue_declarations}"
assert "waitersByChunk" in queue and "dependencyCompleted" in queue
assert "tickerFailureLogged" in queue
assert "if (ticker != null && !ticker.isCancelled()) return;" in queue
assert "all ACTIVE/WAITING jobs remain retained" in queue

# Producer adapters may retain indexes and disk ledgers, but no private work queues.
for label, source in [
    ("branch adapter", branch),
    ("branch provider", decay),
    ("deferred metadata", metadata),
    ("schematic overflow", overflow),
    ("deferred population ledger", disk),
]:
    assert "ArrayDeque" not in source, f"{label} owns a second in-memory queue"
    assert "PriorityQueue" not in source, f"{label} owns a priority queue"

assert "PlacementWorkQueue.submit" in branch
assert "PlacementWorkQueue.dependencyCompleted" in branch
assert "PlacementWorkQueue.submit" in metadata
assert "PlacementWorkQueue.Result.waitingFor" in metadata
assert "CHUNK_LOAD_TIMEOUT_TICKS = 100L" in metadata
assert "chunkLoadTimeouts" in metadata
assert "source.restoreDeferredMetadata(scope.generator, job)" in metadata
assert metadata.index("source.restoreDeferredMetadata(scope.generator, job)") < metadata.index("Files.delete(path)")

assert "PlacementWorkQueue.submit" in overflow
assert "file.pasteChunk" in overflow
assert "building.overflowCompleted" in overflow
assert "CHUNK_LOAD_TIMEOUT_TICKS = 100L" in overflow
assert "loadTimeouts" in overflow
assert "scope.acknowledge(this)" in overflow

assert "DeferredPopulationWork implements PlacementWorkQueue.Work" in generator
assert "PlacementWorkQueue.submit" in generator
assert "deferred.discover(256)" in generator
assert "this.deferred.isRetryWaiting(chunkX, chunkZ)" in generator
assert "deferred.acknowledge(this.chunkX, this.chunkZ)" in generator
assert "scheduleDrain" not in generator and "drainScheduled" not in generator
assert "deferred.poll(" not in generator and "deferred.complete()" not in generator

assert "discover(int maxRecords)" in disk
assert "acknowledge(int x, int z)" in disk
assert "retry(int x, int z, long delayMillis)" in disk
assert "clearRetry(int x, int z)" in disk

# The final metadata shard must be consumed before the completed-sweep guard.
metadata_next = metadata[metadata.index("private Path nextPath()"):metadata.index("boolean requestLoad(")]
assert metadata_next.index("iterator.hasNext()") < metadata_next.index("closeListing()")
assert metadata_next.index("closeListing()") < metadata_next.index("if (fullSweepComplete) return null;")
assert "fullSweepComplete = true;" in metadata_next

# Chunky is controlled by the aggregate ACTIVE queue only. WAITING is diagnostics.
assert "PlacementWorkQueue.activeCount(world)" in valve
assert "PlacementWorkQueue.waitingCount(world)" in valve
assert "shouldPause(usage, activeQueue)" in valve
assert "canResume(\n                            activeQueue" in valve
assert "WAITING dependencies do not block Chunky" in valve
assert "shouldPause(double currentUsage, int activeQueue, int waitingQueue)" in policy
assert "return shouldPause(currentUsage, activeQueue);" in policy
assert "HARD_PAUSE = 0.92" in policy
assert "SOFT_PAUSE" not in policy

# Creek-origin selection prefers a 20-chunk park-and-ring clearance but retains
# the best valid fallback when no candidate reaches the preference.
river_config = (ROOT / "ch/k42/metropolis/grid/urbanGrid/river/RiverConfig.java").read_text(encoding="utf-8")
plugin_config = (ROOT / "ch/k42/metropolis/plugin/PluginConfig.java").read_text(encoding="utf-8")
config_yml = Path("src/main/resources/config.yml").read_text(encoding="utf-8")
sites = (ROOT / "ch/k42/metropolis/grid/urbanGrid/river/BoundedRiverSites.java").read_text(encoding="utf-8")
assert "creekOriginHighwayClearanceChunks = 20" in river_config
assert "Math.min(32, value)" in river_config
assert "if (creekOriginClearance == 3)" in plugin_config
assert "creekOriginClearance = 20" in plugin_config
assert "cfg.set(pathCreekOriginHighwayClearanceChunks, creekOriginClearance)" in plugin_config
plugin = read("ch/k42/metropolis/plugin/MetropolisPlugin.java")
assert "this.saveConfig();" in plugin
assert "schedulePendingGrowth" not in plugin
assert "onChunkPopulate(ChunkPopulateEvent event)" not in plugin
assert "creekOriginHighwayClearanceChunks: 20" in config_yml
assert "highwayClearanceChunks(bx-1,bz-1,w+2,h+2)" in sites
assert "if(clearance>=preferredClearance)" in sites
assert "if(clearance>bestClearance)" in sites
assert "return bestSite;" in sites

# Residual creek-origin ZONE slivers use the exact ordinary city-ring
# preference, rather than being hard-coded to forest.
layout = read("ch/k42/metropolis/grid/urbanGrid/layout/WorldLayout.java")
urban = read("ch/k42/metropolis/grid/urbanGrid/UrbanGrid.java")
handoff = read("ch/k42/metropolis/grid/urbanGrid/river/BoundedRiverDryHandoff.java")
assert "default ContextType preferredContextAt(int chunkX, int chunkZ)" in layout
assert "public synchronized ContextType preferredContextAt(int x, int z)" in layout
assert "return assigner.preferredContext(chunkX, chunkZ);" in urban
assert "layout.preferredContextAt(x, z)" in urban
assert "new District()" in urban and "district.setRoadSides(false, false, false, false)" in urban
assert "ringContext == ContextType.FARM" in urban
assert "TerrainFallbackParcel" in urban
assert "kind == 3 || kind == 4 && context != null" in handoff
assert "context=layout.preferredContextAt(x,z)" in sites

# Highway joining-road signs use the driver's-right half only. TIN/TINM
# variants must not silently skip all sign placement; the existing X path is
# preserved. The yellow-panel text anchor is tied to the model's actual face.
highway_policy = read("ch/k42/metropolis/grid/urbanGrid/signs/HighwayOverheadSignPolicy.java")
highway_placer = read("ch/k42/metropolis/grid/urbanGrid/signs/HighwayOverheadSignPlacer.java")
sign_layout = read("ch/k42/metropolis/grid/urbanGrid/signs/HighwaySignpostLayout.java")
municipal = read("ch/k42/metropolis/grid/urbanGrid/signs/MunicipalSignPlacer.java")
assert 'name.startsWith("HIGHWAY_TIN_") || name.startsWith("HIGHWAY_TINM_")' in highway_policy
assert "shape == HighwayNetwork.Shape.T" in highway_policy
assert "HighwaySignpostLayout.rightHalfCells()" in highway_placer
assert "HighwaySignpostLayout.rightHalfSignLateral()" in highway_placer
assert "cell.lateral() >= 7" in sign_layout
assert "return 10;" in sign_layout
assert "double faceOffset = 0.428d;" in municipal
assert "STOP_FACE_TEXT_OUTWARD_OFFSET_MODEL_UNITS = 5.0d" in municipal
assert "boardCentreOffset + textOutwardOffset" in municipal
assert "return 1; // one exact highway-sign placement request was accepted by the shared queue" in municipal
assert "int queued = 0;" in highway_placer
assert "queued += metropolis.getMunicipalSignPlacer().placeGeneratedHighwaySign(" in highway_placer
assert "return queued;" in highway_placer

# Municipal signs are placement work too: payload maps are indexes only.
signs = read("ch/k42/metropolis/grid/urbanGrid/signs/MunicipalSignPlacer.java")
plugin_source = read("ch/k42/metropolis/plugin/MetropolisPlugin.java")
assert "public static synchronized void ensureTickers(Plugin plugin)" in queue
submit_existing = queue[queue.index("if (existing != null && !existing.complete)"):queue.index("Handle handle = new Handle", queue.index("if (existing != null && !existing.complete)"))]
assert "scope.ensureTicker()" in submit_existing
wake_method = queue[queue.index("public static synchronized void wake"):queue.index("public static synchronized void dependencyCompleted")]
assert "scope.ensureTicker()" in wake_method
assert "PlacementWorkQueue.ensureTickers(this)" in plugin_source
cutout_source = read("ch/k42/metropolis/grid/urbanGrid/parcel/ClipboardParcel.java")
road_source = read("ch/k42/metropolis/grid/urbanGrid/parcel/RoadParcel.java")

assert "MunicipalSignWork implements PlacementWorkQueue.Work" in signs
assert "PlacementWorkQueue.submit(" in signs
assert "PlacementWorkQueue.Result.waitingFor(" in signs
assert "PlacementWorkQueue.Result.retryAfter(" in signs
assert "PlacementWorkQueue.wake(" in signs
for kind in ["INTERSECTION", "CUTOUT_STOP", "LEGACY_STOP_REPAIR", "HIGHWAY_SIGN"]:
    assert "PendingPlacementKind." + kind in signs, f"missing shared queue adapter for {kind}"
for legacy in [
    "schedulePendingChunk(", "processPendingChunk(", "processPendingChunks(",
    "schedulePendingCutoutStopSigns(", "processPendingCutoutStopSigns(",
    "schedulePendingLegacyStopRepairs(", "processPendingLegacyStopRepairs(",
    "schedulePendingHighwaySign(", "processPendingHighwaySigns("
]:
    assert legacy not in signs, f"independent sign scheduler remains: {legacy}"
assert "new ArrayDeque" not in signs and "new PriorityQueue" not in signs
# The sole remaining one-shot main-thread task removes text for already-exploded
# signs; it does not create or retry placement work.
assert signs.count("Bukkit.getScheduler().runTask(this.plugin") == 1
assert "private void scheduleExplosionCleanup(" in signs
assert "resumePendingPlacementWork()" in signs
assert "municipalSignPlacer.resumePendingPlacementWork()" in plugin_source
# Every map-backed sign payload is registered into the single scheduler, while
# physical removal is strictly after the placement postcondition check.
intersection_remove = signs.index("pendingChunks.remove(key, request)")
intersection_check = signs.index("plannedIntersectionSignPostsComplete(chunk, request.shapes(), request.resolvedPiece())")
assert intersection_check < intersection_remove
cutout_remove = signs.index("pendingCutoutStopSigns.remove(key, request)")
cutout_check = signs.index("stopSignAssemblyComplete(request.world(), request.worldX(), request.worldZ(),")
assert cutout_check < cutout_remove
legacy_remove = signs.index("pendingLegacyStopRepairs.remove(key, request)")
legacy_check = signs.index("stopSignAssemblyComplete(request.world(), request.worldX(), request.worldZ(),",
                           cutout_check + 1)
assert legacy_check < legacy_remove
highway_complete = signs.index("if (labels != 1)")
highway_remove = signs.index("pendingHighwaySigns.remove(key, request)")
assert highway_complete < highway_remove
assert "catch (RuntimeException rejectedSubmission)" in signs
assert "resumePendingPlacementWork()" in signs
# Road completion wakes the exact cutout sign work; cross-chunk anchors are
# represented by both owner-road and anchor-chunk dependencies.
assert "roadChunkFinished(Chunk chunk)" in signs
assert "request.roadChunkX() != chunk.getX()" in signs
assert "request.roadChunkZ() != chunk.getZ()" in signs
assert "roadChunkFinished(chunk)" in road_source
assert "populateCutoutStopSign(" in cutout_source
assert "road.isPostPopulationFinished()" in cutout_source

# Cross-parcel cutouts and ocean-port road approaches are deferred placement
# operations too. Their trigger/index maps are not independent schedulers.
parcels = read("ch/k42/metropolis/grid/urbanGrid/parcel/PlacedParcels.java")
port = read("ch/k42/metropolis/grid/urbanGrid/parcel/OceanPortParcel.java")
assert "ParcelCutoutWork implements PlacementWorkQueue.Work" in parcels
assert "PortApproachWork implements PlacementWorkQueue.Work" in parcels
assert parcels.count("PlacementWorkQueue.submit(") >= 2
assert parcels.count("PlacementWorkQueue.Result.waitingFor(") >= 2
assert "PlacementWorkQueue.Result.retryAfter(" in parcels
assert "PlacementWorkQueue.activate(handle)" in parcels
assert "new ParcelCutoutWork(" in parcels and "new PortApproachWork(" in parcels
assert "pendingCutoutWork" in parcels and "pendingPortWork" in parcels
assert "resumePendingPlacementWork(MetropolisGenerator generator)" in parcels
assert "registerCutoutWork(work)" in parcels and "registerPortWork(work" in parcels
assert "Queue registration retained for retry" in parcels
assert "PlacedParcels.of(generator).resumePendingPlacementWork(generator)" in plugin_source
assert "enqueueCutout(building, road, x, z, generator, true)" in parcels
assert "applyCutout(" not in parcels, "cross-parcel cutout bypasses the shared scheduler"
assert "cutOnce(adjacent, road, nx, nz, generator)" in parcels
assert "cutOnce(parcel, (StreetParcel) adjacent, x, z, generator)" in parcels
assert "portFinished(this," in port
assert "public boolean cutRoadApproach(" in port
assert "if (!port.cutRoadApproach(road, generator))" in parcels
assert parcels.index("port.cutRoadApproach(road, generator)") < parcels.index("connectedPorts.add(roadKey)")
assert parcels.index("clipboard.makeCutoutsToward(road, generator)") < parcels.index("cut.add(pair)")
assert "PlacementWorkQueue.chunkKey(road.getChunkX(), road.getChunkZ())" in parcels

# The only terminal branch removal happens after confirmed paint completion.
assert "this.removePendingBuild(build, pending);" in decay
assert "[BUILD][PAINT-COMPLETE]" in decay
assert "pendingBuilds.remove(build, pending)" in decay

print("R118 two-queue placement and sign-correction invariant audit: PASS")
