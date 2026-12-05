#!/usr/bin/env python3
import json
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]

def read(path: str) -> str:
    return (ROOT / path).read_text(encoding="utf-8")

def must(condition: bool, message: str) -> None:
    if not condition:
        raise AssertionError(message)

def json_file(path: str):
    return json.loads(read(path))

plugin = read("src/main/java/ch/k42/metropolis/plugin/MetropolisPlugin.java")
plugin_yml = read("src/main/resources/plugin.yml")
pom = read("pom.xml")
metroplot = read("src/main/java/ch/k42/metropolis/commands/CommandMetroPlot.java")
plot_index = read("src/main/java/ch/k42/metropolis/commands/PlotworldPlotIndex.java")
plot_command = read("src/main/java/ch/k42/metropolis/commands/CommandMetro.java")
clipboard_provider = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/clipboard/ClipboardProvider.java")
clipboard_provider_db = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/clipboard/ClipboardProviderDB.java")
placer = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/MunicipalSignPlacer.java")
pack_contribution = read("src/main/java/ch/k42/metropolis/plugin/ResourcePackContribution.java")

version = re.search(r"<version>([^<]+)</version>", pom).group(1)
plugin_version = re.search(r"^version: (.+)$", plugin_yml, re.MULTILINE).group(1).strip()
must(plugin_version == version and version in {
         "0.1.68-R52-Chunked-Plotworld",
         "0.1.69-R52-Placement-Fix",
         "0.1.70-R52-ChunkAligned-FilledPlots",
          "0.1.71-R52-Plotworld-Progress",
         "0.1.72-R52-LiveForceTeleport",
         "0.1.73-R53-GridRectangles",
         "0.1.74-GridRectangles-Iteration-2",
         "R53",
         "R54",
     }, "R52 Maven and plugin.yml versions must match a recognized version")
expected_final_name = (
    "Metropolis_R54_DEV"
    if version == "R54"
    else "Metropolis_R53_DEV"
    if version == "R53"
    else
    "Metropolis_R52_Chunked_Plotworld_DEV"
    if version == "0.1.68-R52-Chunked-Plotworld"
    else "Metropolis_R52_1_Plotworld_Placement_Fix_DEV"
    if version == "0.1.69-R52-Placement-Fix"
    else "Metropolis_R52_2_Chunk_Aligned_Filled_Plots_DEV"
    if version == "0.1.70-R52-ChunkAligned-FilledPlots"
    else "Metropolis_Plotworld_GridRectangles_Iteration_2_DEV"
    if version == "0.1.74-GridRectangles-Iteration-2"
    else "Metropolis_Plotworld_GridRectangles_DEV"
    if version == "0.1.73-R53-GridRectangles"
    else "Metropolis_Plotworld_LiveForceTeleport_DEV"
    if version == "0.1.72-R52-LiveForceTeleport"
    else "Metropolis_Plotworld_Progress_DEV"
)
must(f"<finalName>{expected_final_name}</finalName>" in pom,
     "R52 development JAR must have the versioned filename")
must("  metroplot:" in plugin_yml and "usage: /metroplot select | resize <north|south|east|west> <chunks> | save [name] | tag <add|remove> [CONTEXT|Clear]" in plugin_yml,
     "plugin.yml must publish the requested metroplot syntax")
must('this.getCommand("metroplot")' in plugin and "new ch.k42.metropolis.commands.CommandMetroPlot(this)" in plugin,
     "/metroplot must be registered with the plugin")

# Replacement-only physical sign blocks: exact marker first line, two distinct types,
# source orientation and text retained, ordinary unmarked sign blocks ignored.
for marker in ("METRO_SIGN_ROAD_V1", "METRO_SIGN_HIGHWAY_V1"):
    must(marker in placer, f"missing exact schematic authoring marker {marker}")
must("markerKind(Sign sign)" in placer and "getSide(Side.FRONT).line(0)" in placer,
     "only the first front-side sign line may trigger replacement")
must("endsWith(\"_WALL_SIGN\")" in placer,
     "only wall signs are eligible authoring marker blocks")
must("replacementFacing.setFacing(originalFacing.getFacing())" in placer,
     "replacement must preserve the exact wall-facing direction")
must("replacementWater.setWaterlogged(originalWater.isWaterlogged())" in placer,
     "replacement must preserve waterlogging when the selected sign types support it")
must("copySide(originalSign.getSide(Side.BACK)" in placer,
     "both sign faces must be copied")
must("from.line(i + 1)" in placer,
     "the marker line must be removed and the authored lines shifted up")
must("Material.CRIMSON_WALL_SIGN" in placer and "Material.WARPED_WALL_SIGN" in placer,
     "ROAD and HIGHWAY must remain separate physical block types")
must("onCustomSignDropped(BlockDropItemEvent event)" in placer
     and "createCustomItem(sign, kind)" in placer,
     "breaking the custom blocks must return their correct custom item")
must("onCustomSignPlaced(BlockPlaceEvent event)" in placer,
     "custom sign items must be placeable")
must("kindFromItem(event.getItemInHand())" in placer
     and "OWNER_VALUE.equals(data.get(this.ownerKey, PersistentDataType.STRING))" in placer,
     "ordinary crimson/warped signs must not be converted into Metropolis-owned items")
must("OWNER_VALUE.equals(data.get(this.ownerKey, PersistentDataType.STRING))" in placer,
     "custom sign drops must be gated by the persistent Metropolis ownership marker")
must("SignKind.forWallSign" not in placer and "kindFromItem(event.getItemInHand())" in placer,
     "ordinary vanilla sign items must never be promoted to custom ROAD/HIGHWAY items")
must('"assets/minecraft/items/crimson_sign.json"' not in pack_contribution
     and '"assets/minecraft/items/warped_sign.json"' not in pack_contribution,
     "vanilla crimson/warped inventory item definitions must remain untouched")
for forbidden in ("ItemDisplay", "TextDisplay", "BlockDisplay", "ArmorStand", "Interaction",
                  "IRON_CHAIN", "placePostBlocks", "spawnBoardAndHitboxes"):
    must(forbidden not in placer, f"old entity/post sign behavior must be absent: {forbidden}")

# The finished models are native wall-sign block models, not display-entity models.
road_model = json_file("src/main/resources/street-sign-pack/assets/metropolis/models/block/road_sign.json")
highway_model = json_file("src/main/resources/street-sign-pack/assets/metropolis/models/block/highway_sign.json")
must(len(road_model["elements"]) == 23 and len(highway_model["elements"]) == 23,
     "both block models must retain the 23-cuboid Blockbench geometry")
must(road_model["textures"]["face"] == "minecraft:block/lime_concrete"
     and road_model["textures"]["frame"] == "minecraft:block/iron_block",
     "ROAD model texture variables must resolve")
must(highway_model["textures"]["face"] == "minecraft:block/yellow_concrete"
     and highway_model["textures"]["frame"] == "minecraft:block/iron_block",
     "HIGHWAY model #missing variables must resolve to yellow concrete/iron block")
for path, model in (
    ("src/main/resources/street-sign-pack/assets/minecraft/blockstates/crimson_wall_sign.json",
     "metropolis:block/road_sign"),
    ("src/main/resources/street-sign-pack/assets/minecraft/blockstates/warped_wall_sign.json",
     "metropolis:block/highway_sign"),
):
    variants = json_file(path)["variants"]
    must(len(variants) == 8 and all(value["model"] == model for value in variants.values()),
         f"{path} must cover every facing and waterlogged state")

# Resource pack lifecycle must include every file needed by the block and item models.
for asset in (
    "assets/metropolis/items/road_sign.json",
    "assets/metropolis/items/highway_sign.json",
    "assets/metropolis/models/item/road_sign.json",
    "assets/metropolis/models/item/highway_sign.json",
    "assets/metropolis/models/block/road_sign.json",
    "assets/metropolis/models/block/highway_sign.json",
    "assets/minecraft/blockstates/crimson_wall_sign.json",
    "assets/minecraft/blockstates/warped_wall_sign.json",
):
    must(f'"{asset}"' in pack_contribution, f"ResourcePackContribution missing {asset}")

# Plotworld indexing occurs after each paste and retains exact, non-chunk-aligned bounds.
must("PlotworldPlotIndex.append(world" in plot_command,
     "each successfully pasted catalogue schematic must be indexed")
must("ForwardExtentCopy copy = new ForwardExtentCopy" in plot_command
     and "Operations.complete(copy)" in plot_command
     and "buildChunkSlices(" in plot_command
     and "pasteSlice(" in plot_command
     and "currentSliceIndex++" in plot_command,
     "plotworld must use bounded one-chunk clipboard slices, not whole-schematic pastes")
must("processGridChunk()" in plot_command and "gridTotalChunks" in plot_command
     and "prepareCompleteGridGeneration()" in plot_command,
     "the complete rectangular municipal ground must be generated through the bounded queue before schematic placement")
must("new PlotworldChunkGenerator(plugin, plan)" in plot_command
     and "new SchematicPlotLayout().plan(requests)" in plot_command
     and "PluginConfig.getBuildHeight() + 2 - groundLevel" in plot_command,
     "plotworld must plan explicit full-grid bounds before passing its plan to the chunk generator")
plotworld_generator = read("src/main/java/ch/k42/metropolis/commands/PlotworldChunkGenerator.java")
must("Material.GRASS_BLOCK" in plotworld_generator
     and "Material.STONE_BRICKS" in plotworld_generator
     and "material == 1" in plotworld_generator
     and "? Material.GRASS_BLOCK : Material.STONE_BRICKS" in plotworld_generator
     and "Material.GREEN_CONCRETE" not in plotworld_generator
     and "Material.WHITE_CONCRETE" not in plotworld_generator
     and "Material.DIRT" in plotworld_generator
     and "Material.STONE" in plotworld_generator
     and "getDefaultPopulators(World world)" in plotworld_generator
     and "return List.of();" in plotworld_generator
     and "new CavePopulator" not in plotworld_generator
     and "new OrePopulator" not in plotworld_generator
     and "new BedrockFloorPopulator" not in plotworld_generator,
     "plotworld must generate grass pads, stone-brick streets and its own solid bedrock/dirt/stone substrate without terrain populators")
must("buildSurfaceLookup(layout)" in plotworld_generator
     and "surfaceByChunk.get(chunkKey(chunkX, chunkZ))" in plotworld_generator
     and "ForestGenerator" not in plotworld_generator
     and "WildDecor" not in plotworld_generator,
     "plotworld floor must be assigned once from the complete layout during chunk generation, without wilderness vegetation")
grid_start = plot_command.index("private void processGridChunk()")
grid_end = plot_command.index("private List<int[]> reservationShapes()", grid_start)
must(".setType(" not in plot_command[grid_start:grid_end]
     and ".setBlock(" not in plot_command[grid_start:grid_end]
     and plot_command.index("if (gridProcessedChunks < gridTotalChunks)")
         < plot_command.index("if (activeIndex < activePlots.size())"),
     "the full ground queue must not repaint and must finish before asset pastes")
must(".metropolis-plot-index-v3.tsv" in plot_index
     and "schematicFileName" in plot_index and "cacheConfigPath" in plot_index
     and '"v4"' in plot_index and '"UNCLAIMED"' in plot_index
     and "appendUnclaimed(" in plot_index,
     "plot index must preserve source filename/config identity and record future-build lots")
must("getOriginalSchematicName(File cachedSchematic)" in clipboard_provider
     and "getOriginalSchematicName(File cachedSchematic)" in clipboard_provider_db,
     "clipboard providers must expose original cached-schematic source identity")
must("findOriginalSourceNames(neededHashes)" in clipboard_provider_db
     and "md5ForPlotIndex(path.toFile())" in clipboard_provider_db
     and "Minions.getMD5Checksum(originalSchematic)" in clipboard_provider_db
     and '"plugins/Metropolis/done"' in clipboard_provider_db,
     "plotworld must resolve exact original filenames by the importer's cache hash")
must("getOriginalSchematicName(entry.file)" in plot_command
     and "configuredNames.size() != 1" in plot_command,
     "plot index must not guess among multi-file CONFIG.json source names")

# Requested command interface and selected current-plot workflow.
for phrase in (
    '"select"', '"save"', '"tag"', "setWorldEditSelection", "CuboidRegionSelector",
    "PlotworldPlotIndex.at", "MAX_SELECTION_VOLUME", "unincorporated-schematics",
    "StandardOpenOption.CREATE_NEW", "findOriginalConfig", "syncMatchingCacheConfigs",
    "ContextType.valueOf", "SchematicType.valueOf", "RoadType.valueOf",
    "beginNewConfigWizard", "finishNewConfig", "AsyncChatEvent",
    "The active in-memory schematic index is unchanged",
):
    must(phrase in metroplot, f"metroplot workflow missing {phrase}")
must("ForwardExtentCopy" in metroplot and "setCopyingEntities(false)" in metroplot,
     "save must copy the selected cuboid as a WorldEdit schematic without copying loose entities")
must("schematics" in metroplot and "schematicType" in metroplot and "context" in metroplot
     and "roadType" in metroplot,
     "new CONFIG.json wizard must write the actual SchematicConfig schema")
save_method = metroplot[metroplot.index("private void saveSelected"):metroplot.index("private void tag(")]
must("Path folder = unincorporatedFolder()" in save_method
     and 'folder.resolve(safeName + ".schem")' in save_method
     and 'new File("plugins/Metropolis/cache")' not in save_method,
     "schematic saves must target the separate unincorporated folder, never the active cache")
must('resolve("unincorporated-schematics")' in metroplot,
     "the save destination must remain separate from the active import/cache folders")

# Explicit Clear build tag and per-RoadType preference are the only road appearance selector.
schematic_config = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/config/SchematicConfig.java")
provider = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/clipboard/ClipboardProviderDB.java")
importer = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/clipboard/ClipboardImporter.java")
road_parcel = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/RoadParcel.java")
plugin_config = read("src/main/java/ch/k42/metropolis/plugin/PluginConfig.java")
config_yml = read("src/main/resources/config.yml")

must('@SerializedName(value = "Clear", alternate = {"clear"})' in schematic_config
     and "public boolean isClear()" in schematic_config,
     "SchematicConfig must expose the documented Clear boolean")
must('root.addProperty("Clear", add)' in metroplot
     and "boolean existingClear = " in metroplot
     and 'root.addProperty("Clear", input.clear || existingClear)' in metroplot
     and 'applyClearTag(player, plot, add)' in metroplot,
     "metroplot tag add/remove must write Clear true/false and new-config completion must preserve an existing partial-sidecar Clear flag")
must("beginNewConfigWizard(player, plot, null, true)" in metroplot
     and "input.clear = clear" in metroplot,
     "tag add Clear on a new plot must run the config wizard and retain the tag")
must("clip.getConfig().isClear()" in provider
     and "cached = clear.isEmpty() ? all : clear" in provider,
     "road selection must prefer Clear candidates per exact RoadType and fall back when none exist")
must("cprovider.getRoadFit(straight)" in road_parcel
     and 'contains("CLEAR")' not in road_parcel
     and "toUpperCase(Locale.ROOT).contains" not in road_parcel,
     "end-cap straight selection must use the same Clear-tagged candidate pool")
must("isDamagedStreetVariant" not in importer
     and "DAMAGED_STREET_MARKERS" not in importer
     and "isClearStreetsOnly" not in importer,
     "importer must not perform filename-derived clear filtering")
must("clearStreetsOnly" not in plugin_config
     and "isClearStreetsOnly" not in plugin_config
     and "clearStreetsOnly" not in config_yml,
     "obsolete clearStreetsOnly toggle and New City auto-override must be removed")

print("PASS R54: physical ROAD/HIGHWAY sign blocks, context/Clear tags, full rectangular grid-first plotworld and bespoke asset plots")
