#!/usr/bin/env python3
"""R72 acceptance audit: uniform PlotWorld, exact 2D sizing, border cutouts and Blockbench sign geometry."""
from __future__ import annotations

import json
import math
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
POM = (ROOT / "pom.xml").read_text(encoding="utf-8")
PLUGIN = (ROOT / "src/main/resources/plugin.yml").read_text(encoding="utf-8")
LAYOUT = (ROOT / "src/main/java/ch/k42/metropolis/commands/SchematicPlotLayout.java").read_text(encoding="utf-8")
COMMAND_METRO = (ROOT / "src/main/java/ch/k42/metropolis/commands/CommandMetro.java").read_text(encoding="utf-8")
GENERATOR = (ROOT / "src/main/java/ch/k42/metropolis/commands/PlotworldChunkGenerator.java").read_text(encoding="utf-8")
P2 = (ROOT / "src/main/java/ch/k42/metropolis/commands/PlotSquaredPlotworld.java").read_text(encoding="utf-8")
CUTOUT = (ROOT / "src/main/java/ch/k42/metropolis/commands/CutoutMarkerLayout.java").read_text(encoding="utf-8")
METRO = (ROOT / "src/main/java/ch/k42/metropolis/commands/CommandMetro.java").read_text(encoding="utf-8")
SIGN_PLACER = (ROOT / "src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/MunicipalSignPlacer.java").read_text(encoding="utf-8")
SIGN_COMMAND = (ROOT / "src/main/java/ch/k42/metropolis/commands/CommandMetropolisSign.java").read_text(encoding="utf-8")
MAIN = (ROOT / "src/main/java/ch/k42/metropolis/plugin/MetropolisPlugin.java").read_text(encoding="utf-8")
CONTRIBUTION = (ROOT / "src/main/java/ch/k42/metropolis/plugin/CraftEngineContribution.java").read_text(encoding="utf-8")
FARM_LAYOUT = (ROOT / "src/main/java/ch/k42/metropolis/grid/urbanGrid/farm/FarmLayout.java").read_text(encoding="utf-8")
ROAD_ITEM_MODEL = json.loads((ROOT / "src/main/resources/craftengine/metropolis_signs/assets/metropolis/models/item/road_sign.json").read_text(encoding="utf-8"))
HIGHWAY_ITEM_MODEL = json.loads((ROOT / "src/main/resources/craftengine/metropolis_signs/assets/metropolis/models/item/highway_sign.json").read_text(encoding="utf-8"))
SIGNS = (ROOT / "src/main/resources/craftengine/metropolis_signs/configuration/blocks/municipal_signs.yml").read_text(encoding="utf-8")
MODEL = json.loads((ROOT / "src/main/resources/craftengine/metropolis_signs/model/blockbench_sign_geometry.json").read_text(encoding="utf-8"))

def require(condition: bool, message: str) -> None:
    if not condition:
        raise SystemExit("R72 acceptance audit failed: " + message)

def number(value: str) -> float:
    return float(value.strip())

require("<version>R72</version>" in POM, "Maven version is not R72")
require("<finalName>Metropolis_R72_DEV</finalName>" in POM, "JAR finalName is not R72")
require("version: R72" in PLUGIN, "plugin.yml version is not R72")

# /metro plotworld is a two-way toggle: entering stores a safe overworld
# return point; invoking it from PlotWorld returns to that point (or overworld
# spawn when no saved point exists), without changing explicit create/-f flows.
require("if (sender instanceof Player player && isPlotWorld(player.getWorld()))" in COMMAND_METRO
        and "returnPlayerToOverworld(player);" in COMMAND_METRO,
        "the short /metro plotworld command must return players to the overworld when invoked inside PlotWorld")
require("plotworldReturnLocations.put(playerId, player.getLocation().clone())" in COMMAND_METRO
        and "currentWorld.getEnvironment() == World.Environment.NORMAL" in COMMAND_METRO,
        "entering PlotWorld from the overworld must remember the player's exact return location")
require("World.Environment.NORMAL" in COMMAND_METRO
        and "overworld.getSpawnLocation()" in COMMAND_METRO,
        "return fallback must target a loaded overworld, not a hard-coded world name")
require("teleportPlayerToPlotWorld(player, world)" in COMMAND_METRO
        and "private void teleport(CommandSender sender, World world)" in COMMAND_METRO,
        "all normal and deferred -f teleports must use the same return-location capture path")
require('boolean create = "create".equalsIgnoreCase(args[1])' in COMMAND_METRO
        and 'boolean forceTeleport = args.length == 3 && "-f".equalsIgnoreCase(args[2])' in COMMAND_METRO,
        "explicit /metro plotworld create [-f] parsing must remain unchanged")
require("PLOT_WIDTH_BLOCKS = 16" in LAYOUT and "ROAD_WIDTH_BLOCKS = 16" in LAYOUT
        and "PLOT_PERIOD_BLOCKS = PLOT_WIDTH_BLOCKS + ROAD_WIDTH_BLOCKS" in LAYOUT,
        "the 16-block plot / 16-block road cadence changed")
require("dimension % 16 != 0" not in LAYOUT and "Schematic dimensions must be positive" in LAYOUT,
        "the planner must preserve arbitrary exact source dimensions instead of requiring chunk multiples")
require("splitFreeRectangle(free, best.rectangle, allocation)" in LAYOUT
        and "private static void splitFreeRectangle" in LAYOUT,
        "the layout is not using the deterministic 2D rectangle packer")
require("private static void splitFreeRectangles" not in LAYOUT
        and "pruneFreeRectangles" not in LAYOUT,
        "the packer retained the overlapping free-space / quadratic prune path")
require("adjacencyPenalty" in LAYOUT and "groupingKey" in LAYOUT,
        "category grouping is not a soft placement preference")
require("private static int requiredCells" in LAYOUT and "PLOT_PERIOD_BLOCKS - 1L" in LAYOUT,
        "the minimum exact P2 merge formula is missing")
require("int reserveX = cellsX;" in LAYOUT and "int reserveZ = cellsZ;" in LAYOUT
        and "Math.addExact(cellsX, 1)" not in LAYOUT and "Math.addExact(cellsZ, 1)" not in LAYOUT,
        "no extra P2 plot cell may be reserved around each schematic; only the native 16-block road is the walkway")
require("other.plotX + other.plotWidth == slot.plotX" in P2
        and "slot.plotX + slot.plotWidth == other.plotX" in P2
        and "other.plotZ + other.plotLength == slot.plotZ" in P2
        and "slot.plotZ + slot.plotLength == other.plotZ" in P2,
        "neighbor alignment must recognize directly adjacent merged plots with no extra cell between")

# Ground is uniform across every non-plot road and intersection tile.
require("NON_PLOT_SURFACE = Material.GRAY_CONCRETE" in GENERATOR,
        "non-plot ground is not one gray-concrete material")
require("ROAD_LIGHT" not in GENERATOR and "ROAD_DARK" not in GENERATOR and "stripe(" not in GENERATOR,
        "old striped/checker ground generation remains")
for method in ("generateEastRoadChunk", "generateSouthRoadChunk", "generateRoadIntersection"):
    start = GENERATOR.index("private void " + method)
    end = GENERATOR.find("\n    private ", start + 20)
    body = GENERATOR[start:end if end >= 0 else len(GENERATOR)]
    require("NON_PLOT_SURFACE" in body, method + " does not paint the same uniform surface")
require("Material.RESIN_BRICK_SLAB" in GENERATOR
        and "topology.isReservedCell(cellX, cellZ)" in GENERATOR
        and "Material.SANDSTONE_SLAB" in GENERATOR,
        "only server-reserved schematic perimeters use resin; ordinary unclaimed borders remain sandstone")
require('area.WALL_BLOCK = new BlockBucket("minecraft:sandstone_slab")' in P2
        and 'area.CLAIMED_WALL_BLOCK = new BlockBucket("minecraft:smooth_stone_slab")' in P2,
        "PlotSquared must retain sandstone for unclaimed borders and smooth-stone slabs for ordinary player-claimed plots")
require("reservedWall != Material.RESIN_BRICK_SLAB" in P2,
        "the runtime schematic-perimeter verifier must expect resin-brick slabs on reserved schematic borders")
require("resolveAndReserve(slot, plan.slots)" in P2
        and "westNeighbor" in P2 and "eastNeighbor" in P2
        and "northNeighbor" in P2 and "southNeighbor" in P2
        and "SchematicPlotLayout.anchorOffset(freeX, westNeighbor, eastNeighbor)" in P2
        and "SchematicPlotLayout.anchorOffset(freeZ, northNeighbor, southNeighbor)" in P2
        and "static int anchorOffset" in LAYOUT,
        "schematic anchors must put any P2 rounding remainder away from the adjacent shared gap")
require("drawVerticalWall(data" in GENERATOR and "drawHorizontalWall(data" in GENERATOR,
        "straight plot-edge border slabs are missing")
require("drawIntersectionPlotBorders(data, floorY, cellX, cellZ)" in GENERATOR
        and "drawCornerBorder(data" in GENERATOR,
        "border slabs do not continue onto intersection/checker tiles adjacent to plot cells")
require("wallMaterial(adjacentCellX, adjacentCellZ)" in GENERATOR,
        "intersection border slabs are not based on their actual adjacent plot cell")

# Cutout START/MIDDLE/END markers overlay the existing outer border coordinates.
for token in ("START, MIDDLE, END", "public static List<Marker> markers", "case NORTH", "case EAST", "case SOUTH", "case WEST"):
    require(token in CUTOUT, "cutout geometry helper is missing " + token)
for token in ("cutoutStartSlab", "cutoutMiddleSlab", "cutoutEndSlab"):
    require(token in METRO, "missing border slab role " + token)
for material in ("Material.CRIMSON_SLAB", "Material.BIRCH_SLAB", "Material.WARPED_SLAB"):
    require(material in METRO, "missing cutout material " + material)
require("CutoutMarkerLayout.markersOnBorder(side" in METRO,
        "the three marker materials are not mapped onto the existing outer border row in CONFIG traversal order")
require("PluginConfig.getBuildHeight() + 1" in METRO
        and "setBlockData(slab, false)" in METRO,
        "cutout markers are not written onto the existing outer border slab level")
require("cutoutMarkerSlab" not in METRO and "Material.STONE_SLAB" not in METRO,
        "the old inner single-slab indicator remains")

# Validate the user-supplied Blockbench geometry record and every emitted CE display transform.
elements = MODEL["elements"]
require(len(elements) == 23, f"expected 23 exact Blockbench cuboids, found {len(elements)}")
require([e["index"] for e in elements] == list(range(23)), "Blockbench element identity/order changed")
require(MODEL["model_bounds"] == {"from": [6, 0, -16], "to": [9, 32, 32], "center": [7.5, 16, 8]},
        "model extents/anchor changed")
require(sum(e["material_group"] == "concrete_face" for e in elements) == 7,
        "expected the seven user-grouped concrete pieces")
require(sum(e["material_group"] == "iron_frame" for e in elements) == 16,
        "expected the sixteen user-grouped iron frame pieces")
face = elements[6]
require(face["from"] == [7, 1, -12] and face["to"] == [8, 31, 28],
        "single central concrete faceplate was replaced or reshaped")
require(all(e["rotation"]["angle"] == 0 for e in elements),
        "source cuboid rotations must remain zero as supplied")

def renderer_section(block_id: str, axis: str) -> str:
    block_start = SIGNS.index(f"  metropolis:{block_id}:")
    block_end = SIGNS.find("\n  metropolis:", block_start + 1)
    if block_end < 0:
        block_end = len(SIGNS)
    part = SIGNS[block_start:block_end]
    marker = f"        {axis}:"
    start = part.index(marker)
    if axis == "axis_x":
        end = part.index("        axis_z:", start + 1)
    else:
        end = part.index("      variants:", start + 1)
    return part[start:end]

entry_pattern = re.compile(
    r"- type: block_display\s+"
    r"block: ([^\n]+)\s+"
    r"translation: ([^\n]+)\s+"
    r"scale: ([^\n]+)\s+"
    r"view_range: [^\n]+# Blockbench element (\d+)",
    re.MULTILINE,
)

def expected_transform(element: dict, axis: str) -> tuple[list[float], list[float]]:
    source_from = element["from"]
    source_to = element["to"]
    center = MODEL["model_bounds"]["center"]
    dims = [source_to[i] - source_from[i] for i in range(3)]
    mids = [(source_from[i] + source_to[i]) / 2 for i in range(3)]
    relative = [(mids[i] - center[i]) / 16 for i in range(3)]
    scale = [dims[i] / 16 for i in range(3)]
    if axis == "axis_x":
        relative = [relative[2], relative[1], -relative[0]]
        scale = [scale[2], scale[1], scale[0]]
    translation = [0.5 + relative[0], 0.5 + relative[1], 0.5 + relative[2]]
    return translation, scale

for block_id, face_material in (
    ("road_sign_block", "minecraft:lime_concrete"),
    ("highway_sign_block", "minecraft:yellow_concrete"),
):
    for axis in ("axis_x", "axis_z"):
        section = renderer_section(block_id, axis)
        entries = entry_pattern.findall(section)
        require(len(entries) == 23,
                f"{block_id} {axis} renderer must emit exactly 23 cuboids, found {len(entries)}")
        by_index = {int(index): (block, translation, scale) for block, translation, scale, index in entries}
        require(set(by_index) == set(range(23)), f"{block_id} {axis} lost or duplicated a source cuboid")
        for element in elements:
            index = element["index"]
            block, translation_raw, scale_raw = by_index[index]
            expected_block = face_material if element["material_group"] == "concrete_face" else "minecraft:iron_block"
            require(block.strip() == expected_block,
                    f"{block_id} {axis} element {index} has wrong material {block}")
            actual_translation = [number(x) for x in translation_raw.split(",")]
            actual_scale = [number(x) for x in scale_raw.split(",")]
            expected_translation, expected_scale = expected_transform(element, axis)
            for actual, expected in zip(actual_translation, expected_translation):
                require(abs(actual - expected) <= 0.000001,
                        f"{block_id} {axis} element {index} translation is not 1:1: {actual} != {expected}")
            for actual, expected in zip(actual_scale, expected_scale):
                require(abs(actual - expected) <= 0.000001,
                        f"{block_id} {axis} element {index} size is not 1:1: {actual} != {expected}")

require("FarmAbandonedSilo" not in FARM_LAYOUT and "rocket remnant" not in FARM_LAYOUT.lower()
        and "monumental silo" not in FARM_LAYOUT.lower(),
        "the retired abandoned missile-silo planner or its feature description remains")
for retired_path in (
    "src/main/java/ch/k42/metropolis/grid/urbanGrid/farm/FarmAbandonedSilo.java",
    "src/main/java/ch/k42/metropolis/grid/urbanGrid/farm/FarmAbandonedSiloGeometry.java",
    "DESIGN_R30_ABANDONED_DARK_ECO_SILO.md",
    ".github/workflows/build-r30-abandoned-silo.yml",
):
    require(not (ROOT / retired_path).exists(),
            f"retired missile-silo source/design must not ship: {retired_path}")
require("depend: [CraftEngine, PlotSquared, WorldEdit]" in PLUGIN,
        "CraftEngine/PlotSquared/WorldEdit runtime dependency contract is incomplete")
require("CraftEngineContribution.install(this);" in MAIN
        and '.resolve("resources").resolve("metropolis_signs")' in CONTRIBUTION
        and '"ce reload all"' in CONTRIBUTION,
        "CraftEngine municipal-sign resources are not installed and reloaded")
require("CraftEngineBlocks.place(" in SIGN_PLACER and "CraftEngineItems.byId(" in SIGN_PLACER
        and "CustomBlockBreakEvent" in SIGN_PLACER and "CustomBlockPlaceEvent" in SIGN_PLACER,
        "physical CraftEngine sign blocks/items are not connected to placement and mining")
require("createPreviewItem(kind, target)" in SIGN_COMMAND,
        "/metrosign must give the CraftEngine block item, not a dye or display token")

# The generated PlotWorld must end at the finite planned grid. Include the
# outer PlotSquared road chunks in the border and do not emit terrain beyond
# the rectangular topology mask.
require("configureWorkspaceWorldBorder(plotArea, plan)" in COMMAND_METRO,
        "the completed PlotSquared layout must receive a world border before players are teleported")
require("plan.minChunkX" in P2 and "plan.maxChunkX" in P2
        and "plan.minChunkZ" in P2 and "plan.maxChunkZ" in P2,
        "the world border must derive from the planned finite grid chunk bounds")
require("border.setCenter(" in P2 and "border.setSize((double) borderSize)" in P2
        and "border.setDamageBuffer(0.0d)" in P2,
        "the PlotWorld must have a hard square world border around the planned grid")
require("59_999_968L" in P2 and "border.setWarningDistance(16)" in P2,
        "world-border size must be validated against Minecraft limits and provide a warning edge")
require("if (!topology.containsCell(cellX, cellZ)) return;" in GENERATOR
        and "cellX < -1 || cellX >= topology.widthPlots()" in GENERATOR
        and "cellZ < -1 || cellZ >= topology.depthPlots()" in GENERATOR,
        "no terrain may be generated outside the finite PlotWorld topology mask")
for item_id, model_path in (
    ("metropolis:road_sign", "metropolis:item/road_sign"),
    ("metropolis:highway_sign", "metropolis:item/highway_sign"),
):
    item_start = SIGNS.index(f"  {item_id}:")
    candidate_ends = [
        SIGNS.find("\n  metropolis:", item_start + 1),
        SIGNS.find("\nblocks:", item_start + 1),
    ]
    candidate_ends = [position for position in candidate_ends if position >= 0]
    item_end = min(candidate_ends) if candidate_ends else len(SIGNS)
    item_section = SIGNS[item_start:item_end]
    require("material: paper" in item_section and f"model: {model_path}" in item_section,
            f"{item_id} does not bind its actual Blockbench geometry to the held item")
    require("type: block_item" in item_section,
            f"{item_id} is not a placeable CraftEngine block item")
require("type: axis" in SIGNS and "axis=x:" in SIGNS and "axis=z:" in SIGNS,
        "the physical sign must preserve its two supported horizontal orientations")

require("LABEL_FACE_OFFSET = 0.035d" in SIGN_PLACER,
        "lettering is not positioned on the single 1/16-block-thick faceplate")
require("List<TextDisplay> created = new ArrayList<>(2)" in SIGN_PLACER
        and "frontYaw" in SIGN_PLACER and "backYaw = frontYaw + 180.0f" in SIGN_PLACER,
        "both sides of the one physical sign face do not receive face-aligned lettering")
require("setCustomName" not in SIGN_PLACER and "customName(" not in SIGN_PLACER,
        "sign lettering must not use entity nametags/nameplates")

# The physical item held in either hand uses the same 23 Blockbench cuboids.
for item_model, face_texture in (
    (ROAD_ITEM_MODEL, "minecraft:block/lime_concrete"),
    (HIGHWAY_ITEM_MODEL, "minecraft:block/yellow_concrete"),
):
    require(item_model.get("parent") == "minecraft:block/block",
            "held sign model must render full cuboid geometry, not a generated dye icon")
    require(item_model["textures"].get("face") == face_texture
            and item_model["textures"].get("frame") == "minecraft:block/iron_block",
            "held sign model must use vanilla concrete and iron-block textures only")
    require(len(item_model["elements"]) == 23,
            "held sign model must retain all 23 user-authored cuboids")
    for element, source in zip(item_model["elements"], elements):
        require(element["from"] == source["from"] and element["to"] == source["to"],
                f"held sign element {source['index']} changed its exact Blockbench dimensions")
        require(set(element["faces"]) == {"north", "east", "south", "west", "up", "down"},
                f"held sign element {source['index']} lost a Blockbench face")
        require(element["faces"] == source["faces"],
                f"held sign element {source['index']} UV rectangles differ from the canonical Blockbench source")
        for face_name, face in element["faces"].items():
            require(len(face["uv"]) == 4 and face["texture"] == (
                "#face" if source["material_group"] == "concrete_face" else "#frame"),
                f"held sign element {source['index']} lost its authored face UV/material mapping")
    require("display" in item_model and "firstperson_righthand" in item_model["display"]
            and "thirdperson_righthand" in item_model["display"],
            "held sign model lacks hand-specific display transforms")

print("R72 acceptance audit passed: uniform concrete road ground; exact-source 2D layout with one native-road walkway; "
      "outer-border crimson/birch/warped cutout sequence; all 23 Blockbench cuboids match 1:1 on X/Z axes.")


COMMAND_METRO_PLOT = (ROOT / "src/main/java/ch/k42/metropolis/commands/CommandMetroPlot.java").read_text(encoding="utf-8")
EDIT_PROTECTION = (ROOT / "src/main/java/ch/k42/metropolis/commands/PlotWorldEditProtection.java").read_text(encoding="utf-8")
EDIT_RULES = (ROOT / "src/main/java/ch/k42/metropolis/commands/PlotWorldEditRules.java").read_text(encoding="utf-8")
CATALOG_POLICY = (ROOT / "src/main/java/ch/k42/metropolis/commands/PlotworldCatalogPolicy.java").read_text(encoding="utf-8")
CONTEXT_PRIORITY = (ROOT / "src/main/java/ch/k42/metropolis/commands/PlotworldContextPriority.java").read_text(encoding="utf-8")
LAYOUT_PROBE = (ROOT / "src/test/java/ch/k42/metropolis/commands/SchematicPlotLayoutProbe.java").read_text(encoding="utf-8")
CATEGORY_PROBE = (ROOT / "QA/R60/PlotworldContextPriorityProbe.java").read_text(encoding="utf-8")
POLICY_PROBE = (ROOT / "QA/R71/PlotWorldEditRulesProbe.java").read_text(encoding="utf-8")

require("metropolis.plotworld.command" in PLUGIN and "default: true" in PLUGIN,
        "all players need access to PlotWorld edit-mode commands")
require("if (!player.isOp() && !editProtection.isEditingEnabled(player))" in COMMAND_METRO_PLOT,
        "non-operators must explicitly enable PlotWorld edit mode")
require("base.isAdded(player.getUniqueId())" in EDIT_PROTECTION and "base.isDenied(player.getUniqueId())" in EDIT_PROTECTION,
        "non-op editing must use PlotSquared owner/member/trusted and deny lists")
require("base.setOwner(player.getUniqueId())" not in COMMAND_METRO_PLOT,
        "selecting an unclaimed plot must not silently claim it")
require("Only server operators may change PlotSquared road destructibility" in COMMAND_METRO_PLOT,
        "the road-destruction switch must be OP-only")
require('ROAD_DESTRUCTIBLE_KEY = "plotworld.road-destructible"' in EDIT_PROTECTION
        and 'getBoolean(ROAD_DESTRUCTIBLE_KEY, false)' in EDIT_PROTECTION,
        "road destructibility must persist and default OFF")
require("PlayerBucketEmptyEvent" in EDIT_PROTECTION and "PlayerBucketFillEvent" in EDIT_PROTECTION
        and "BlockBreakEvent" in EDIT_PROTECTION and "BlockPlaceEvent" in EDIT_PROTECTION,
        "ordinary block and bucket editing must use the same permission gate")
require("EditSessionEvent" in EDIT_PROTECTION and "BEFORE_CHANGE" in EDIT_PROTECTION
        and "BEFORE_HISTORY" in EDIT_PROTECTION and "AbstractDelegateExtent" in EDIT_PROTECTION,
        "WorldEdit raw and ordinary edit paths must be guarded")
require("PlotWorldEditRules.mayEditRoad(player.isOp(), roadDestructible)" in EDIT_PROTECTION
        and "return operator && roadDestructible" in EDIT_RULES,
        "operators must remain blocked from PlotSquared roads until road-destructible is enabled")
require("if (player.isOp()) return true;" in EDIT_PROTECTION,
        "operators must bypass plot ownership and edit-mode restrictions")

for slab in ("SANDSTONE_SLAB", "SMOOTH_STONE_SLAB", "RESIN_BRICK_SLAB"):
    require("Material." + slab in COMMAND_METRO_PLOT,
            "right-click handler must recognize " + slab + " base borders")
for marker in ("CRIMSON_SLAB", "BIRCH_SLAB", "WARPED_SLAB"):
    require("Material." + marker in COMMAND_METRO_PLOT,
            "right-click handler must recognize " + marker + " cutout markers")
require("ignoreCancelled = false" in COMMAND_METRO_PLOT
        and "relabelMarkerRuns" in COMMAND_METRO_PLOT
        and "setSlabMaterial(clicked, removing ? normalBorder : Material.CRIMSON_SLAB)" in COMMAND_METRO_PLOT,
        "right-clicking a border slab must add/remove the marker in-place and relabel runs")
require("boundary.base.getRegions()" in COMMAND_METRO_PLOT,
        "marker relabeling must cover the full merged claim, not just its first cell")

require("topology.isMergedEastEdge(cellX, cellZ)" in GENERATOR
        and "topology.isMergedEastEdge(cellX, cellZ + 1)" in GENERATOR
        and "topology.isMergedSouthEdge(cellX, cellZ)" in GENERATOR
        and "topology.isMergedSouthEdge(cellX + 1, cellZ)" in GENERATOR,
        "intersection must detect all four possible merged perimeter continuations")
require("drawHorizontalWall(data, floorY, 0" in GENERATOR
        and "drawHorizontalWall(data, floorY, 15" in GENERATOR
        and "drawVerticalWall(data, floorY, 0" in GENERATOR
        and "drawVerticalWall(data, floorY, 15" in GENERATOR,
        "intersection border lines must span complete 16-block sides")

require("chunkAlignedRemainder" in LAYOUT and "Math.floorMod(centered, 16)" in LAYOUT,
        "schematic remainder offsets must be chunk-aligned")
require("anchorOffset(16, false, false) == 0" in LAYOUT_PROBE
        and "anchorOffset(16, false, true) == 16" in LAYOUT_PROBE
        and "anchorOffset(31, false, true) == 31" in LAYOUT_PROBE,
        "a 1x2 source inside a 1x3 P2 merge must be placed on two chunk columns, not three")

require("if (context == ContextType.OCEAN) return -1;" in CONTEXT_PRIORITY, "OCEAN ranks ahead of every land zoning context")
require("contexts.contains(ContextType.OCEAN)" in CATALOG_POLICY
        and "depthTier != null && !depthTier.isBlank()" in CATALOG_POLICY,
        "OCEAN/depth tier must force the BOAT catalogue")
require("ContextType.OCEAN, List.of(ContextType.LOWRISE, ContextType.OCEAN)" in CATEGORY_PROBE
        and 'List.of(ContextType.LOWRISE), "DEEP"' in CATEGORY_PROBE,
        "mixed OCEAN+LOWRISE and depth-tier-only boat regressions must be covered")

WORKFLOW = (ROOT / ".github/workflows/r72-build.yml").read_text(encoding="utf-8")
require("PlotWorldEditRulesProbe.java" in WORKFLOW,
        "the new permission policy probe must run in CI")

print("PASS R72 additional security/layout/category/border acceptance checks.")

# R72 regressions: install the complete held-item models into CraftEngine's
# actual resource root, use a valid loot template, and never force chunk
# population while Paper is choosing the world spawn.
WORLD_GENERATOR = (ROOT / "src/main/java/ch/k42/metropolis/generator/MetropolisGenerator.java").read_text(encoding="utf-8")
BOAT_PLACER = (ROOT / "src/main/java/ch/k42/metropolis/grid/urbanGrid/ocean/OceanBoatPlacer.java").read_text(encoding="utf-8")
require('"assets/metropolis/models/item/road_sign.json"' in CONTRIBUTION
        and '"assets/metropolis/models/item/highway_sign.json"' in CONTRIBUTION,
        "CraftEngineContribution must copy both held-item model JSON files into the installed pack")
require('"configuration/blocks/municipal_signs.yml"' in CONTRIBUTION
        and '"pack.yml"' in CONTRIBUTION,
        "CraftEngineContribution must install the pack manifest and block definitions")
require("default:loot_table/self" in SIGNS and "default:loot_table/basic" not in SIGNS,
        "municipal signs must use CraftEngine's supported self-drop loot template")
require("Mats.firstAirAboveIfLoaded(world, spawnX, spawnZ, world.getSeaLevel() + 1)" in WORLD_GENERATOR
        and "Mats.firstAirAbove(world, spawnX, spawnZ)" not in WORLD_GENERATOR,
        "spawn selection must not force an ungenerated chunk to populate")

require("Map<FootprintKey, Boolean> footprintChecks" in BOAT_PLACER
        and "Map<DepthCheckKey, Boolean> depthChecks" in BOAT_PLACER,
        "ocean boat candidate variants with identical geometry must share expensive footprint/depth checks")
require("MAX_DEPTH_CACHE_ENTRIES = 262_144" in BOAT_PLACER
        and "this.depthCache.clear()" in BOAT_PLACER,
        "per-tile ocean depth memoization must not grow without a bound")
