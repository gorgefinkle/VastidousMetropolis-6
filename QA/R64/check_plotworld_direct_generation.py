#!/usr/bin/env python3
from pathlib import Path
import re

ROOT = Path(__file__).resolve().parents[2]

def read(path: str) -> str:
    return (ROOT / path).read_text(encoding="utf-8")

def must(condition: bool, message: str) -> None:
    if not condition:
        raise AssertionError(message)

pom = read("pom.xml")
plugin_yml = read("src/main/resources/plugin.yml")
metro = read("src/main/java/ch/k42/metropolis/commands/CommandMetro.java")
plotsquared = read("src/main/java/ch/k42/metropolis/commands/PlotSquaredPlotworld.java")
generator = read("src/main/java/ch/k42/metropolis/commands/PlotworldChunkGenerator.java")
mask = read("src/main/java/ch/k42/metropolis/commands/PlotworldTerrainMask.java")
plot_editor = read("src/main/java/ch/k42/metropolis/commands/CommandMetroPlot.java")
plugin = read("src/main/java/ch/k42/metropolis/plugin/MetropolisPlugin.java")

# Revision identity. This baseline audit is intentionally reusable by
# follow-on revisions that retain the R64 PlotWorld implementation.
version_match = re.search(r"<version>(R\d+)</version>", pom)
must(version_match is not None, "Maven project version must use the Rxx revision format")
revision = version_match.group(1)
must(f"<finalName>Metropolis_{revision}_DEV</finalName>" in pom,
     f"Maven must produce the jar name for {revision}")
must(f"version: {revision}" in plugin_yml,
     f"plugin.yml must identify {revision}")

# Schematic-first, full finite-grid plan.
must("readPlotMetadata" in metro and "SchematicPlotLayout().plan(requests)" in metro,
     "schematics must be measured and laid out before world generation")
must("PlotworldTerrainMask.fromPlan(plan).save" in plotsquared,
     "the topology mask must be persisted before the world is created")
must("mergedEastEdges" in mask and "mergedSouthEdges" in mask
     and "isMergedSouthEastCorner" in mask,
     "the per-asset east/south/corner merge topology must be persisted")

# Full grid generated in final state, directly and asynchronously.
must("PlotSquaredPlotworld.allGridChunks(plotArea)" in metro,
     "the entire finite grid must be enumerated before paste begins")
must("world.getChunkAtAsync(chunkX, chunkZ, true, false)" in metro,
     "grid chunks must use Paper's asynchronous generation API")
must("validateChunkSliceCoverage" in metro,
     "every schematic chunk/height atom must be covered exactly once")
must("removeInternalRoads" not in metro and "processMergedRoadCleanup" not in metro,
     "the old post-generation merge-road cleanup queue must not be used")
must("verifyDirectGridChunk" in metro and "verifySelectiveSubstrate" in metro,
     "the completed direct grid must be checked before any schematic paste")
must("disableAugmentedGenerator" in plotsquared and "BukkitAugmentedGenerator" in plotsquared,
     "PlotSquared's clear-and-repaint augmenter must be explicitly removed")
must("disableAugmentedGenerator(event.getWorld())" in plugin,
     "the augmenter must also be removed during subsequent PlotWorld world loads")

# Surface and substrate contract.
must("Material.GRASS_BLOCK" in generator,
     "plot surfaces must be grass")
must("private static final int STONE_DEPTH = 200" in generator
     and "floorY - 3" in generator
     and "Material.DIRT" in generator,
     "ordinary claimable plots must use 3 dirt layers and up to 200 stone layers")
if revision in {"R69", "R70", "R71"}:
    must("NON_PLOT_SURFACE = Material.GRAY_CONCRETE" in generator
         and "Material.LIGHT_GRAY_CONCRETE" not in generator
         and "stripe(" not in generator,
         f"{revision} non-plot ground must be one uniform gray-concrete surface")
    must('area.ROAD_BLOCK = new BlockBucket("minecraft:gray_concrete")' in plotsquared,
         f"PlotSquared's native road surface must match {revision}'s uniform gray concrete")
else:
    must("Material.GRAY_CONCRETE" in generator
         and "Material.LIGHT_GRAY_CONCRETE" in generator,
         "roads must use the historical grey-concrete stripe palette")
if revision == "R69":
    must('area.WALL_BLOCK = new BlockBucket("minecraft:sandstone_slab")' in plotsquared
         and 'area.CLAIMED_WALL_BLOCK = new BlockBucket("minecraft:resin_brick_slab")' in plotsquared
         and "Material.RESIN_BRICK_SLAB" in generator,
         "R69 legacy border material contract must remain internally consistent")
elif revision in {"R70", "R71"}:
    must('area.WALL_BLOCK = new BlockBucket("minecraft:sandstone_slab")' in plotsquared
         and 'area.CLAIMED_WALL_BLOCK = new BlockBucket("minecraft:smooth_stone_slab")' in plotsquared
         and "Material.RESIN_BRICK_SLAB" in generator
         and "topology.isReservedCell(cellX, cellZ)" in generator,
         "R70 must keep sandstone for unclaimed, smooth stone for ordinary claimed plots, and resin only for schematic borders")
else:
    must('area.WALL_BLOCK = new BlockBucket("minecraft:sandstone_slab")' in plotsquared
         and 'area.CLAIMED_WALL_BLOCK = new BlockBucket("minecraft:smooth_stone_slab")' in plotsquared,
         "unclaimed borders must be sandstone slabs and claimed/reserved borders smooth-stone slabs")
if revision == "R71":
    must("Material.CRIMSON_SLAB" in plot_editor
         and "Material.BIRCH_SLAB" in plot_editor
         and "Material.WARPED_SLAB" in plot_editor
         and "onClaimBorderCutoutToggle" in plot_editor,
         "R71 cutout markers must reuse the same outer border slabs with START/MIDDLE/END colours")
else:
    must("Material.STONE_SLAB" in plot_editor and "onClaimBorderCutoutToggle" in plot_editor,
         "raw stone slabs must be the interactive cutout marker on an owned claimed plot boundary")

# MegaMall source-content audit. Empty source chunk columns are diagnostic,
# never silently reclassified as successful populated sections.
must("auditSourceChunkOccupancy" in metro and "emptyDestinationChunkColumns" in metro
     and "megamall" in metro,
     "MegaMall must be audited for completely empty source chunk columns before paste")
must("SourceOccupancyAudit" in metro,
     "the MegaMall source occupancy result must be retained through the paste step")

if revision == "R69":
    print("PASS R69 direct PlotWorld audit: schematic-aware merge topology, full async grid, exact slice coverage, "
          "grass/3 dirt/200 stone, uniform concrete roads, sandstone/resin borders, cutout lifecycle, MegaMall occupancy diagnostics")
elif revision in {"R70", "R71"}:
    print(f"PASS {revision} direct PlotWorld audit: schematic-aware merge topology, full async grid, exact slice coverage, "
          "grass/3 dirt/200 stone, uniform concrete roads, sandstone/smooth-stone/resin border roles, cutout lifecycle, MegaMall occupancy diagnostics")
else:
    print("PASS R64 direct PlotWorld audit: schematic-aware merge topology, full async grid, exact slice coverage, "
          "grass/3 dirt/200 stone, grey roads, sandstone/smooth-stone borders, raw-stone cutouts, MegaMall occupancy diagnostics")
