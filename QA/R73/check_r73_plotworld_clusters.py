#!/usr/bin/env python3
"""Static acceptance audit for R73's exact one-chunk PlotWorld and clusters."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]

def read(path: str) -> str:
    return (ROOT / path).read_text(encoding="utf-8")

def require(condition: bool, message: str) -> None:
    if not condition:
        raise SystemExit("R73 acceptance audit failed: " + message)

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
LAYOUT_PROBE = read("src/test/java/ch/k42/metropolis/commands/SchematicPlotLayoutProbe.java")
MASK_PROBE = read("src/test/java/ch/k42/metropolis/commands/PlotworldTerrainMaskProbe.java")

require("<version>R73</version>" in POM, "Maven version must be R73")
require("<finalName>Metropolis_R73_DEV</finalName>" in POM, "Maven finalName must be versioned R73")
require("version: R73" in PLUGIN, "plugin.yml must identify R73")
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
require("FILE_NAME = \"plotworld-topology-v3.bin\"" in MASK
        and "FORMAT_VERSION = 3" in MASK
        and "assetCells" in MASK and "separatorCells" in MASK,
        "topology v3 must store asset and separator roles separately")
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
require("plotworld-topology-v3.bin" in MASK and "isSeparatorCell" in MASK_PROBE
        and "isOrdinaryPlotChunk" in MASK_PROBE,
        "mask probe must validate persisted asset/separator/claimable partition")

print("R73 acceptance audit passed: exact one-chunk P2 cells; 2D context clusters with protected variant micro-clusters; "
      "one-chunk gray-concrete separators; topology v3 and protected claims; version metadata and resize alignment.")
