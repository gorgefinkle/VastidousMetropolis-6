#!/usr/bin/env python3
from pathlib import Path
ROOT = Path(__file__).resolve().parents[2]
def read(path):
    return (ROOT / path).read_text(encoding="utf-8")

decay = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/provider/DecayProviderNormal.java")
drain = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/provider/BranchGrowthDrain.java")
flags = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/provider/ChunkPopulationFlags.java")
overflow = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/SchematicOverflowDrain.java")
plugin = read("src/main/java/ch/k42/metropolis/plugin/MetropolisPlugin.java")
signs = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/MunicipalSignPlacer.java")
urban = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/UrbanGrid.java")
plugin_yml = read("src/main/resources/plugin.yml")

expected_versions = (
    "0.1.59-R43-Flag-Driven-Growth-Watchdog-Road-Sign-Fixes-DEV",
    "0.1.60-R44-Morphomos-Corner-Road-Cleanup-DEV",
)
assert any(f"version: {version}" in plugin_yml for version in expected_versions)
for forbidden in ("collectNeighbourhoodWaitCells", "enqueueNeighbourhoodPerimeter",
                  "growthWaitIndex", "ParcelDepth", "GrowthTimeout"):
    assert forbidden not in decay, f"obsolete parcel scan/wait path remains: {forbidden}"

within = decay[decay.index("boolean withinBounds("):decay.index("void placeLeaf(")]
assert "sourceChunk" in within and "isPopulationCompleteNeighbourChunk" in within
assert "point.x < ctx.boundsMinX" in within
assert "point.x > ctx.boundsMaxX" in within
assert "point.y < ctx.boundsMinY" in within
assert "point.z > ctx.boundsMaxZ" in within
assert "sourceChunkMinX" in decay and "sourceChunkMaxZ" in decay
helper = decay[decay.index("private boolean isPopulationCompleteNeighbourChunk"):decay.index("void placeLeaf(")]
assert "ChunkPopulationFlags.isComplete" in helper
assert "grid.peekParcel" not in helper and "grid.getParcel" not in helper
assert "incompleteChunks.add(key)" in helper
assert "neighbourChunkReadiness" in decay
assert "readinessCache.get(key)" in helper
assert "incompleteChunks.contains(key)" in helper
assert "sourceChunkMinX = pending.sourceChunkMinX" in decay
assert "sourceChunkMinX = source.sourceChunkMinX" in decay
assert "build.getChunkSizeX()" in decay and "build.getChunkSizeZ()" in decay
assert "deferForPopulationFlags" in decay
assert "pending.waitingChunks.addAll(chunkKeys)" in decay
assert "notifyChunkPopulationComplete" in flags and "ChunkPopulationFlags.isComplete" in drain
assert "if (!world.isChunkLoaded(chunkX, chunkZ)) return false;" not in helper
assert "boolean loaded = world.isChunkLoaded(chunkX, chunkZ);" in helper
assert "if (!ready) incompleteChunks.add(key);" in helper
assert "getChunkAtAsync" not in decay

assert "SchematicOverflowDrain.shutdownNow();" in plugin
assert "public static void shutdownNow()" in overflow
assert "volatile boolean closed" in overflow
assert "rejectedDuringDisable" in overflow and "rejectedDuringDisable" in drain
assert "closed = true;" in drain

assert "municipal_sign_hitbox_migration_v1" in signs
assert "expandMunicipalSignHitboxes(Chunk chunk, boolean newChunk)" in signs
assert "event.isNewChunk()" in signs

# A bridge crossing is transactional: rejected decks also undo approach roads,
# their creek-ownership markers, and explicit route-side bits.
assert "CreekCrossingRollback" in urban
assert "rollbackRejectedCreekCrossings();" in urban
assert "originalDeckParcels" in urban
assert "originalApproachParcels" in urban
assert "originalRouteSides" in urban
assert "creekApproachCells.remove(key)" in urban
assert "CREEK CROSSING ROLLBACK" in urban
print("R43 source audit PASS: flag-driven growth, shutdown-safe tasks, one-time sign migration, atomic creek rollback")
