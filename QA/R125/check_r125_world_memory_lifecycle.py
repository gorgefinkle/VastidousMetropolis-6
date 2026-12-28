#!/usr/bin/env python3
"""R125 carried-forward world-memory audit: world memory ownership, bounded memo caches and lifecycle."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]

def read(path: str) -> str:
    return (ROOT / path).read_text(encoding="utf-8")

def method_body(source: str, signature: str) -> str:
    start = source.index(signature)
    brace = source.index("{", start)
    depth = 0
    for i in range(brace, len(source)):
        if source[i] == "{":
            depth += 1
        elif source[i] == "}":
            depth -= 1
            if depth == 0:
                return source[brace + 1:i]
    raise AssertionError(f"unterminated method: {signature}")

parcels = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/PlacedParcels.java")
cutout_mask = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/ParcelCutoutDirectionMask.java")
clipboard_parcel = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/ClipboardParcel.java")
overflow = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/SchematicOverflowDrain.java")
flags = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/provider/ChunkPopulationFlags.java")
queue = read("src/main/java/ch/k42/metropolis/generator/PlacementWorkQueue.java")
grid_provider = read("src/main/java/ch/k42/metropolis/grid/common/GridProvider.java")
highway = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/highway/HighwayNetwork.java")
world_layout = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/layout/WorldLayout.java")
world_layouts = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/layout/WorldLayouts.java")
city_layouts = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/layout/CityLayouts.java")
city_layout = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/layout/CityLayout.java")
water_fields = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/layout/WaterFields.java")
water_field = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/layout/WaterField.java")
city_routes = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/CityStreetRouteIndex.java")
wilderness_profile = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/forest/WildernessTerrainProfile.java")
failure_log = read("src/main/java/ch/k42/metropolis/generator/PopulationFailureLog.java")
world_lifecycle = read("src/main/java/ch/k42/metropolis/plugin/WorldCacheLifecycle.java")
plugin = read("src/main/java/ch/k42/metropolis/plugin/MetropolisPlugin.java")
chunky = read("src/main/java/ch/k42/metropolis/generator/ChunkyMemoryValve.java")
block_plans = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/districts/BlockPlans.java")
farm_bridge = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/farm/FarmCacheLifecycle.java")
farm_layout = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/farm/FarmLayout.java")
farm_roads = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/farm/FarmRoads.java")
wild_decor = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/forest/WildDecor.java")
biome_ecology = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/forest/BiomeEcology.java")
wild_features = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/wild/WildernessFeatures.java")
file_clipboard = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/clipboard/FileClipboard.java")
lod_sync = read("src/main/java/ch/k42/metropolis/generator/LodCompletionSync.java")
backoff = read("src/main/java/ch/k42/metropolis/generator/DeferredFailureBackoff.java")
pom = read("pom.xml")
descriptor = read("src/main/resources/plugin.yml")

# Completion registry: durable PDC records and bounded coordinate descriptors,
# never Parcel/UrbanGrid object roots.
assert "Map<Long, Parcel> finished" not in parcels
assert "Map<Long, OceanPortParcel>" not in parcels
assert "finishedPorts" not in parcels and "connectedPorts" not in parcels
assert "Set<String> cut" not in parcels
assert "record FinishedMarker(ParcelKind kind, int anchorX, int anchorZ)" in parcels
assert "ConcurrentHashMap<Long, FinishedMarker> finished" in parcels
assert "MARKER_CACHE_LIMIT = 131_072" in parcels
assert "parcel-completion-kind-v1" in parcels
assert "parcel-completion-anchor-x-v1" in parcels
assert "parcel-cutout-complete-mask-v1" in parcels
assert "ParcelCutoutDirectionMask.fromAdjacentChunks(" in parcels
assert "ParcelCutoutDirectionMask.withDirection(" in parcels
assert "ParcelCutoutDirectionMask.contains(" in parcels
assert "static boolean contains(int mask, int directionBit)" in cutout_mask
assert "static int withDirection(int mask, int directionBit)" in cutout_mask
assert "parcel-port-road-x-v1" in parcels and "parcel-port-road-z-v1" in parcels
assert "parcel-port-approach-complete-v1" in parcels
# Overflow jobs are coordinate-only; per-target PDC markers reconcile
# outstanding slice counts after a GridProvider tile is evicted and rebuilt.
assert "schematic-overflow-callback-v1" in clipboard_parcel
assert "overflowCallbackComplete(" in clipboard_parcel
assert "reconcileOutstandingOverflow(int unresolvedSlices, MetropolisGenerator generator)" in clipboard_parcel
assert "scope.countUncompleted(key.rootX, key.rootZ)" in overflow
assert "ClipboardParcel.overflowCallbackComplete(world, job.key.x, job.key.z" in overflow
assert "ClipboardParcel.overflowCallbackComplete(world, key.x, key.z" in overflow
assert "ClipboardParcel building;" not in overflow and "FileClipboard file;" not in overflow
job_section = overflow[overflow.index("private static final class Job"): ]
job_fields = job_section[job_section.index("final Scope scope;"):job_section.index("Job(Scope scope")]
assert "ClipboardParcel" not in job_fields and "FileClipboard" not in job_fields and "Parcel " not in job_fields

# Branch work keeps only a stable tile/parcel key and support/paint payload.
normal = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/provider/DecayProviderNormal.java")
branch_drain = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/provider/BranchGrowthDrain.java")
assert "record BuildKey(int tileX, int tileZ, int chunkX, int chunkZ)" in normal
assert "Map<BuildKey, PendingBuild>" in normal
assert "private void flushBuildNow(BuildKey key, PendingBuild pending)" in normal
assert "UrbanGrid grid;" not in normal
assert "pending.grid" not in normal and "acc.grid" not in normal
assert "new BranchWork(owner, key, acc)" in branch_drain
branch_work = branch_drain[branch_drain.index("private static final class BranchWork"): ]
branch_fields = branch_work[:branch_work.index("BranchWork(Object owner")]
assert "Parcel" not in branch_fields and "Object build" not in branch_fields and "UrbanGrid" not in branch_fields
assert "pendingField" not in branch_drain

assert "SpatialCache.prune(" in method_body(parcels, "private void rememberFinished(")
assert "PersistentDataType.BYTE" in method_body(parcels, "private void markCutoutComplete(")

# Queue payloads are coordinate-only; actual parcel objects are resolved
# after population dependencies are satisfied, at drain time.
for signature in (
    "private final class ParcelCutoutWork implements PlacementWorkQueue.Work",
    "private final class PortApproachWork implements PlacementWorkQueue.Work",
):
    body = parcels[parcels.index(signature):]
    fields = body[:body.index("        @Override")]
    assert "Parcel " not in fields and "StreetParcel " not in fields
    assert "UrbanGrid" not in fields
assert "parcelAt(generator, buildingAnchorX, buildingAnchorZ)" in parcels
assert "parcelAt(generator, roadX, roadZ)" in parcels
assert "PlacementWorkQueue.ensure(" in method_body(parcels, "private void ensureCutoutWork(")
assert "PlacementWorkQueue.ensure(" in method_body(parcels, "private void ensurePortWork(")
assert "pendingCutoutWork.clear()" in method_body(parcels, "public static void shutdownNow(")
assert "pendingPortWork.clear()" in method_body(parcels, "public static void shutdownNow(")
resume = method_body(parcels, "public void resumePendingPlacementWork(")
assert "loadedStateRehydrated" in resume
assert "world.getLoadedChunks()" in resume
assert "onChunkLoaded(chunk.getX(), chunk.getZ(), generator)" in resume
assert "ensurePortWork(work)" in resume and "ensureCutoutWork(work)" in resume

# Rebuild reciprocal cutout work from deterministic plans after restart.
adjacent = method_body(parcels, "public boolean areAdjacentCutoutsComplete(")
assert "parcelAt(generator" in adjacent
assert "cutOnce(" in adjacent
assert "isCutoutComplete(" in adjacent
# Both related chunks must have completed population before any cutout is applied.
cutout_class = parcels[parcels.index("private final class ParcelCutoutWork"): ]
drain = method_body(cutout_class, "public PlacementWorkQueue.Result drain()")
assert "isPopulationComplete(world, roadX, roadZ)" in drain
assert "isPopulationComplete(world, buildingChunkX, buildingChunkZ)" in drain
assert "markCutoutComplete(" in drain

# Exact chunk-ready signals release every shared dependency job, not just branches.
assert "PlacementWorkQueue.dependencyCompleted(chunk.getWorld(), chunk.getX(), chunk.getZ())" in flags
assert "PlacementWorkQueue.dependencyCompleted(chunk.getWorld(), chunk.getX(), chunk.getZ())" in method_body(flags, "public static boolean finish(")

# Tile cache is bounded and explicitly clearable.
assert ".maximumSize(budgetedCacheLimit())" in grid_provider
assert "private static long budgetedCacheLimit()" in grid_provider
assert "public void clearCachedGrids()" in grid_provider
assert "this.grids.invalidateAll()" in method_body(grid_provider, "public void clearCachedGrids()")

# Recomputable highway memo tables are all bounded; Link equality uses stable
# city coordinates, not object identity after LRU eviction.
for item in ("CITY_CACHE_LIMIT = 8192", "LINK_CACHE_LIMIT = 16384", "DECISION_CACHE_LIMIT = 32768"):
    assert item in highway
assert "candidateMemo" in highway and "candidateKnown" not in highway
assert "removeEldestEntry" in highway
assert "sameCity(link.from, city)" in highway and "sameCity(link.to, city)" in highway
assert "linkKey(rival.from, rival.to) != linkKey(link.from, link.to)" in highway
assert "linkKey(extra.from, extra.to) == requestedKey" in highway
assert "rival != link" not in highway and "extras.get(i) == requested" not in highway

# Seed-level CityLayouts and per-seed CityLayout memo tables are bounded.
assert "MAX_SEED_LAYOUTS = 64" in city_layouts
assert "removeEldestEntry" in city_layouts
assert "public static synchronized void clearAll()" in city_layouts
assert "MAX_CACHED_CITY_LAYOUTS = 2048" in city_layout
assert "removeEldestEntry" in city_layout
assert "cachedLayoutCount()" in city_layout
assert "CityLayouts.clearAll()" in world_lifecycle

# WorldLayout's conflict memo, compact cell-owner hints, and live Domain graph
# are bounded. Completed domains are restored from fingerprinted disk records.
assert "CONFLICT_CACHE_LIMIT = 65_536" in world_layout
assert "removeEldestEntry" in world_layout
assert "CELL_OWNER_CACHE_LIMIT = 16_384" in world_layout
assert "Map<Long, Long> cellOwners" in world_layout
assert "DOMAIN_CACHE_LIMIT = 96" in world_layout
assert "DOMAIN_CACHE_BYTES_LIMIT = 48L * 1024L * 1024L" in world_layout
assert "domainsByKey" in world_layout and "WorldLayoutDomainStore" in world_layout
assert "setSnapshotDirectory" in world_layout
assert "byCell" not in world_layout and "byId" not in world_layout
assert "byCell.clear()" not in world_lifecycle and "byId.clear()" not in world_lifecycle

# Additional coordinate caches are bounded or prune to a lower watermark.
assert "CACHE_LIMIT = 256" in city_routes
assert "SpatialCache.prune(" in city_routes
assert "MAX_OCCURRENCE_KEYS = 16_384" in failure_log
assert "SpatialCache.prune(" in failure_log
assert "SpatialCache.prune(this.heightCache, 131072, 98_304)" in wilderness_profile
assert "baseZoneCache" in water_field and "32768" in water_field
assert "creekLatticeCache" in water_field and "8192" in water_field
assert "interfluveCache" in water_field and "32768" in water_field
assert "private final Map<Long, Kind> zoneCache" not in water_field

# Bounded caches holding object graphs are cleared on shutdown as well.
assert "public static void clearCache()" in block_plans
assert "public static synchronized void clearCache()" in farm_layout
assert "public static void clearCache()" in farm_roads
assert "FarmLayout.clearCache()" in farm_bridge and "FarmRoads.clearCache()" in farm_bridge
assert "public static void clearCache()" in wild_decor
assert "public static void clearCaches()" in biome_ecology
assert "public static synchronized void clearAll()" in wild_features
assert "deferredSources.clear()" in file_clipboard
assert "public static void shutdownNow(Plugin metropolis)" in lod_sync
assert "pending.remove(event.getWorld())" in lod_sync
assert "public static void clearAll()" in backoff

# Lifecycle runs only after durable population records are saved.
save_at = plugin.index("generator.saveDeferredQueue();")
tile_clear_at = plugin.index("generator.getGridProvider().clearCachedGrids();")
lifecycle_at = plugin.index("WorldCacheLifecycle.shutdownNow(this);")
assert save_at < tile_clear_at < lifecycle_at
for token in (
    "PlacementWorkQueue.shutdownNow(plugin)", "PlacedParcels.shutdownNow(plugin)",
    "LodCompletionSync.shutdownNow(plugin)", "ChunkyMemoryValve.shutdownNow()",
    "PopulationFailureLog.clearOccurrenceCounts()", "BlockPlans.clearCache()",
    "FarmCacheLifecycle.clearAll()", "WildDecor.clearCache()", "BiomeEcology.clearCaches()",
    "CityLayouts.clearAll()", "WorldLayouts.clearAll()", "HighwayNetworks.clearAll()", "WaterFields.clearAll()",
    "UrbanGrid.clearStaticProviders()", "FileClipboard.clearCache()",
):
    assert token in world_lifecycle

# One new Java 25 release identity; no earlier-revision JAR may be emitted.
assert "<version>R125</version>" in pom
assert "<finalName>Metropolis_R125_DEV</finalName>" in pom
assert "<maven.compiler.release>25</maven.compiler.release>" in pom
assert "version: R125" in descriptor
assert "Metropolis_R121_DEV.jar" not in pom and "Metropolis_R122_DEV.jar" not in pom

# Runtime diagnostic still reports the canonical graph and current bounded caches.
assert "layoutCells=" in chunky and "layoutDomains=" in chunky
assert "highwayCandidateMemos=" in chunky and "parcelMarkers=" in chunky
assert "pendingCutouts=" in chunky and "pendingPorts=" in chunky

print("R125 world-memory lifecycle, bounded caches, and durable parcel-state audit: PASS")
