#!/usr/bin/env python3
"""R82 contract checks for zero-road PlotSquared bounds, signs, and resizing."""
import json
from pathlib import Path
import re

ROOT = Path(__file__).resolve().parents[2]


def read(path: str) -> str:
    return (ROOT / path).read_text(encoding="utf-8")


def require(condition: bool, message: str) -> None:
    if not condition:
        raise SystemExit("FAIL R82 invariant audit: " + message)


POM = read("pom.xml")
PLUGIN = read("src/main/resources/plugin.yml")
LAYOUT = read("src/main/java/ch/k42/metropolis/commands/SchematicPlotLayout.java")
MASK = read("src/main/java/ch/k42/metropolis/commands/PlotworldTerrainMask.java")
GENERATOR = read("src/main/java/ch/k42/metropolis/commands/PlotworldChunkGenerator.java")
PLOTSQUARED = read("src/main/java/ch/k42/metropolis/commands/PlotSquaredPlotworld.java")
SELECTION = read("src/main/java/ch/k42/metropolis/commands/PlotworldSelectionMarkerService.java")
PLOT_COMMAND = read("src/main/java/ch/k42/metropolis/commands/CommandMetroPlot.java")
METRO_COMMAND = read("src/main/java/ch/k42/metropolis/commands/CommandMetro.java")
SIGNS = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/MunicipalSignPlacer.java")
INDEX = read("src/main/java/ch/k42/metropolis/commands/PlotworldPlotIndex.java")

require("<version>R82</version>" in POM, "Maven artifact must identify as R82")
require("<finalName>Metropolis_R82_DEV</finalName>" in POM, "JAR final name must be versioned R82")
require("version: R82" in PLUGIN, "plugin.yml must identify as R82")
require("api-version: '26.2'" in PLUGIN, "Paper API version must remain 26.2")

# No native PlotSquared road cell may return: the plot and concrete plotfloor
# are both explicit 16x16 cells managed by the immutable topology.
require("PLOT_WIDTH_BLOCKS = 16" in LAYOUT
        and "ROAD_WIDTH_BLOCKS = 0" in LAYOUT
        and "PLOT_PERIOD_BLOCKS = 16" in LAYOUT,
        "layout must retain one-chunk plots and zero native PlotSquared roads")
require("PLOT_BLOCKS = 16" in PLOTSQUARED
        and "ROAD_BLOCKS = 0" in PLOTSQUARED
        and "areaPath + \".road.width\", ROAD_BLOCKS" in PLOTSQUARED,
        "PlotSquared area must also persist ROAD_WIDTH=0")
require("List<Cell> unclaimedCells" in LAYOUT and "unclaimedCells.add(key)" in LAYOUT,
        "the plan must explicitly allocate genuine empty grass plots")
require("separatorCells.add(neighbour)" in LAYOUT
        and "for (int dz = -1; dz <= 1; dz++)" in LAYOUT,
        "every grass plot and schematic footprint must have an eight-cell plotfloor collar")
require("occupied != totalGridCells" in LAYOUT,
        "every finite cell must be classified as schematic, claimable grass, or concrete plotfloor")
require("new RectItem(entry.getKey(), familyWidth, familyDepth, family)" in LAYOUT
        and "new RectItem(cluster.key, cluster.width, cluster.depth, cluster)" in LAYOUT,
        "packing tiers must carry the source's single gutter forward without adding second or third concrete chunks")
require('FILE_NAME = "plotworld-topology-v5.bin"' in MASK
        and "FORMAT_VERSION = 5" in MASK,
        "the changed complete topology must have a new persisted mask version")
require("isPlotCell(int cellX, int cellZ)" in MASK,
        "the generator must distinguish all plot cells from protected plotfloor cells")
require("isSeparatorCell(chunkX, chunkZ)" in GENERATOR
        and "Material.GRAY_CONCRETE" in GENERATOR
        and "drawPlotPerimeter" in GENERATOR
        and "indicatorSlabForPlot" in GENERATOR,
        "plotfloor must remain complete gray concrete with type-specific indicator edging")
require("topology.isPlotCell(chunkX - 1, chunkZ - 1)" in GENERATOR
        and "topology.isPlotCell(chunkX + 1, chunkZ + 1)" in GENERATOR,
        "diagonal slab caps must close all plotfloor border corners")
require("handle.plan.unclaimedCells.get(i)" in PLOTSQUARED
        and "complete eight-cell concrete buffer" in PLOTSQUARED,
        "runtime verification must inspect every claimable grass plot and all eight buffer cells")
require("ServerPlotFlag.SERVER_PLOT_TRUE" in PLOTSQUARED
        and "DBFunc.SERVER" in PLOTSQUARED,
        "all concrete plotfloor cells must be protected as server-owned P2 plots")

# POS1/POS2 are small spectral visual markers with non-physical interaction
# hitboxes; relative edits change one axis and cannot leave the plot footprint.
require("BlockDisplay" in SELECTION and "Interaction" in SELECTION
        and "visual.setGlowing(true)" in SELECTION
        and "hitbox.setResponsive(true)" in SELECTION,
        "POS markers must be visual-only glowing displays with non-physical click targets")
require("marker.interaction.teleport(hitboxCenter)" in SELECTION
        and "x < marker.minX" in SELECTION and "z < marker.minZ" in SELECTION,
        "POS movement must remain inside the schematic X/Z footprint")
require('"pos1".equalsIgnoreCase(args[0])' in PLOT_COMMAND
        or '"pos1".equalsIgnoreCase(args[0])' in PLOT_COMMAND.lower(),
        "the POS1 command must be registered")
require('compile("^~([xyz])([+-]' in PLOT_COMMAND
        and "selectionMarkers.move(marker, x, y, z)" in PLOT_COMMAND,
        "relative axis offsets must be parsed and applied to the selected marker")
require("PlotworldSelectionMarkerService" in METRO_COMMAND
        and "selectionMarkers.ensureForPlacedSchematic" in METRO_COMMAND,
        "each placed schematic must get default POS1/POS2 markers")
require("copy.setCopyingEntities(false)" in PLOT_COMMAND,
        "POS marker entities must never enter a saved schematic clipboard")
require("PlotworldPlotIndex.at(player.getWorld(), player.getLocation())" in PLOT_COMMAND
        and "Automatically selected schematic plot" in PLOT_COMMAND,
        "operators standing in an indexed schematic must not need /metroplot select")
require("if (player.isOp()) return true;" in PLOT_COMMAND,
        "operators must be able to edit server-owned schematic cutout borders")

# Signed resizing must alter P2 merge ownership, not just the editor selection.
require("chunks == 0 || chunks == Integer.MIN_VALUE" in PLOT_COMMAND
        and "Math.abs((long) chunks) > 250_000L" in PLOT_COMMAND
        and "boolean shrinking = chunks < 0" in PLOT_COMMAND
        and "cells >= currentWidth" in PLOT_COMMAND
        and "cells >= currentDepth" in PLOT_COMMAND,
        "resize must accept affordable signed whole-chunk values without an arbitrary +/-32 cap, while retaining one chunk")
require("shrinkClaimToPlotfloor(" in PLOT_COMMAND
        and "preflightExpansion(" in PLOT_COMMAND
        and "reserveNewClaimBuffer(" in PLOT_COMMAND,
        "both shrink and growth paths must preserve protected plotfloor buffers")
require("plot.setMerged(directionValue, false)" in PLOT_COMMAND
        and "neighbour.setMerged(directionValue.opposite(), false)" in PLOT_COMMAND
        and "old.unclaim()" in PLOT_COMMAND,
        "shrinking must disconnect and release exactly the removed P2 cells")

# Both horizontal and vertical expansion paths must use the current PlotArea
# after releasing a server-owned separator through PlotSquared's own unclaim
# lifecycle. A stale four-argument invocation does not compile.
require(PLOT_COMMAND.count("mergeAddedCell(player, world, area, inner, added);") == 2,
        "all four-direction expansion paths must pass PlotArea to the merge helper")

require("added.unclaim()" in PLOT_COMMAND
        and "fillGrassPlotCell(" in PLOT_COMMAND,
        "expansion must consume an empty concrete buffer through P2's claim lifecycle")
require("paintPlotfloorCell(" in PLOT_COMMAND
        and "Material.RESIN_BRICK_SLAB" in PLOT_COMMAND,
        "resize must rebuild concrete floors and resin edging around the new claim")

# R82 must be sign-post-only. No chunk-block scan, authored pillar detection,
# marker-sign conversion, or chunk-load placement pass is permitted.
for forbidden in ("findPillarCandidates", "PillarCandidate", "nearestUnusedPillar",
                  "COBBLESTONE_WALL", "NETHER_BRICK_FENCE", "replaceMarkedSignBlocks",
                  "ChunkLoadEvent", "findRoadSurface", "METRO_SIGN_ROAD_V1",
                  "METRO_SIGN_HIGHWAY_V1"):
    require(forbidden not in SIGNS,
            "legacy block-scanning / pillar-mounting path remains: " + forbidden)
require("placePlannedIntersectionSignPosts(" in SIGNS
        and "signPlans(" in SIGNS
        and "StreetParcel.ROAD_SURFACE_Y + 1" in SIGNS,
        "sign posts must use fixed road-plan anchors, not world-block discovery")
require("ensureGeneratedPost(" in SIGNS and "spawnAutomaticPost(" in SIGNS,
        "planned intersections must use the generated sign-post assembly")
require("boardSpacing = kind == SignKind.ROAD ? 1 : 2" in SIGNS,
        "street boards are one block tall while highway boards retain their original spacing")
require("STREET_FACE_WIDTH_MODEL_UNITS = 40.0d" in SIGNS
        and "STREET_FACE_HEIGHT_MODEL_UNITS = 10.75d" in SIGNS,
        "street text placement must be driven by the updated 40x10.75 Blockbench face panel")
require("STREET_TEXT_LINE_WIDTH =" in SIGNS
        and "STREET_FACE_WIDTH_MODEL_UNITS / TEXT_SCALE" in SIGNS
        and "STREET_TEXT_MAX_LINES =" in SIGNS
        and "STREET_FACE_HEIGHT_MODEL_UNITS /" in SIGNS,
        "street text wrapping and scale must fit the panel's 40x14 model-unit face")
require("lineWidth = street ? STREET_TEXT_LINE_WIDTH : HIGHWAY_TEXT_LINE_WIDTH" in SIGNS
        and "display.setLineWidth(lineWidth)" in SIGNS,
        "each street-name display must use the panel-fitted width while preserving highway text sizing")
require("double backOffset = LABEL_FACE_OFFSET;" in SIGNS
        and "STREET_FACE_THICKNESS_MODEL_UNITS" not in SIGNS
        and "(street ? -1.0d : 1.0d)" in SIGNS,
        "symmetric front/back street-name labels must use matching clearances after axis rotation")
require("PendingChunk(World world, int chunkX, int chunkZ, RoadShapes shapes)" in SIGNS,
        "deferred CraftEngine readiness must replay the original road plan, not inspect blocks")
require("item_display" in read("src/main/resources/craftengine/metropolis_signs/configuration/blocks/municipal_signs.yml"),
        "sign posts must retain the exact native item-display renderer")
require("HIGHWAY_BLOCK_ID" in SIGNS and "ROAD_BLOCK_ID" in SIGNS,
        "street/highway road types must still select the right CraftEngine sign model")

ROAD_MODEL = json.loads(read("src/main/resources/craftengine/metropolis_signs/assets/metropolis/models/item/road_sign.json"))
road_elements = ROAD_MODEL.get("elements", [])
require(len(road_elements) == 29, "street sign model must preserve all 29 cuboids from the updated user model")
road_min_y = min(element["from"][1] for element in road_elements)
road_max_y = max(element["to"][1] for element in road_elements)
require(road_min_y == 0 and road_max_y == 16,
        "updated street sign geometry must be exactly one block tall (0..16 model units)")
require(ROAD_MODEL.get("textures", {}).get("face") == "minecraft:block/green_concrete"
        and ROAD_MODEL.get("textures", {}).get("frame") == "minecraft:block/iron_block",
        "street sign retains the uploaded green-concrete and iron-block material groups")

require("west != Material.SMOOTH_STONE_SLAB" in PLOTSQUARED
        and "west != Material.RESIN_BRICK_SLAB" in PLOTSQUARED,
        "unclaimed rings must be smooth stone while schematic rings remain resin brick")
print("PASS R82 invariant audit: zero-road P2 grid; concrete buffers and type-specific rings; signed resizing; centred markers; planned two-face signs.")
