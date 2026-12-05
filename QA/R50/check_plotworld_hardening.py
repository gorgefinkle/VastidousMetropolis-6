from pathlib import Path

root = Path(__file__).resolve().parents[2]

def read(path):
    return (root / path).read_text(encoding="utf-8")

provider = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/clipboard/ClipboardProviderDB.java")
start = provider.index("getInitialSchematicFiles()")
end = provider.index("public List<Clipboard> getRoadFit(RoadType roadType)", start)
inventory = provider[start:end]
assert 'new File("plugins/Metropolis/cache")' in inventory
assert "listFiles(File::isDirectory)" in inventory
assert "this.clipstore.values()" not in inventory
assert "Schematic cache group '" in inventory
assert 'new File(folder, "STREET.schem")' in inventory
assert 'new File(folder, "NORTH.schem")' in inventory
assert "neither STREET.schem nor NORTH.schem" in inventory
assert "missing or invalid CONFIG.json" in inventory
assert "EAST.schem" not in inventory
assert "SOUTH.schem" not in inventory
assert "NORTH_M.schem" not in inventory

command = read("src/main/java/ch/k42/metropolis/commands/CommandMetro.java")
assert "validatePlotworldSources(schematics)" in command
assert command.index("validatePlotworldSources(schematics)") < command.index("WorldCreator creator")
validation_start = command.index("private static void validatePlotworldSources")
validation_end = command.index("private static void configureWorld", validation_start)
validation = command[validation_start:validation_end]
assert "isFile()" in validation and "canRead()" in validation and "length() == 0L" in validation
assert "getCanonicalPath()" in validation and "seen.add(canonical)" in validation
assert "ClipboardFormats.findByFile(schematic)" in validation
assert "SchematicConfig.fromFile(configFile)" in validation
assert "no world was created" in command
assert ".metropolis-plotworld-in-progress" in command
assert ".metropolis-plotworld-complete" in command
assert ".metropolis-plotworld-failed" in command
assert "ForwardExtentCopy copy = new ForwardExtentCopy" in command
assert "Operations.complete(copy)" in command
assert "buildChunkSlices(" in command and "pasteSlice(" in command
assert "DecayProvider" not in command
assert "MetropolisGenerator" not in command
generator = read("src/main/java/ch/k42/metropolis/commands/PlotworldChunkGenerator.java")
assert "Material.BEDROCK" in generator
assert "Material.GRASS_BLOCK" in generator and "Material.STONE_BRICKS" in generator
assert "material == 1" in generator and "? Material.GRASS_BLOCK : Material.STONE_BRICKS" in generator
assert "Material.GREEN_CONCRETE" not in generator and "Material.WHITE_CONCRETE" not in generator
assert "? Material.GRASS_BLOCK : Material.STONE_BRICKS" in generator
assert "buildSurfaceLookup(layout)" in generator
assert "Material.DIRT" in generator and "Material.STONE" in generator
assert "getDefaultPopulators(World world)" in generator
assert "return List.of();" in generator
assert "new CavePopulator" not in generator
assert "new OrePopulator" not in generator
assert "new BedrockFloorPopulator" not in generator
assert "getDefaultPopulators(World world)" in generator
assert "return false;" in generator
assert "extends ChunkGenerator" in generator
assert "VanillaWilderness" not in generator
assert "creator.generator(new PlotworldChunkGenerator(plugin, plan))" in command
assert "new SchematicPlotLayout().plan(requests)" in command
grid_start = command.index("private void processGridChunk()")
grid_end = command.index("private List<int[]> reservationShapes()", grid_start)
assert ".setType(" not in command[grid_start:grid_end]
assert ".setBlock(" not in command[grid_start:grid_end]
assert "gridTotalChunks = Math.multiplyExact(width, depth)" in command
assert "nextGridChunkX = minGridChunkX" in command
assert "nextGridChunkZ = minGridChunkZ" in command
assert command.index("if (gridProcessedChunks < gridTotalChunks)") < command.index("if (activeIndex < activePlots.size())")

layout = read("src/main/java/ch/k42/metropolis/commands/SchematicPlotLayout.java")
assert "GAP_BLOCKS = 16" in layout
assert "GROUP_GAP_CHUNKS = 3" in layout
assert "WORLD_MARGIN_CHUNKS = 1" in layout

plugin_yml = read("src/main/resources/plugin.yml")
assert "usage: /metro plotworld" in plugin_yml
pom = read("pom.xml")
import re
pom_version = re.search(r"<version>([^<]+)</version>", pom).group(1)
plugin_version = re.search(r"^version: (.+)$", plugin_yml, re.MULTILINE).group(1).strip()
assert plugin_version == pom_version
assert plugin_version in {
    "0.1.66-R50-Plotworld-Hardening",
    "0.1.67-R51-Physical-Sign-Blocks",
    "0.1.68-R52-Chunked-Plotworld",
    "0.1.69-R52-Placement-Fix",
    "0.1.70-R52-ChunkAligned-FilledPlots",
    "0.1.71-R52-Plotworld-Progress",
    "0.1.72-R52-LiveForceTeleport",
    "0.1.73-R53-GridRectangles",
    "0.1.74-GridRectangles-Iteration-2",
    "R53",
    "R54",
}
expected_final_name = (
    "Metropolis_R54_DEV"
    if plugin_version == "R54"
    else "Metropolis_R53_DEV"
    if plugin_version == "R53"
    else
    "Metropolis_R50_Plotworld_Hardening_DEV"
    if plugin_version.startswith("0.1.66-R50")
    else "Metropolis_R51_Physical_Sign_Blocks_DEV"
    if plugin_version.startswith("0.1.67-R51")
    else "Metropolis_R52_Chunked_Plotworld_DEV"
    if plugin_version.startswith("0.1.68-R52")
    else "Metropolis_R52_1_Plotworld_Placement_Fix_DEV"
    if plugin_version.startswith("0.1.69-R52")
    else "Metropolis_R52_2_Chunk_Aligned_Filled_Plots_DEV"
    if plugin_version.startswith("0.1.70-R52")
    else "Metropolis_Plotworld_GridRectangles_Iteration_2_DEV"
    if plugin_version.startswith("0.1.74-GridRectangles-Iteration-2")
    else "Metropolis_Plotworld_GridRectangles_DEV"
    if plugin_version.startswith("0.1.73-R53")
    else "Metropolis_Plotworld_LiveForceTeleport_DEV"
    if plugin_version.startswith("0.1.72-R52")
    else "Metropolis_Plotworld_Progress_DEV"
)
assert f"<finalName>{expected_final_name}</finalName>" in pom

print("R50 schematic plotworld hardening source audit passed")
