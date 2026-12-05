#!/usr/bin/env python3
"""Source audit for the PlotSquared-backed Metropolis R56 plotworld."""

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
bridge = read("src/main/java/ch/k42/metropolis/commands/PlotSquaredPlotworld.java")
layout = read("src/main/java/ch/k42/metropolis/commands/SchematicPlotLayout.java")
command = read("src/main/java/ch/k42/metropolis/commands/CommandMetro.java")
editor = read("src/main/java/ch/k42/metropolis/commands/CommandMetroPlot.java")
generator = read("src/main/java/ch/k42/metropolis/commands/PlotworldChunkGenerator.java")
importer = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/clipboard/ClipboardImporter.java")
clipboard = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/clipboard/FileClipboard.java")
probe = read("src/test/java/ch/k42/metropolis/commands/SchematicPlotLayoutProbe.java")

must("<artifactId>plotsquared-bukkit</artifactId>" in pom
     and "<version>${plotsquared.version}</version>" in pom
     and "<plotsquared.version>7.6.1</plotsquared.version>" in pom
     and "<scope>provided</scope>" in pom,
     "Metro must compile against the separately built official PlotSquared 7.6.1 plugin JAR")
must(re.search(r"(?m)^depend: \[PlotSquared, WorldEdit\]$", plugin_yml) is not None,
     "PlotSquared and WorldEdit must be hard startup dependencies, not soft dependencies")

# This must be a real, finite P2 PARTIAL area whose P2 generator owns its surfaces.
for token in ("PlotAreaBuilder.ofPlotArea(model)", "PlotAreaType.PARTIAL",
              "PlotAreaTerrainType.NONE", "minimumId(PlotId.of(1, 1))",
              "maximumId(PlotId.of(plan.widthPlots, plan.depthPlots))",
              "setupUtils().setupWorld(builder)", "plotManager(PlotSquared.platform().pluginName())",
              "generatorName(plugin.getName())", "ps.loadWorld(",
              "attachExisting(", "validateArea("):
    must(token in bridge, f"PlotSquared area setup/restore missing {token}")
must("PLOT_WIDTH = PLOT_BLOCKS" in bridge and "ROAD_WIDTH = ROAD_BLOCKS" in bridge
     and "ROAD_OFFSET_X = ROAD_OFFSET" in bridge and "ROAD_OFFSET_Z = ROAD_OFFSET" in bridge
     and 'new BlockBucket("50%minecraft:green_concrete,50%minecraft:lime_concrete")' in bridge
     and 'new BlockBucket("minecraft:stone_bricks")' in bridge
     and 'new BlockBucket("minecraft:smooth_stone_slab")' in bridge
     and 'new BlockBucket("minecraft:resin_brick_slab")' not in bridge,
     "PlotSquared must own the 16-block grid, green-concrete mixed floors, stone-brick roads and smooth-stone slab wrappers; resin is not a general border material")
must("cell.setOwner(DBFunc.SERVER)" in bridge and "ServerPlotFlag.SERVER_PLOT_TRUE" in bridge
     and "mergeAdjacentPlots(cell," in bridge and "lesser.setMerged(forward, true)" in bridge
     and "greater.setMerged(reverse, true)" in bridge and "lesser.mergeData(greater)" in bridge
     and "removeMergedRoadsSafely(" in bridge and "merged.getRegions()" in bridge,
     "asset footprints must be protected and merged through PlotSquared's persistent plot records")
must("firstFreePlot(" in bridge and "plot.hasOwner()" in bridge,
     "the safe spawn must be an actual vacant PlotSquared plot")
must("BukkitAugmentedGenerator.get(world)" in bridge
     and "ensureAugmentedGenerator(world)" in bridge
     and "instanceof HybridPlotWorld hybrid" in bridge
     and "hybrid.ROAD_SCHEMATIC_ENABLED = false" in bridge
     and "hybrid.PLOT_SCHEMATIC = false" in bridge
     and "augmentPreviouslyGeneratedChunk(" in bridge
     and "verifyAugmentedChunk(" in bridge
     and "validFloor = plotFloor == Material.GREEN_CONCRETE || plotFloor == Material.LIME_CONCRETE" in bridge
     and "getBlockAt(16, classic.WALL_HEIGHT + 1, 8)" in bridge
     and "verifyOuterBoundaryWrappers(" in bridge
     and "getPlotBottomLocAbs(handle.area.getMin())" in bridge
     and "getPlotTopLocAbs(handle.area.getMax())" in bridge
     and "getBlockAt(top.getX() + 1, wallY, middleZ)" in bridge
     and "getBlockAt(middleX, wallY, top.getZ() + 1)" in bridge
     and "west != Material.SMOOTH_STONE_SLAB || east != Material.SMOOTH_STONE_SLAB" in bridge
     and "north != Material.SMOOTH_STONE_SLAB || south != Material.SMOOTH_STONE_SLAB" in bridge
     and "PlotSquaredPlotworld.verifyOuterBoundaryWrappers(plotArea)" in command,
     "the real PlotSquared augmented generator must be installed, repair pre-generated spawn chunks, paint the configured floor, and retain outer smooth-stone wrappers before schematic placement")
must("removeInternalRoads(" in bridge
     and "removeRoadEast(queue)" in bridge
     and "removeRoadSouth(queue)" in bridge
     and "removeRoadSouthEast(queue)" in bridge,
     "merged asset rectangles must physically clear their internal PlotSquared road strips through P2's native plot manager")

# Every plotworld request must create or reattach through PlotSquared.
must("PlotSquaredPlotworld.create(plugin, plan)" in command
     and "PlotSquaredPlotworld.attachExisting(plugin, existing)" in command
     and "PlotSquaredPlotworld.resumeExisting(plugin, resumeWorld, plan)" in command
     and "hasStoredRegionChunks(worldFolder)" in command
     and "PlotworldPlotIndex.hasRecords(existing)" in command
     and "PlotSquaredPlotworld.hasPlayerOwnedPlots(existing)" in command
     and "!interrupted && !indexedAssets && !playerOwnedPlots" in command
     and "static boolean hasRecords(World world)" in read("src/main/java/ch/k42/metropolis/commands/PlotworldPlotIndex.java")
     and "for (Plot plot : area.getPlots())" in bridge,
     "clean unstarted bootstraps must resume even when spawn chunks exist, while indexed assets and player-owned claims are preserved")
must("existing.getGenerator() instanceof PlotworldChunkGenerator" not in command,
     "saved-world validation must use PlotSquared area registration, not reject P2's BukkitPlotGenerator wrapper")
must("gridProcessedChunks < gridTotalChunks" in command
     and command.index("if (gridProcessedChunks < gridTotalChunks)")
         < command.index("if (mergeCleanupIndex < activePlots.size())")
     and command.index("if (mergeCleanupIndex < activePlots.size())")
         < command.index("if (activeIndex < activePlots.size())")
     and "processMergedRoadCleanup()" in command
     and "PlotSquaredPlotworld.verifyAugmentedChunk(plotArea)" in command
     and "PlotSquaredPlotworld.augmentPreviouslyGeneratedChunk(plotArea, generatedChunk)" in command,
     "P2 augmentation must be verified, the full grid generated, merged asset roads physically cleared, and only then may schematics be pasted")
must("processReservedPlot()" not in command and "reservationShapes()" not in command
     and "new SchematicPlotLayout.Request(\n                                    key" in command,
     "Metro must not synthesize a second reserve-lot system; unused P2 cells remain claimable")
must("paintBorderChunk(" not in command and "paintCutoutIndicators(currentPlot" in command,
     "Metro must not paint P2 borders; it may overlay only authored cutout indicators")

# The base generator is substrate only. PlotSquared's augment/populator owns plot and street surfaces.
must("buildSurfaceLookup" not in generator and "surfaceByChunk" not in generator
     and "Material.GRASS_BLOCK" not in generator
     and "Material.RESIN_BRICK_SLAB" not in generator
     and "getDefaultPopulators(World world)" in generator,
     "Metro's plotworld ChunkGenerator must not draw its own plots, roads, floors or borders")

# Editor reads and changes genuine P2 plots; no parallel floor/road repaint routine remains.
must("getPlotArea(PLOTWORLD_NAME, PlotSquaredPlotworld.AREA_ID)" in editor
     and "getPlotManager().getPlotId(" in editor
     and "getPlotAbs(" in editor
     and "SelectedPlot.plotSquared(" in editor,
     "vacant lot selection must resolve native P2 IDs under the player")
must("PlotSquaredPlotworld.mergeAdjacentPlots(inner, added, true)" in editor
     and "added.setOwner(player.getUniqueId())" in editor
     and "area.getMin()" in editor and "area.getMax()" in editor,
     "resize must merge adjacent P2 cells and stay inside the finite P2 area")
must("paintResizedClaim(" not in editor and "isOutlineCell(" not in editor
     and "setType(Material.GRASS_BLOCK" not in editor
     and "setType(Material.STONE_BRICKS" not in editor,
     "resize may not repaint a home-grown floor, road or outline over PlotSquared")
must("scanCutoutMarkers(player.getWorld(), plot)" in editor
     and "CUTOUT_MARKER_MATERIAL = Material.RESIN_BRICK_SLAB" in editor
     and "Bukkit.createBlockData(Material.RESIN_BRICK_SLAB)" in command
     and "Material.POLISHED_BLACKSTONE_BRICK_SLAB" not in command
     and "Material.POLISHED_BLACKSTONE_BRICK_SLAB" not in editor
     and "applyCutoutScan(savedConfig" in editor
     and "addCutoutField(config, \"cutouts\", scan.north)" in editor
     and "addCutoutField(config, \"cutoutE\", scan.east)" in editor
     and "addCutoutField(config, \"cutoutS\", scan.south)" in editor
     and "addCutoutField(config, \"cutoutW\", scan.west)" in editor,
     "saving a plot must scan cutout marker slabs and write the established CONFIG cutout schema")
must("clipboard.setBlock(marker, BlockTypes.AIR.getDefaultState())" in editor,
     "cutout authoring slabs must be metadata only and be removed from the exported schematic")
must("finishNewConfig(" in editor and "input.plot.cutoutScan" in editor,
     "the tag wizard must retain the detected cutout data while completing CONFIG metadata")

# P2 layout is deterministic base-plot assignment, not separate columns or synthetic reserve slots.
for token in ("PLOT_PERIOD_BLOCKS = PLOT_WIDTH_BLOCKS + ROAD_WIDTH_BLOCKS",
              "requiredCells(", "Math.sqrt(totalCells / 0.70d)",
              "widthPlots", "depthPlots", "unclaimedPlotCells"):
    must(token in layout, f"PlotSquared cell planner missing {token}")
must("List<Request> requests = input.stream().filter(request -> !request.unclaimed)" in layout
     and "this.plotX = plotX" in layout and "this.plotWidth = plotWidth" in layout,
     "the planner must assign only real schematic assets to native P2 cell rectangles")
must("SchematicPlotLayout.Plan plan = new SchematicPlotLayout().plan(requests)" in command
     and "plan.unclaimedPlotCells" in command,
     "vacant cell count must be computed from the same finite rectangular P2 area")
for token in ("deterministic", "finite PlotSquared area", "vacant cells",
              "16 blocks of floor clearance", "no Metro-created reserve lots"):
    must(token in probe, f"PlotSquared plan regression missing {token}")

# Ground anchor comes from the pristine source before all rotation / mirror copies exist.
must('CACHE_VERSION = "26.2-3"' in importer
     and "this.estimateGroundLevelY(original)" in importer
     and importer.index("this.estimateGroundLevelY(original)") < importer.index("AffineTransform rotate90")
     and "persistGroundLevelY(configPath, cacheFolder, groundLevelY)" in importer
     and "Files.writeString(sourcePath, serialized" in importer
     and "Files.writeString(cachedConfig, serialized" in importer,
     "the unrotated source must establish and persist one groundLevelY into source and shared cache CONFIG files")
must("estimateStreetLevel" not in clipboard and "estimateGroundLevelY" not in clipboard
     and "estimateGroundLevel(" not in command
     and "groundLevel <= 0" in command,
     "FileClipboard and plotworld placement must not derive height from a directional variant; they require the persisted asset anchor")

ocean = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/OceanParcel.java")
bridge_parcel = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/BridgeParcel.java")
boat_tail = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/OceanBoatTailParcel.java")
must("heightmap.getHighestBlockYAt(" in ocean and "world.getHighestBlockYAt(" not in ocean
     and "carveChunk(generator, chunk)" in ocean
     and "OceanParcel.carveColumn(world, chunk," in bridge_parcel
     and "world.getChunkAt(this.chunkX, this.chunkZ)" in boat_tail,
     "ocean and boat-tail painting must use one already-loaded chunk and its local heightmap, never world-level height lookups")

must("<version>R56</version>" in pom and "version: R56" in plugin_yml
     and "<finalName>Metropolis_R56_DEV</finalName>" in pom,
     "Maven, plugin descriptor and JAR output must carry R56 consistently")

print("PASS R56: PlotSquared owns finite grid, plots, roads, floors, borders, merges and claim protection; Metro only plans/pastes assets and authors cutout metadata")
