#!/usr/bin/env python3
"""Source audit for GridRectangles Iteration 2."""

from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]

def read(path: str) -> str:
    return (ROOT / path).read_text(encoding="utf-8")

def must(condition: bool, message: str) -> None:
    if not condition:
        raise AssertionError(message)

layout = read("src/main/java/ch/k42/metropolis/commands/SchematicPlotLayout.java")
generator = read("src/main/java/ch/k42/metropolis/commands/PlotworldChunkGenerator.java")
command = read("src/main/java/ch/k42/metropolis/commands/CommandMetro.java")
plot = read("src/main/java/ch/k42/metropolis/commands/CommandMetroPlot.java")
marker_layout = read("src/main/java/ch/k42/metropolis/commands/CutoutMarkerLayout.java")
marker_probe = read("src/test/java/ch/k42/metropolis/commands/GridRectanglesIteration2Probe.java")
layout_probe = read("src/test/java/ch/k42/metropolis/commands/SchematicPlotLayoutProbe.java")
pom = read("pom.xml")
plugin_yml = read("src/main/resources/plugin.yml")

must("typeOrder(r.schematicType)" in layout and "groupContextOrder" in layout
     and "thenComparingInt(r -> r.catalogueOrder)" in layout
     and "variantFamilyKey(request)" in layout,
     "layout ordering must group BUILD by district, cluster CONFIG variants, and preserve catalogue order")
must("List<List<Request>> groups" in layout
     and "GROUP_GAP_CHUNKS = 3" in layout
     and "VARIANT_GROUP_GAP_CHUNKS = 1" in layout
     and "new ColumnPlan" in layout
     and "worldWidthChunks" in layout,
     "district/category groups must be separate side-by-side columns in one precomputed rectangular grid")
must("assertMajorGroupColumns(packed, activeCount" in layout_probe
     and "assertMajorGroupColumns(slots, expected.size()" in layout_probe
     and "assertVariantFamiliesContiguous" in layout_probe
     and "assertVariantFamilyClusters" in layout_probe,
     "layout probes must verify side-by-side columns, CONFIG family continuity and separated family clusters")
must("ContextType.OCEAN" in layout_probe and "build-ocean-boat" in layout_probe
     and "OCEAN builds remain in their own district group" in layout_probe,
     "layout probe must keep ocean builds in their own district group")

must("buildSurfaceLookup(layout)" in generator
     and "surfaceByChunk.get(chunkKey(chunkX, chunkZ))" in generator,
     "generator must precompute final surface masks from all plot slots")
must("Material.GRASS_BLOCK" in generator and "Material.STONE_BRICKS" in generator
     and "material == 1" in generator
     and "? Material.GRASS_BLOCK : Material.STONE_BRICKS" in generator
     and "Material.GREEN_CONCRETE" not in generator
     and "Material.WHITE_CONCRETE" not in generator,
     "plot footprints must get grass and non-plot street cells stone bricks during chunk generation")
must("creator.generator(new PlotworldChunkGenerator(plugin, plan))" in command
     and "new SchematicPlotLayout().plan(requests)" in command,
     "the complete rectangular plan must be supplied to the generator before asset placement")
grid_start = command.index("private void processGridChunk()")
grid_end = command.index("private List<int[]> reservationShapes()", grid_start)
grid = command[grid_start:grid_end]
must("world.getChunkAt(chunkX, chunkZ)" in grid
     and ".setType(" not in grid and ".setBlock(" not in grid,
     "full-grid queue may generate chunks but may not repaint floor blocks")
must("gridTotalChunks = Math.multiplyExact(width, depth)" in command
     and "nextGridChunkX = minGridChunkX" in command
     and "nextGridChunkZ = minGridChunkZ" in command
     and command.index("if (gridProcessedChunks < gridTotalChunks)")
         < command.index("if (activeIndex < activePlots.size())"),
     "the complete municipal ground must be streamed across every rectangle coordinate before any schematic paste")
must("currentStripeChunks" not in command and "paintCenterStripeChunk" not in command,
     "there must be no later centre-stripe painting stage")
must("Material.GRASS_BLOCK" in plot and "Material.RESIN_BRICK_SLAB" in plot
     and "Material.GREEN_CONCRETE" not in plot and "Material.WHITE_CONCRETE" not in plot,
     "resizing a claim must restore the same grass floor and resin-brick outline")

must("CUTOUT_MARKER_MATERIAL = Material.POLISHED_BLACKSTONE_BRICK_SLAB" in plot,
     "cutout marker must use a half-slab distinct from the resin plot outline")
must("scanCutoutMarkers(player.getWorld(), plot)" in plot
     and "private static CutoutScan scanCutoutMarkers" in plot,
     "saving must scan all four plot edges for cutout markers")
must("CutoutMarkerLayout.spans(CutoutMarkerLayout.Side.NORTH" in plot
     and "CutoutMarkerLayout.Side.EAST" in plot
     and "CutoutMarkerLayout.Side.SOUTH" in plot
     and "CutoutMarkerLayout.Side.WEST" in plot,
     "edge marker runs must be converted separately for all four faces")
must('config.add(key, result)' in plot and '"cutoutN"' in plot
     and '"cutoutE"' in plot and '"cutoutS"' in plot and '"cutoutW"' in plot,
     "save must write the four rotation-aware cutout arrays to CONFIG.json")
must('addCutoutField(config, "cutouts", scan.north)' in plot
     and "if (landmark)" in plot
     and "isLandmarkCutoutConfig(savedConfig)" in plot,
     "ordinary schematics must use the legacy NORTH/front cutouts field; per-side arrays are landmark-only")
must("Only LANDMARK schematics can author cutouts on all four sides" in plot
     and 'input.contexts.contains("LANDMARK")' in plot,
     "ordinary schematics must reject non-front marker runs and new LANDMARKs may retain all four sides")
must("clipboard.setBlock(marker, BlockTypes.AIR.getDefaultState())" in plot,
     "authoring markers must be removed from the exported schematic clipboard")
must("paintCutoutIndicators(currentPlot, chunkX, chunkZ)" in command
     and "private void paintCutoutIndicators(PlotEntry entry" in command
     and "Material.POLISHED_BLACKSTONE_BRICK_SLAB" in command
     and "cutoutMarkerSlab" in command,
     "plotworld generation must visibly overlay configured cutout spans with distinct dark edge slabs")
must("CutoutMarkerLayout.blocks(" in command
     and "entry.config.getCutouts()" in command
     and "entry.config.getCutoutN()" in command
     and "entry.config.getCutoutE()" in command
     and "entry.config.getCutoutS()" in command
     and "entry.config.getCutoutW()" in command,
     "all configured local-side cutout spans must be mapped to visible plot-border blocks")
must("public static List<BlockPosition> blocks(" in marker_layout,
     "cutout indicator mapping must use a testable exact edge-coordinate helper")

must("writeJsonAtomically(configDestination, savedConfig)" in plot,
     "matching CONFIG.json must be written beside the unincorporated schematic")
must("plot.savedName == null" in plot
     and "syncMatchingCacheConfigs(plot.cacheConfigPath, configPath, root)" in plot,
     "editing a saved copy must update its own sidecar rather than mutate the original live cache")
must("Files.isRegularFile(config) ? readJsonObject(config) : new JsonObject()" in plot,
     "metadata wizard must complete a marker-only partial config without discarding cutouts")

must("extent - highIndex" in marker_layout and "lowIndex + 1" in marker_layout,
     "NORTH/EAST and SOUTH/WEST marker spans must match ClipboardParcel's edge origins")
for token in ("NORTH", "EAST", "SOUTH", "WEST", "duplicate collapse", "bounds validation"):
    must(token in marker_probe, f"cutout marker probe missing {token}")

version = "R54"
must(f"<version>{version}</version>" in pom and f"version: {version}" in plugin_yml,
     "Maven and plugin versions must both identify R54")
must("<finalName>Metropolis_R54_DEV</finalName>" in pom,
     "JAR name must retain the R54 release number")

print("PASS R54: complete grid first, side-by-side district/category columns, bespoke plots, CONFIG variant clusters, one-time floors and edge-slab cutouts")
