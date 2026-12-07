#!/usr/bin/env python3
"""R82 source contracts for the integrated signs, creek and PlotWorld corrections."""
from pathlib import Path
import zipfile

ROOT = Path(__file__).resolve().parents[2]
def read(path):
    return (ROOT / path).read_text(encoding="utf-8")
def require(condition, message):
    if not condition:
        raise SystemExit("FAIL R82 integrated audit: " + message)

signs = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/MunicipalSignPlacer.java")
plugin = read("src/main/java/ch/k42/metropolis/plugin/MetropolisPlugin.java")
generator = read("src/main/java/ch/k42/metropolis/commands/PlotworldChunkGenerator.java")
plotSquared = read("src/main/java/ch/k42/metropolis/commands/PlotSquaredPlotworld.java")
markers = read("src/main/java/ch/k42/metropolis/commands/PlotworldSelectionMarkerService.java")
index = read("src/main/java/ch/k42/metropolis/commands/PlotworldPlotIndex.java")
plot_command = read("src/main/java/ch/k42/metropolis/commands/CommandMetroPlot.java")
metro = read("src/main/java/ch/k42/metropolis/commands/CommandMetro.java")
urban = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/UrbanGrid.java")
layout = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/farm/FarmLayout.java")
pom = read("pom.xml")
plugin_yml = read("src/main/resources/plugin.yml")

# Third-party compatibility hook: the runtime generator FQCN for every
# PlotWorld name must not contain "metropolis", which LOSTLootz uses as its
# metropolisOnly discriminator. The underlying Metropolis generator remains
# the implementation via inheritance.
plotworld_hook = read("src/main/java/ch/k42/plotworld/PlotworldChunkGenerator.java")
require("return new ch.k42.plotworld.PlotworldChunkGenerator(this);" in plugin
        and "return new ch.k42.plotworld.PlotworldChunkGenerator(this, false);" in plugin,
        "current and legacy PlotWorld worlds must use the neutral runtime generator identity")
require("package ch.k42.plotworld;" in plotworld_hook
        and "extends ch.k42.metropolis.commands.PlotworldChunkGenerator" in plotworld_hook
        and '"metropolis"' in plotworld_hook
        and "PlotworldChunkGenerator(MetropolisPlugin plugin, boolean directTopology)" in plotworld_hook,
        "PlotWorld compatibility wrapper must preserve Metropolis generation outside the metropolis package")
require("public class PlotworldChunkGenerator" in generator
        and "public final class PlotworldChunkGenerator" not in generator,
        "base PlotWorld generator must allow the neutral compatibility wrapper")
require("LOSTLootz" not in plugin_yml and "LOSTLootz" not in pom,
        "Metropolis must not add a LOSTLootz dependency or plugin implementation")

# Route text is passed once and rendered twice at opposite yaws.
require("String routeText, String assembly" in signs, "sign helper must accept one route string")
require(signs.count("frontYaw, routeText, assembly") == 1
        and signs.count("backYaw, routeText, assembly") == 1,
        "both opposing text displays must receive identical route text")
require("String identicalFaceText = boundedText(routeText, \"ROAD\")" in signs
        and "labelFrontTextKey, PersistentDataType.STRING, identicalFaceText" in signs
        and "labelBackTextKey, PersistentDataType.STRING, identicalFaceText" in signs,
        "front/back persisted text must be identical")
require("mast.setBlock(Material.IRON_BARS.createBlockData())" in signs,
        "automatic post mast must use straight vertical iron bars")
require("Material.CHAIN" not in signs, "sign mast must not use chains")
require("STREET_FACE_HEIGHT_MODEL_UNITS = 8.25d" in signs
        and "8.125d / MODEL_UNITS_PER_BLOCK" in signs,
        "street text layout must be vertically centred in the new shorter panel")
require("double backOffset = LABEL_FACE_OFFSET;" in signs
        and "STREET_FACE_THICKNESS_MODEL_UNITS" not in signs,
        "new symmetric face planes must use equal outward text offsets")

# Existing worlds/chunks receive topology-driven sign backfill at enable and
# world load. No road-block scan is introduced.
require("scheduleMunicipalSignBackfillForLoadedWorlds" in plugin
        and "scheduleMunicipalSignBackfill(event.getWorld())" in plugin
        and "populateLoadedChunk(world.getChunkAt(x, z))" in plugin,
        "loaded-world municipal sign backfill is missing")

# Disable all vanilla generation stages while preserving custom finite-grid
# generateNoise() painting; outside the finite topology is intentionally empty.
for stage in ("shouldGenerateNoise", "shouldGenerateSurface", "shouldGenerateCaves",
              "shouldGenerateStructures", "shouldGenerateMobs", "shouldGenerateDecorations"):
    block = generator[generator.index(" " + stage + "("):]
    block = block[:block.index("\n    }") + 6]
    require("return false;" in block, f"{stage} must disable Vanilla generation")
require("indicatorSlabForPlot" in generator
        and "Material.RESIN_BRICK_SLAB : Material.SMOOTH_STONE_SLAB" in generator,
        "schematic/unclaimed indicator slab materials are not differentiated")
require("west != Material.SMOOTH_STONE_SLAB" in plotSquared
        and "An unclaimed grass plot is missing its smooth-stone slab indicator ring" in plotSquared,
        "unclaimed ring verification must require smooth-stone slabs")
require("west != Material.RESIN_BRICK_SLAB" in plotSquared
        and "does not have a complete resin-brick slab perimeter" in plotSquared,
        "schematic ring verification must continue to require resin-brick slabs")
require("surface != Material.GRAY_CONCRETE" in plotSquared,
        "gray-concrete separator surface verification must remain unchanged")

# Visual BlockDisplay and Interaction entity origins both use the block centre.
require("world.spawn(hitboxCenter, BlockDisplay.class)" in markers
        and "marker.visual.teleport(hitboxCenter)" in markers
        and "new Vector3f(-displayScale / 2f" in markers,
        "PlotWorld marker entity/visual is not centred in its positional block")

# Standing at the visible title or clicking the asset perimeter resolves the
# immutable source identity, not a neighbouring PlotSquared buffer claim.
require("z >= plot.minZ - 5 && z <= plot.minZ - 1" in index,
        "visible schematic title pad is not part of source-plot lookup")
require("static Plot atBorder(World world, Location location)" in index,
        "schematic perimeter click cannot resolve source CONFIG identity")
require(plot_command.count("persistPlacedSchematicCutouts(player, clicked.getLocation())") == 3,
        "completed cutout creation/removal paths must auto-persist CONFIG")
require("copyOriginalConfigForAuthoring(plot)" in plot_command
        and "writeJsonAtomically(configPath, config)" in plot_command,
        "automatic CONFIG persistence must use source mapping and atomic writer")

# Land schematics retain their original Y anchor; only water/boat slots move
# one block down to meet the generated water surface.
require("SchematicPlotLayout.isWaterSlot(entry.slot.request) ? 1 : 2" in metro,
        "boat-only one-block waterline correction is missing")

# A creek landing must be a real ordinary street. Highway, creek-owned and
# natural shore cells cannot be rewritten into a bridge approach.
approach_start = urban.index("private java.util.List<int[]> creekApproachPath(")
approach_end = urban.index("private boolean hasReciprocalPlannedRoadNeighbour(", approach_start)
approach = urban[approach_start:approach_end]
require("parcel instanceof RoadParcel" in approach
        and "parcel instanceof HighwayParcel" not in approach,
        "bridge landing must be an existing ordinary street, not a highway")
require("creekRoadCells.contains(key)" in approach
        and "creekPerimeterCells.contains(key)" in approach
        and "hasAdjacentHighway(x, z)" in approach,
        "creek-owned approaches and highway-adjacent duplicate roads must be rejected")
require("this.setParcel(point[0], point[1]" not in urban
        and "No dry terrain is reserved, rewritten or newly painted for this bridge." in urban,
        "bridge transaction must not manufacture dry approach roads")
require("this.planMissileSilo(gy, used);" in layout,
        "R57 minimal missile silo planner must remain active")

# Keep the exact R57 overlay as the only source for its nine classes; two
# temporary direct-source copies would otherwise create duplicate FQCNs.
overlay = ROOT / "src/main/resources/metropolis/r57-minimal-silo-sources.zip"
expected = {
    "ch/k42/metropolis/grid/urbanGrid/farm/FarmMissileSilo.java",
    "ch/k42/metropolis/grid/urbanGrid/farm/FarmMissileSiloGeometry.java",
    "ch/k42/metropolis/grid/urbanGrid/farm/MissileSiloCanvas.java",
    "ch/k42/metropolis/grid/urbanGrid/farm/MissileSiloProps.java",
    "ch/k42/metropolis/grid/urbanGrid/farm/MissileSiloShaft.java",
    "ch/k42/metropolis/grid/urbanGrid/farm/MissileSiloTunnels.java",
    "ch/k42/metropolis/grid/urbanGrid/farm/MissileSiloRooms.java",
    "ch/k42/metropolis/grid/urbanGrid/farm/MissileSiloFacility.java",
    "ch/k42/metropolis/grid/urbanGrid/farm/MissileSiloSurface.java",
}
require(overlay.is_file(), "R57 minimal source ZIP is missing")
with zipfile.ZipFile(overlay) as archive:
    actual = {name for name in archive.namelist() if name.endswith(".java")}
require(actual == expected, "R57 package must contain the exact nine source files and no removed silo designs")
require(not (ROOT / "src/main/java/ch/k42/metropolis/grid/urbanGrid/farm/FarmMissileSilo.java").exists()
        and not (ROOT / "src/main/java/ch/k42/metropolis/grid/urbanGrid/farm/FarmMissileSiloGeometry.java").exists(),
        "R57 source classes must be compiled from the archive exactly once")
require("<version>R82</version>" in pom
        and "<finalName>Metropolis_R82_DEV</finalName>" in pom
        and "version: R82" in plugin_yml,
        "R82 Maven/JAR/plugin versions do not agree")
print("PASS R82 integrated audit: twin-face sign text, loaded-chunk backfill, strict creek landings, separate plot rings, cutouts, centred markers, boat waterline and exact R57 silo overlay.")
