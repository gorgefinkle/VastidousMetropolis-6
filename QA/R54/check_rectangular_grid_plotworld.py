#!/usr/bin/env python3
from pathlib import Path
import re

ROOT = Path(__file__).resolve().parents[2]
def read(path: str) -> str:
    return (ROOT / path).read_text(encoding="utf-8")

def must(condition: bool, message: str) -> None:
    if not condition:
        raise AssertionError(message)

layout = read("src/main/java/ch/k42/metropolis/commands/SchematicPlotLayout.java")
command = read("src/main/java/ch/k42/metropolis/commands/CommandMetro.java")
index = read("src/main/java/ch/k42/metropolis/commands/PlotworldPlotIndex.java")
plot_command = read("src/main/java/ch/k42/metropolis/commands/CommandMetroPlot.java")
generator = read("src/main/java/ch/k42/metropolis/commands/PlotworldChunkGenerator.java")
probe = read("src/test/java/ch/k42/metropolis/commands/SchematicPlotLayoutProbe.java")
pom = read("pom.xml")
plugin_yml = read("src/main/resources/plugin.yml")

# Chunk-aligned packing with individual plot clearances and wider major-group buffers.
must("public Plan plan(List<Request> requests)" in layout
     and "public List<Slot> pack(List<Request> requests)" in layout
     and "WORLD_MARGIN_CHUNKS = 1" in layout
     and "containsChunk(int chunkX, int chunkZ)" in layout,
     "plot catalogue must create explicit full-grid chunk bounds with an outer margin before exposing bespoke asset slots")
must("GAP_BLOCKS = 16" in layout and "BORDER_BLOCKS = 1" in layout,
     "plot footprints require one 16-block gap and a one-block outline")
must("typeOrder(r.schematicType)" in layout and "groupContextOrder" in layout
     and "variantFamilyKey(request)" in layout and "r.catalogueOrder" in layout,
     "BUILD schematics must group by district and CONFIG variant, while FILLER, ROAD and HIGHWAY each stay in one category group")
must("allocationChunks(" in layout and "findPlacement(" in layout
     and "GAP_BLOCKS = 16" in layout and "BORDER_BLOCKS = 1" in layout
     and "Math.multiplyExact(Math.addExact(placement.chunkX, shiftChunksX), 16)" in layout
     and "Math.multiplyExact(Math.addExact(placement.chunkZ, shiftChunksZ), 16)" in layout,
     "all schematic origins must be packed and centered in whole 16-block chunk units")
must("SchematicType" in command and "entry.catalogueOrder" in command
     and "config.getSchematicType()" in command,
     "plot catalogue must submit real schematic type and original file order")
must("Math.sqrt((double) area)" in layout and "worldWidthChunks" in layout
     and "worldDepthChunks" in layout and "WORLD_MARGIN_CHUNKS = 1" in layout
     and "shiftChunksX" in layout and "shiftChunksZ" in layout,
     "all side-by-side district/category columns must be measured into one complete rectangular grid with an outer chunk margin")
must("new SchematicPlotLayout().plan(requests)" in command
     and "initializeWorldAndLayout(plan" in command,
     "catalogue generator must establish the complete world plan before creating and populating it")
must("reservationShapes()" in command and "requestedReservedCount = Math.max(48" in command,
     "future-build areas must be reserved in multiple footprint sizes")

# The catalogue build itself is chunk queued; there may be no one-operation-per-schematic path.
must("buildChunkSlices(" in command and "pasteSlice(" in command
     and "ForwardExtentCopy copy = new ForwardExtentCopy" in command
     and "Operations.complete(copy)" in command,
     "schematic placement must be sliced to individual destination chunks")
must("currentSliceIndex++" in command and "currentSlices.size()" in command,
     "the plotworld must process one bounded clipboard slice at a time")
must("processGridChunk()" in command and "gridTotalChunks" in command
     and "prepareCompleteGridGeneration()" in command,
     "the entire rectangular ground must be generated through a streaming chunk cursor")
must("processReservedPlot()" in command and "appendUnclaimed(" in command,
     "future-build lots must be physically outlined and indexed")

# Every chunk receives its final surface from the complete layout during generation.
must("buildSurfaceLookup(layout)" in generator and "surfaceByChunk.get(chunkKey(chunkX, chunkZ))" in generator,
     "plot/street materials must be resolved from all slot footprints before chunk generation")
must("Material.GRASS_BLOCK" in generator and "Material.STONE_BRICKS" in generator
     and "material == 1" in generator
     and "? Material.GRASS_BLOCK : Material.STONE_BRICKS" in generator
     and "Material.GREEN_CONCRETE" not in generator
     and "Material.WHITE_CONCRETE" not in generator,
     "plot footprints must be grass and street cells stone brick from the moment each chunk is generated")
must("creator.generator(new PlotworldChunkGenerator(plugin, plan))" in command,
     "the chunk generator must receive the complete world plan before any asset placement")
must("private void processGridChunk()" in command
     and "world.getChunkAt(chunkX, chunkZ)" in command,
     "full-grid phase may generate chunks but must not repaint their final floor")
grid_start = command.index("private void processGridChunk()")
grid_end = command.index("private List<int[]> reservationShapes()", grid_start)
grid_body = command[grid_start:grid_end]
must(".setType(" not in grid_body and ".setBlock(" not in grid_body,
     "full-grid pass must not repaint ground after chunk generation")
must("gridTotalChunks = Math.multiplyExact(width, depth)" in command
     and "nextGridChunkX = minGridChunkX" in command
     and "nextGridChunkZ = minGridChunkZ" in command
     and "nextGridChunkX < maxGridChunkX" in command
     and "nextGridChunkZ < maxGridChunkZ" in command
     and command.index("if (gridProcessedChunks < gridTotalChunks)")
         < command.index("if (activeIndex < activePlots.size())"),
     "every rectangular coordinate must be generated by the streaming cursor before any bespoke schematic is pasted")
must("currentStripeChunks" not in command and "paintCenterStripeChunk" not in command
     and "WHITE_CONCRETE" not in generator and "GREEN_CONCRETE" not in generator,
     "the floor must stay grass on plots; no centre stripe or post-build material pass is permitted")
must("getDefaultPopulators(World world)" in generator
     and "return List.of();" in generator
     and "new CavePopulator" not in generator
     and "new OrePopulator" not in generator
     and "new BedrockFloorPopulator" not in generator
     and "Material.BEDROCK" in generator
     and "Material.DIRT" in generator
     and "Material.STONE" in generator,
     "the plotworld must retain a solid substrate and bedrock without cave, ore or duplicate bedrock population")

# Street separators and plot outlines keep distinct final materials.
must("Material.STONE_BRICKS" in generator and "Material.RESIN_BRICK_SLAB" in command
     and "Material.RESIN_BRICK_SLAB" in plot_command
     and "Material.SMOOTH_STONE_SLAB" not in command
     and "Material.SMOOTH_STONE_SLAB" not in plot_command,
     "streets must be stone bricks and both initial/resized plot outlines must use resin-brick slabs")
must("lowerBorderSlab.setType(Slab.Type.BOTTOM)" in command,
     "plot border slab must be lower half")
must("borderY = PluginConfig.getBuildHeight() + 1" in command,
     "plot border slabs must be exactly one block above buildHeight")
must("minGridChunkX = plan.minChunkX" in command
     and "maxGridChunkX = plan.maxChunkX" in command
     and "minGridChunkZ = plan.minChunkZ" in command
     and "maxGridChunkZ = plan.maxChunkZ" in command
     and "prepareCompleteGridGeneration()" in command,
     "the streaming cursor must use the explicit full rectangular plan bounds, not infer a street remainder from individual plots")

# Each test uses a fresh server tree, so keep the world identifier stable.
must('PLOTWORLD_NAME = "plotworld-r54"' in command,
     "R54 workspace must use an isolated fresh world name")

# v4 adds explicitly indexable unclaimed plots while keeping v3 read compatibility.
must('"v4"' in index and '"v3"' in index and '"UNCLAIMED"' in index,
     "plot index must read legacy records and store unclaimed records")
must("if (plot.unclaimed)" in plot_command and "SelectedPlot.created" in plot_command,
     "reserved future-build plots must be selectable and savable")
must("16_000_000L /" in command,
     "reserved selection height must stay within WorldEdit's region volume guard")

version = re.search(r"<version>([^<]+)</version>", pom).group(1)
plugin_version = re.search(r"^version: (.+)$", plugin_yml, re.MULTILINE).group(1).strip()
must(version == "R54" and plugin_version == version,
     "Maven and plugin versions must both use the R54 release identifier")
must("<finalName>Metropolis_R54_DEV</finalName>" in pom,
     "R54 JAR must use the release-numbered development name")

# Probe covers chunk-grid alignment, district/category band separation,
# CONFIG variant continuity, exact plot clearance and a distinct future-lot group.
for token in ("plan(requests)", "expectedOrder", "block-space",
              "full 16-block street", "all populated plots are placed before empty plots",
              "assertMajorGroupColumns", "assertVariantFamiliesContiguous",
              "assertVariantFamilyClusters", "full rectangular plotworld",
              "unclaimed plots must remain in a separate final column"):
    must(token in probe, f"R54 grouped-layout probe missing {token}")


# -f may be issued as a second command while the build is already active.
handler_start = command.index("public boolean onCommand(")
handler_end = command.index("private void startPlotworld(", handler_start)
handler_body = command[handler_start:handler_end]
must("if (building)" in handler_body and "requestForceTeleport(sender)" in handler_body,
     "an in-progress /metro plotworld -f must be accepted instead of rejected as already building")
must("private void requestForceTeleport(CommandSender requester)" in command
     and "pendingForceTeleportPlayers.add(player.getUniqueId())" in command,
     "late -f requests during cache discovery must be queued before PlotworldBuild exists")
must("private void requestForceTeleport(Player player)" in command
     and "if (gridReady && world != null)" in command
     and "if (!gridReady || world == null || forceTeleportPlayers.isEmpty()) return;" in command,
     "force-teleport requests must wait until the complete rectangular ground exists")
must("private void teleportForceRequestedPlayers()" in command
     and "Bukkit.getPlayer(playerId)" in command
     and "teleport(player, world)" in command
     and "if (!gridReady || world == null || forceTeleportPlayers.isEmpty()) return;" in command
     and "gridReady = true" in command,
     "queued -f requests must be drained only after the full grid has finished generating")
init_start = command.index("private void initializeWorldAndLayout(SchematicPlotLayout.Plan")
init_end = command.index("private void prepareCompleteGridGeneration()", init_start)
init_body = command[init_start:init_end]
must("world.setSpawnLocation(spawnX, spawnY, spawnZ)" in init_body
     and "minGridChunkX = plan.minChunkX" in init_body
     and "maxGridChunkX = plan.maxChunkX" in init_body
     and init_body.index("this.worldReady = true") < init_body.index("teleportForceRequestedPlayers()"),
     "world creation must consume explicit full-grid bounds before the complete ground-generation phase begins")
finish_start = command.index("private void finish()")
finish_body = command[finish_start:]
must("ReservedEntry spawnLot = reservedPlots.get(0)" in finish_body
     and "world.setSpawnLocation(spawnX, spawnY, spawnZ)" in finish_body,
     "completed plotworld must spawn inside a reserved empty lot")
must(finish_body.index("Files.writeString") < finish_body.index("teleport(sender, world)"),
     "teleport must occur only after the completed-world marker is written")
must('PLOTWORLD_NAME = "plotworld-r54"' in command,
     "plotworld name must remain stable across fresh test trees")
must('!"-f".equalsIgnoreCase(args[1])' in command and "args.length == 2" in command,
     "plotworld command must accept only the optional -f force-teleport flag")
must("new PlotworldBuild(sender, discovered," in command
     and "new LinkedHashSet<>(pendingForceTeleportPlayers)" in command,
     "force-teleport requests made during discovery must be carried into the scheduled build")
must('world.setSpawnLocation(spawnX, spawnY, spawnZ)' in command,
     "early teleport must use the same safe spawn inside the first reserved empty plot")
must('usage: /metro plotworld [-f]' in plugin_yml,
     "plugin.yml must document the optional force-teleport flag")

# Every claim is packed in exact block space; empty templates are fitted into
# true vacancies before the layout expands.
must("allocationChunks(" in layout and "shiftChunksX" in layout and "shiftChunksZ" in layout,
     "plot positions and clearance must remain in exact chunk-grid units")
must("emptyTemplates.sort" in layout and "columns.add(planColumn(emptyTemplates, true))" in layout
     and "return new Plan(result, minChunkX, maxChunkX, minChunkZ, maxChunkZ)" in layout,
     "unclaimed plots must occupy a distinct final column inside the same explicit rectangular plan")
must("int bottomY = PluginConfig.getBuildHeight() + 2 - groundLevel" in command,
     "schematic ground reference must be one block above the plot floor")

# The work stream is deterministic from the sorted source catalogue. It is
# atomized vertically and drained within a bounded per-tick time budget.
must("PLOTWORLD_TICK_BUDGET_NANOS = 4_000_000L" in command
     and "MAX_PLOTWORLD_ATOMS_PER_TICK = 48" in command
     and "System.nanoTime() < deadline" in command,
     "plotworld work must batch deterministically within a bounded tick budget")
must("private void startPreflightAsync()" in command
     and "private PlotEntry readPlotMetadata(File file, int catalogueOrder)" in command
     and "private void loadCurrentPlotAsync(PlotEntry entry)" in command,
     "catalogue metadata and clipboard I/O must stay off the Paper main thread")
must("FileClipboard.getCachedSchematic(file)" in command
     and "FileClipboard.getCachedSchematic(entry.file)" in command
     and "FileClipboard.cacheSchematic(file, clipboard)" in command,
     "plotworld must reuse the parsed source asset rather than decoding duplicate clipboard copies")
must("PASTE_ATOM_HEIGHT = 16" in command
     and "for (int yOffset = 0; yOffset < height; yOffset += PASTE_ATOM_HEIGHT)" in command,
     "large schematics must be split into deterministic 16-block-high paste atoms")
must("gridProcessedChunks++" in command
     and "if (nextGridChunkX < maxGridChunkX)" in command
     and "if (nextGridChunkZ < maxGridChunkZ)" in command
     and "gridProcessedChunks == gridTotalChunks" in command,
     "the streaming cursor must cover every chunk in the entire rectangular plan, including chunks occupied by plots")
must("byte[] surface = surfaceByChunk.get(chunkKey(chunkX, chunkZ))" in generator
     and "material == 1" in generator
     and "? Material.GRASS_BLOCK : Material.STONE_BRICKS" in generator,
     "generator must stamp final grass plot floors and stone-brick streets once from a per-chunk mask")
world_layout = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/layout/WorldLayout.java")
dry_remainder = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/layout/DryRemainderOwnership.java")
urban_grid = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/UrbanGrid.java")
must("growAcrossDryPocket" in world_layout and "for (int amount = remaining; amount >= 1; amount--)" in world_layout,
     "absorption must test complete multi-chunk dry strips atomically, not only a one-chunk row")
must("final int cap = this.maxBlock;" in world_layout,
     "absorption must obey the active relaxation trial limit, not the maximum slack envelope")
must("(kind == ZONE || kind == UNCLAIMED)" in world_layout and "!d.owned[x][z]" in world_layout,
     "dry ZONE and unclaimed cells may be absorbed only when they belong to this exact domain")
must("final boolean[][] owned" in world_layout and "d.owned[x - d.minX][z - d.minZ] = true" in world_layout,
     "domain masks must exclude bounding-box cells owned by neighboring domains")
must("auditCompletedCoverage(d, shore, d.dryRemainderFallbackFailures)" in world_layout
     and "Math.max(" in world_layout and "remainder.unresolved" in world_layout,
     "forest fallback failures must persist across late-neighbour re-finalization and remain in planner accounting")
must("!domain.owned[i][j]" in dry_remainder
     and "domain.kind[i][j] != WorldLayout.UNCLAIMED" in dry_remainder
     and "domain.kind[i][j] = WorldLayout.NATURAL" in dry_remainder
     and "result.unresolved++" in dry_remainder,
     "every dry remainder must become FOREST while incomplete urban ownership remains auditable")
must("ultimateFallbackForest" in urban_grid and "ContextType.FOREST" in urban_grid
     and "TerrainFallbackParcel" not in urban_grid[urban_grid.index("private void placeGroundFallback"):urban_grid.index("private boolean touchesLane", urban_grid.index("private void placeGroundFallback"))],
     "last-resort unowned dry ground must receive a FOREST parcel, not a filler fallback or null")
must("columns.add(planColumn(emptyTemplates, true))" in layout
     and "emptyTemplates.sort" in layout
     and "return new Plan(result, minChunkX, maxChunkX, minChunkZ, maxChunkZ)" in layout,
     "unclaimed plots must form a distinct final column inside the explicit full rectangular grid")
must("sourceSnapshot.size() * 2" in command and "i % shapes.size()" not in command,
     "the reserved-lot pool must be large enough to fill free areas without cycling only the largest sizes")

# Startup inventory and pure layout packing must not block the Paper main thread.
must("runTaskAsynchronously(plugin, () ->" in command,
     "schematic inventory and layout packing must run off-thread")
must("beginLayoutAsync()" in command and "new SchematicPlotLayout().plan(requests)" in command,
     "the full municipal grid and bespoke asset plots must be planned asynchronously before the world is created")
must("Plotworld progress [" in command and "lastProgressReportNanos" in command,
     "plotworld must report live stage progress at a regular interval")
must("plugin.getLogger().info(message)" in command,
     "progress must be visible in the server console, not only to the command sender")
must("still scanning cache folders" in command and "runTaskTimer(plugin" in command,
     "slow source inventory must emit recurring progress while it is running")

print("PASS R54 Full Plotworld: full rectangular grid first, side-by-side district/category columns, bespoke asset plots, grass/stone floors and async progress")


# Claim enlargement is limited to whole 16-block chunk increments and may not
# reduce the street clearance against any other indexed plot.
plot_index = read("src/main/java/ch/k42/metropolis/commands/PlotworldPlotIndex.java")
must("resize <north|south|east|west> <chunks>" in plot_command,
     "plot editing command must expose chunk-count claim resizing")
must("Math.multiplyExact(chunks, 16)" in plot_command
     and "hasOneChunkStreetClearance" in plot_command
     and "SchematicPlotLayout.GAP_BLOCKS" in plot_command,
     "claim resizing must use whole chunks and preserve the universal 16-block street")
must("hasPlacedBlocksAboveFloor" in plot_command
     and "Resize must happen before building" in plot_command,
     "claim resize must refuse to overwrite any claim with existing construction");
must("replaceAll(world, updatedIndex)" in plot_command and "static void replaceAll" in plot_index,
     "resized claim dimensions must be atomically persisted")
must("Material.GRASS_BLOCK" in plot_command and "Material.RESIN_BRICK_SLAB" in plot_command
     and "Material.GREEN_CONCRETE" not in plot_command and "Material.WHITE_CONCRETE" not in plot_command,
     "resized unused claims must restore the grass floor and resin-brick border")
must("isWithinRoadHalo" in plot_command and "belongsToAnotherPlot" in plot_command
     and "Material.STONE_BRICKS" in plot_command,
     "claim resize must paint the 16-block stone-brick street without overwriting neighboring plots")
must("? Material.GRASS_BLOCK : Material.STONE_BRICKS" in generator
     and ".setType(Material.STONE_BRICKS, false)" not in command,
     "grass plots and stone-brick streets must be assigned during chunk generation, not painted after builds")
must("Opening the saved partial world" in command
     and "schematic placement was not restarted" in command
     and "nothing was deleted" in command,
     "players must be able to return to an incomplete plotworld without deleting or restarting it")
