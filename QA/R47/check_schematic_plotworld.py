from pathlib import Path

root = Path(__file__).resolve().parents[2]
def read(path):
    return (root / path).read_text(encoding="utf-8")

provider = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/clipboard/ClipboardProviderDB.java")
start = provider.index("getInitialSchematicFiles()")
end = provider.index("public List<Clipboard> getRoadFit(RoadType roadType)", start)
base_sources = provider[start:end]
assert 'new File(folder, "STREET.schem")' in base_sources
assert 'new File(folder, "NORTH.schem")' in base_sources
assert "EAST.schem" not in base_sources
assert "SOUTH.schem" not in base_sources
assert "NORTH_M.schem" not in base_sources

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

command = read("src/main/java/ch/k42/metropolis/commands/CommandMetro.java")
assert 'PLOTWORLD_NAME = "plotworld-r54"' in command
assert "ForwardExtentCopy copy = new ForwardExtentCopy" in command
assert "Operations.complete(copy)" in command
assert "buildChunkSlices(" in command and "pasteSlice(" in command
assert "DecayProvider" not in command
assert "processGridChunk()" in command and "gridTotalChunks" in command
grid_start = command.index("private void processGridChunk()")
grid_end = command.index("private List<int[]> reservationShapes()", grid_start)
assert ".setType(" not in command[grid_start:grid_end]
assert ".setBlock(" not in command[grid_start:grid_end]
assert "nextGridChunkX = minGridChunkX" in command
assert "nextGridChunkZ = minGridChunkZ" in command
assert command.index("if (gridProcessedChunks < gridTotalChunks)") < command.index("if (activeIndex < activePlots.size())")
assert "creator.generator(new PlotworldChunkGenerator(plugin, plan))" in command
assert "new SchematicPlotLayout().plan(requests)" in command
assert "getInitialSchematicFiles()" in command
assert "new SchematicPlotLayout()" in command
assert "ACTIVE_MARKER" in command and "COMPLETE_MARKER" in command

layout = read("src/main/java/ch/k42/metropolis/commands/SchematicPlotLayout.java")
assert "public Plan plan(List<Request> requests)" in layout
assert "GAP_BLOCKS = 16" in layout
assert "MAX_ROW_WIDTH_BLOCKS" in layout
assert "GROUP_GAP_CHUNKS = 3" in layout
assert "WORLD_MARGIN_CHUNKS = 1" in layout

plugin_yml = read("src/main/resources/plugin.yml")
assert "  metro:" in plugin_yml and "usage: /metro plotworld" in plugin_yml
plugin_java = read("src/main/java/ch/k42/metropolis/plugin/MetropolisPlugin.java")
assert 'getCommand("metro")' in plugin_java
print("R47 schematic plotworld source audit passed")
