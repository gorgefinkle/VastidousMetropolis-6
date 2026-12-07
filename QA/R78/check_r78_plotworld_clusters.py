#!/usr/bin/env python3
"""Static acceptance audit for R78's exact one-chunk PlotWorld and clusters."""
from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[2]

def read(path: str) -> str:
    return (ROOT / path).read_text(encoding="utf-8")

def require(condition: bool, message: str) -> None:
    if not condition:
        raise SystemExit("R78 acceptance audit failed: " + message)

POM = read("pom.xml")
PLUGIN = read("src/main/resources/plugin.yml")
LAYOUT = read("src/main/java/ch/k42/metropolis/commands/SchematicPlotLayout.java")
P2 = read("src/main/java/ch/k42/metropolis/commands/PlotSquaredPlotworld.java")
GEN = read("src/main/java/ch/k42/metropolis/commands/PlotworldChunkGenerator.java")
MASK = read("src/main/java/ch/k42/metropolis/commands/PlotworldTerrainMask.java")
COMMAND = read("src/main/java/ch/k42/metropolis/commands/CommandMetro.java")
EDIT = read("src/main/java/ch/k42/metropolis/commands/PlotWorldEditProtection.java")
BOUNDARY = read("src/main/java/ch/k42/metropolis/commands/PlotWorldBoundaryProtection.java")
RESIZE = read("src/main/java/ch/k42/metropolis/commands/CommandMetroPlot.java")
HEIGHT_MARKERS = read("src/main/java/ch/k42/metropolis/commands/PlotworldHeightMarkerService.java")
HEIGHT_LAYOUT = read("src/main/java/ch/k42/metropolis/commands/PlotworldHeightMarkerLayout.java")
HEIGHT_PROBE = read("QA/R77/PlotworldHeightMarkerLayoutProbe.java")
MUNICIPAL_BLOCKS = read("src/main/resources/craftengine/metropolis_signs/configuration/blocks/municipal_signs.yml")
CUTOUT_LAYOUT = read("src/main/java/ch/k42/metropolis/commands/CutoutMarkerLayout.java")
IMPORTER = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/clipboard/ClipboardImporter.java")
CLIPBOARD_DB = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/clipboard/ClipboardProviderDB.java")
CRAFTENGINE = read("src/main/java/ch/k42/metropolis/plugin/CraftEngineContribution.java")
SIGN_PLACER = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/MunicipalSignPlacer.java")
LAYOUT_PROBE = read("src/test/java/ch/k42/metropolis/commands/SchematicPlotLayoutProbe.java")
MASK_PROBE = read("src/test/java/ch/k42/metropolis/commands/PlotworldTerrainMaskProbe.java")
CUTOUT_PROBE = read("QA/R68/CutoutMarkerLayoutProbe.java")

require("<version>R78</version>" in POM, "Maven version must be R78")
require("<finalName>Metropolis_R78_DEV</finalName>" in POM, "Maven finalName must be versioned R78")
require("version: R78" in PLUGIN, "plugin.yml must identify R78")
require("api-version: '26.2'" in PLUGIN, "Paper API version changed unexpectedly")

# Exact P2 cell geometry: one 16x16 cell per physical chunk, no native road strip.
require("PLOT_WIDTH_BLOCKS = 16" in LAYOUT and "ROAD_WIDTH_BLOCKS = 0" in LAYOUT
        and "PLOT_PERIOD_BLOCKS = 16" in LAYOUT,
        "planner must use a 16-block cell with zero native PlotSquared road width")
require("return Math.toIntExact(((long) dimension + PLOT_WIDTH_BLOCKS - 1L) / PLOT_WIDTH_BLOCKS);" in LAYOUT,
        "schematic dimensions must use ceiling division by one 16-block chunk")
require("area.ROAD_WIDTH = ROAD_BLOCKS;" in P2 and "area.PLOT_WIDTH = PLOT_BLOCKS;" in P2,
        "the PlotSquared model must use zero native roads and 16-block plots")
require('".plot.size", PLOT_BLOCKS' in P2 and '".road.width", ROAD_BLOCKS' in P2,
        "zero-road geometry must be persisted for subsequent server restarts")
require('".road.offset.x", ROAD_OFFSET' in P2 and '".road.offset.z", ROAD_OFFSET' in P2,
        "zero origin must also persist across restarts")
require("expectedRegionWidth = Math.multiplyExact(slot.plotWidth, PLOT_BLOCKS)" in P2
        and "expectedRegionLength = Math.multiplyExact(slot.plotLength, PLOT_BLOCKS)" in P2,
        "the live P2 merged claim must equal the exact chunk-rounded footprint")
require("areaBounds.getMinimumPoint().x() != -1" in P2
        and "areaBounds.getMaximumPoint().x() != plan.widthPlots * 16" in P2,
        "P2's one-block region wrapper must be distinguished from the actual grid")

# Hierarchical 2D clusters: family micro-clusters, context clusters, then global pack.
require("Map<String, List<Request>> grouped = new TreeMap<>()" in LAYOUT
        and "packCluster(entry.getKey(), entry.getValue())" in LAYOUT,
        "each context/type must be packed as its own cluster")
require("Map<String, List<Request>> familyRequests = new LinkedHashMap<>()" in LAYOUT
        and "new RectItem(request.stableKey,\n                        Math.addExact(width, 1), Math.addExact(depth, 1)" in LAYOUT,
        "variant families must be packed as padded, indivisible micro-clusters")
require("PackResult familyPack = packWithClaimAllowance(familyItems, CONTEXT_UTILIZATION);" in LAYOUT
        and "clusterRectangles.add(new RectItem(cluster.key" in LAYOUT,
        "family rectangles must be grouped before separate context clusters are packed")
require("return \"00:BOATS\"" in LAYOUT
        and 'return "10:BUILD:" + contextName(request.context);' in LAYOUT
        and 'return "20:FILLER:" + contextName(request.context);' in LAYOUT,
        "boats and context-based BUILD/FILLER assets must have separate cluster identities")
require("case SHORE -> 0;" in LAYOUT and "case MID -> 1;" in LAYOUT and "case DEEP -> 2;" in LAYOUT,
        "boat depth-tier cluster order must remain SHORE, MID, DEEP")
require("adjacencyPenalty" not in LAYOUT,
        "context grouping cannot remain a late geometric tie-break")
require("neighborsAcrossGutters" in LAYOUT
        and "other.plotX + other.plotWidth + 1 == slot.plotX" in LAYOUT
        and "slot.plotX + slot.plotWidth + 1 == other.plotX" in LAYOUT,
        "source anchoring must account for the explicit separator cell between asset footprints")
require("config.getCloneRadiusVariantKey()" in COMMAND and "config.getVariantKey()" in COMMAND
        and "config.getBuildName()" not in COMMAND[COMMAND.index("private PlotEntry readPlotMetadata"):COMMAND.index("private List<ContextType> safeContexts")],
        "micro-clusters must use explicit variantGroup or exact config identity, never buildName collisions")

# Concrete separator chunks are explicit roles and cannot become claims.
require("public final List<Cell> separatorCells" in LAYOUT
        and "separatorCells.add(cellKey(0, z))" in LAYOUT
        and "separatorCells.add(cellKey(width - 1, z))" in LAYOUT,
        "outer concrete separators must be included in the topology plan")
require("reserveSeparatorCells(plan.separatorCells)" in P2
        and "cell.setOwner(DBFunc.SERVER)" in P2
        and "cell.setFlag(ServerPlotFlag.SERVER_PLOT_TRUE)" in P2,
        "each concrete separator PlotSquared cell must be server-reserved")
require("FILE_NAME = \"plotworld-topology-v4.bin\"" in MASK
        and "FORMAT_VERSION = 4" in MASK
        and "assetCells" in MASK and "separatorCells" in MASK and "waterCells" in MASK,
        "topology v4 must store asset, separator and water roles separately")
require("topology.isSeparatorCell(chunkX, chunkZ)" in GEN
        and "Material.GRAY_CONCRETE" in GEN
        and "data.setRegion(0, floorY, 0, 16, floorY + 1, 16, NON_PLOT_SURFACE)" in GEN,
        "every non-plot separator chunk must get one full 16x16 gray-concrete surface")
require("generateEastRoadChunk" not in GEN and "generateSouthRoadChunk" not in GEN
        and "generateRoadIntersection" not in GEN and "Math.floorMod(chunkX, 2)" not in GEN,
        "the legacy road-strip/intersection/checkerboard generator must be removed")
require("drawAssetPerimeter" in GEN and "Material.RESIN_BRICK_SLAB" in GEN,
        "schematic perimeter slabs must remain on the separator side without changing ground material")
require("currentTopology.isSeparatorCell(Math.floorDiv(x, 16), Math.floorDiv(z, 16))" in EDIT
        and "PlotWorldEditRules.mayEditRoad(player.isOp(), roadDestructible)" in EDIT
        and "if (currentTopology == null) return false;" in EDIT
        and "topologyLoadAttempted" in EDIT,
        "concrete separators must be protected and missing topology must fail closed")
require("min.x() + 1" in BOUNDARY
        and "max.x() - 1" in BOUNDARY,
        "the world-boundary guard must exclude PlotSquared's one-block wrapper")
require("if (chunks < 1 || chunks > 32)" in RESIZE and "int cells = chunks;" in RESIZE,
        "claim resize must now use exact one-chunk cell increments")

# Executable probes exercise the actual production planner and mask code.
require("farm-variants" in LAYOUT_PROBE and "CONFIG variants are an even tighter priority tier" in LAYOUT_PROBE
        and 'clusters.get("00:BOATS")' in LAYOUT_PROBE,
        "layout probe must cover linked variants and the unified boat cluster")
require("plotworld-topology-v4.bin" in MASK and "isSeparatorCell" in MASK_PROBE
        and "isOrdinaryPlotChunk" in MASK_PROBE and "isWaterCell" in MASK_PROBE,
        "mask probe must validate persisted asset/separator/water/claimable partition")
require("topology.isWaterCell(chunkX, chunkZ)" in GEN
        and "Material.WATER" in GEN and "generatePlotCell(data, floorY, minY" in GEN,
        "OCEAN boat asset cells must generate water rather than a grass/dirt/stone land substrate")

# Cutout editing is a real two-endpoint right-click interaction, not a one-block toggle.
require("Action.RIGHT_CLICK_BLOCK" in RESIZE and "pendingCutouts" in RESIZE
        and "markersBetweenEndpoints" in RESIZE,
        "cutout authoring must select two endpoints with right-click and fill the complete span")
require("removeCutoutRun" in RESIZE and "event.getAction() != Action.RIGHT_CLICK_BLOCK" in RESIZE
        and "BlockBreakEvent" not in RESIZE,
        "cutout deletion must right-click an endpoint; block destruction is not an editing gesture")
require("canAuthorCutout" in RESIZE and "DBFunc.SERVER.equals(owner)" in RESIZE
        and "base.isDenied(playerId)" in RESIZE and "member.isDenied(playerId)" in RESIZE,
        "cutout editing must reject server-reserved, denied, and unowned plot cells")
require("borderEdgePositions" in CUTOUT_LAYOUT and "markersBetweenEndpoints" in CUTOUT_LAYOUT,
        "all four edge coordinates and reversed/single click endpoint order must be independently testable")
require("borderEdgePositions" in CUTOUT_PROBE and "markersBetweenEndpoints" in CUTOUT_PROBE
        and "two-click cutout roles must be canonical" in CUTOUT_PROBE,
        "the CI-executed cutout layout probe must cover all sides and two-click endpoint order")
require("selectionMinimumY" in RESIZE and "world.getMinHeight()" in RESIZE
        and "Air below that plane" in RESIZE
        and 'throw new IOException("A cutout endpoint is still pending.' in RESIZE,
        "new claim selection/export must include below-floor structures and reject incomplete two-click cutouts")
require('for (String key : List.of("cutouts", "cutoutN", "cutoutE", "cutoutS", "cutoutW"))' in RESIZE
        and "if (scan == null || !scan.hasMarkers()) return;" in RESIZE,
        "saving a clean border must clear stale CONFIG cutout fields instead of preserving old spans")

# import/ is immutable source; derived data and authoring copies live elsewhere.
require('new File("plugins/Metropolis/import")' in IMPORTER
        and 'new File("plugins/Metropolis/cache")' in IMPORTER
        and 'new File("plugins/Metropolis/done")' not in IMPORTER
        and "writeCachedGroundLevelY" in IMPORTER
        and 'Files.writeString(sourcePath' not in IMPORTER,
        "import processing must read immutable import/ and write derived groundLevelY only into cache/")
require('new File("plugins/Metropolis/import")' in CLIPBOARD_DB
        and 'new File("plugins/Metropolis/done/Import")' not in CLIPBOARD_DB,
        "PlotWorld must read the live immutable import/ source, not done/ snapshots")
require('resolve("newimports")' in RESIZE
        and '.resolve(".authoring-configs")' in RESIZE,
        "authoring and export output must be separate from the immutable import source")

# CraftEngine follows its pack layout and exposes actionable registry readiness.
require('"resourcepack/assets/metropolis/models/item/road_sign.json"' in CRAFTENGINE
        and '"resourcepack/assets/metropolis/models/item/highway_sign.json"' in CRAFTENGINE
        and 'relative.startsWith("resourcepack/")' in CRAFTENGINE
        and 'relative.substring("resourcepack/".length())' in CRAFTENGINE,
        "CraftEngine models must map their embedded assets into the runtime resourcepack/assets folder")
require("readinessDiagnostic" in SIGN_PLACER and "missing registry IDs" in SIGN_PLACER
        and "CraftEngineReloadEvent observed" in SIGN_PLACER,
        "municipal sign readiness must report exactly which CraftEngine IDs or reload stage is missing")

# Vertical bounds are persistent sign block entities in the free gutter, not monsters.
require('"plot_height_marker_role"' in HEIGHT_MARKERS and '"plot_height_marker_plot"' in HEIGHT_MARKERS
        and '"plot_height_marker_target_y"' in HEIGHT_MARKERS
        and 'block.setType(Material.OAK_SIGN, false)' in HEIGHT_MARKERS
        and 'marker.update(true, false)' in HEIGHT_MARKERS
        and 'marker.setWaxed(true)' in HEIGHT_MARKERS
        and 'PlotworldHeightMarkerLayout.position' in HEIGHT_MARKERS
        and 'world.spawn(destination, Slime.class)' not in HEIGHT_MARKERS,
        "LOWER/UPPER bounds must be persistent sign block entities and must not spawn monsters in Peaceful")
require('Math.floorDiv(maxX, 16)' in HEIGHT_LAYOUT and 'Math.addExact(lastSchematicChunkX, 1)' in HEIGHT_LAYOUT
        and 'Math.multiplyExact(gutterChunkX, 16)' in HEIGHT_LAYOUT
        and 'Math.floorDiv(lower.x(), 16) == 9' in HEIGHT_PROBE and 'lower.x() == 152' in HEIGHT_PROBE,
        "marker block entities must occupy the next explicit concrete-gutter chunk, not a water-backed asset cell")
require(MUNICIPAL_BLOCKS.count("type: sugar_cane") == 4
        and 'type: tripwire' not in MUNICIPAL_BLOCKS
        and MUNICIPAL_BLOCKS.count('id: transparent') == 4,
        "all four sign appearances must restore the previously working transparent sugar_cane carrier; CraftEngine's missing internal mapping is a server resource issue")
require('"plot_height_marker_saved_name"' in HEIGHT_MARKERS
        and "String savedName(" in HEIGHT_MARKERS and "void setSavedName(" in HEIGHT_MARKERS
        and "void rebind(" in HEIGHT_MARKERS,
        "the plot-to-newimports filename association must be persistent PlotWorld entity metadata, not CONFIG fields")
require("heightMarkers.savedName(player.getWorld()" in RESIZE
        and "heightMarkers.setSavedName(player.getWorld()" in RESIZE
        and "heightMarkers.rebind(world" in RESIZE,
        "saved filenames and marker positions must survive reselection and pre-build claim resizing")
require('"height".equalsIgnoreCase(args[0])' in RESIZE
        and 'List.of("lower", "upper")' in RESIZE
        and "heightMarkers.findY" in RESIZE,
        "players must be able to reposition either vertical marker and saves must read their actual Y values")
require("heightMarkers.ensureForPlacedSchematic(world, placedPlot)" in COMMAND
        and "plot.minY" in HEIGHT_MARKERS and "plot.height - 1" in HEIGHT_MARKERS,
        "each schematic placement must automatically create default LOWER/UPPER markers from its actual vertical bounds")
require("PlotworldHeightBounds.resolve" in RESIZE
        and "copy.setCopyingEntities(false)" in RESIZE
        and "ensureHeightMarkers(player.getWorld(), plot, vertical.minY(), vertical.maxY())" in RESIZE,
        "resaves must use the marker bounds, keep marker entities out of schematics, and restore missing plot-only markers")
config_save = RESIZE[RESIZE.index("JsonObject savedConfig = null;"):RESIZE.index("temporarySchematic = folder.resolve")]
require("heightMarker" not in config_save and "lowerY" not in config_save and "upperY" not in config_save,
        "vertical marker metadata must never be serialized into schematic CONFIG files")
require("plot.savedName != null ? plot.savedName" in RESIZE
        and "replacingOwnSave" in RESIZE and "temporarySchematic" in RESIZE
        and "backupSchematic" in RESIZE and "moveReplace" in RESIZE,
        "the selected plot may atomically resave its own previous output without overwriting another plot's files")
require("boolean directional = landmark || !scan.east.isEmpty()" in RESIZE
        and "|| !scan.south.isEmpty() || !scan.west.isEmpty()" in RESIZE
        and 'addCutoutField(config, "cutoutN", scan.north)' in RESIZE,
        "all four perimeter sides can be persisted through directional cutout fields while NORTH-only keeps legacy cutouts[]")
require("PlotworldHeightBoundsProbe" in read("QA/R74/PlotworldHeightBoundsProbe.java"),
        "vertical bound resolution must have an executable regression probe")

# Compile and run the pure bounds helper before Maven packaging. This keeps the
# extra regression test inside the existing QA step without changing workflow
# permissions or asking the Actions bot to rewrite workflow files.
with tempfile.TemporaryDirectory(prefix="r78-height-bounds-") as output:
    subprocess.run([
        "javac", "-d", output,
        str(ROOT / "src/main/java/ch/k42/metropolis/commands/PlotworldHeightBounds.java"),
        str(ROOT / "QA/R74/PlotworldHeightBoundsProbe.java"),
    ], cwd=ROOT, check=True)
    subprocess.run([
        "java", "-cp", output,
        "ch.k42.metropolis.commands.PlotworldHeightBoundsProbe",
    ], cwd=ROOT, check=True)

print("R78 acceptance audit passed: one-chunk PlotSquared cells and 2D clusters; protected gutters; water-only boat footprints; "
      "two-click four-side cutouts and clearing persistence; persistent LOWER/UPPER height markers and safe resaves; immutable import/cache/newimports separation; CraftEngine pack diagnostics.")
