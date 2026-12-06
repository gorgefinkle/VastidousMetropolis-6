from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]

def source(path):
    return (ROOT / path).read_text(encoding="utf-8")

def require(condition, message):
    if not condition:
        raise SystemExit("FAIL R73 runtime-safety audit: " + message)

generator = source("src/main/java/ch/k42/metropolis/commands/PlotworldChunkGenerator.java")
stone_policy = source("src/main/java/ch/k42/metropolis/commands/PlotworldStoneDepth.java")
layout = source("src/main/java/ch/k42/metropolis/commands/SchematicPlotLayout.java")
mask = source("src/main/java/ch/k42/metropolis/commands/PlotworldTerrainMask.java")
plotworld = source("src/main/java/ch/k42/metropolis/commands/PlotSquaredPlotworld.java")
clipboard = source("src/main/java/ch/k42/metropolis/grid/urbanGrid/clipboard/FileClipboard.java")
policy = source("src/main/java/ch/k42/metropolis/grid/urbanGrid/clipboard/SpawnerMarkerPolicy.java")
ocean = source("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/OceanParcel.java")
cleanup = source("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/OceanBlockEntityCleanup.java")

require("MAX_DEPTH = 32" in stone_policy, "PlotWorld stone depth must remain capped at 32")
require("PlotworldStoneDepth.effectiveStoneDepth(floorY, minY)" in generator,
        "generator must use the pure bounded depth policy")
require("effectiveStoneDepth(floorY, minY)" in generator, "generator must use the bounded depth calculation")
require("static boolean isWaterSlot(Request request)" in layout, "one canonical boat/water slot predicate must exist")
require("SchematicPlotLayout.isWaterSlot(slot.request)" in mask, "terrain mask must use the canonical water predicate")
require("SchematicPlotLayout.isWaterSlot(reservedSlot.request)" in plotworld,
        "substrate verification must classify water schematic slots separately")
require("reservedFloor != Material.WATER || reservedBelow != Material.WATER" in plotworld,
        "boat cells must be verified as water at and below the surface")
require("SpawnerMarkerPolicy.isSpawnerMarkerName(BukkitAdapter.adapt(type).name())" in clipboard,
        "source collection must accept the shared sponge-marker policy")
require("SpawnerMarkerPolicy.isSpawnerMarkerName(block.getType().name())" in clipboard,
        "spawner restoration must accept both sponge variants")
require('"WET_SPONGE"' in policy and '"SPONGE"' in policy,
        "marker policy must contain both sponge material names")
paint_index = ocean.index("private static void paintWater")
cleanup_index = ocean.index("OceanBlockEntityCleanup.clearColumn", paint_index)
first_write_index = ocean.index("setColumnBlockIfDifferent", paint_index)
require(cleanup_index < first_write_index,
        "pending block entities must be removed before any water-column block write")
require("removeBlockEntity" in cleanup and "net.minecraft.core.BlockPos" in cleanup,
        "Paper LevelChunk pending/live block entity cleanup bridge must be present")
print("PASS R73 runtime safety: 32-layer substrate, boat-water verifier, sponge marker restoration and Paper pending-block-entity cleanup.")
