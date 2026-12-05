package ch.k42.metropolis.commands;

import ch.k42.metropolis.plugin.MetropolisPlugin;
import ch.k42.metropolis.plugin.PluginConfig;
import com.plotsquared.core.PlotSquared;
import com.plotsquared.bukkit.generator.BukkitPlotGenerator;
import com.plotsquared.bukkit.generator.BukkitAugmentedGenerator;
import com.plotsquared.core.queue.QueueCoordinator;
import com.sk89q.worldedit.bukkit.BukkitAdapter;
import org.bukkit.generator.ChunkGenerator;
import com.plotsquared.core.database.DBFunc;
import com.plotsquared.core.generator.ClassicPlotWorld;
import com.plotsquared.core.generator.HybridPlotWorld;
import com.plotsquared.core.generator.IndependentPlotGenerator;
import com.plotsquared.core.location.Direction;
import com.plotsquared.core.plot.BlockBucket;
import com.plotsquared.core.plot.Plot;
import com.plotsquared.core.plot.PlotArea;
import com.plotsquared.core.plot.PlotAreaTerrainType;
import com.plotsquared.core.plot.PlotAreaType;
import com.plotsquared.core.plot.PlotId;
import com.plotsquared.core.plot.flag.implementations.ServerPlotFlag;
import com.plotsquared.core.setup.PlotAreaBuilder;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.plugin.Plugin;
import com.sk89q.worldedit.regions.CuboidRegion;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.Random;

/**
 * The PlotSquared adapter for Metropolis's schematic workspace.
 *
 * PlotSquared owns the finite PARTIAL area, cell coordinates, floor and road
 * generation, borders, merge records and claim protection. Metro only maps
 * each source schematic onto PlotSquared plot IDs and pastes into the region
 * returned by PlotSquared.
 */
public final class PlotSquaredPlotworld {
    static final String AREA_ID = "metropolis_assets";
    static final int PLOT_BLOCKS = 16;
    static final int ROAD_BLOCKS = 16;
    static final int GRID_PERIOD = PLOT_BLOCKS + ROAD_BLOCKS;
    static final int ROAD_OFFSET = -8; // P2's first plot floor begins at block 0

    private PlotSquaredPlotworld() { }

    /**
     * Retire only Metropolis-owned PlotSquared area entries from persistent
     * worlds.yml. PlotSquared's setupWorld() writes PARTIAL area definitions
     * there, and its Bukkit adapter later reloads them when those worlds load.
     * The live PlotArea objects are deliberately left registered; only the
     * autoload configuration is removed. No world folder, block, plot record,
     * or unrelated PlotSquared area is deleted.
     *
     * This migration covers legacy R52/R55 names as well as the generic
     * PlotWorld entry written by R57/R58.
     */
    public static void removeMetropolisAutoloadConfigurations(MetropolisPlugin plugin) {
        Plugin plotSquaredPlugin = Bukkit.getPluginManager().getPlugin("PlotSquared");
        if (plotSquaredPlugin == null || !plotSquaredPlugin.isEnabled()) return;

        try {
            PlotSquared ps = PlotSquared.get();
            var config = ps.getWorldConfiguration();
            var worlds = config.getConfigurationSection("worlds");
            if (worlds == null) return;

            boolean changed = false;
            for (String worldName : new ArrayList<>(worlds.getKeys(false))) {
                String worldPath = "worlds." + worldName;
                String areasPath = worldPath + ".areas";
                var areas = config.getConfigurationSection(areasPath);
                if (areas == null) continue;

                int removed = 0;
                for (String areaName : new ArrayList<>(areas.getKeys(false))) {
                    if (areaName.startsWith(AREA_ID + "-")) {
                        config.set(areasPath + "." + areaName, null);
                        removed++;
                    }
                }
                if (removed == 0) continue;

                // Only discard the parent world section when every configured
                // area was a Metropolis asset workspace. Preserve any other
                // PlotSquared areas and their world settings verbatim.
                var remainingAreas = config.getConfigurationSection(areasPath);
                if (remainingAreas == null || remainingAreas.getKeys(false).isEmpty()) {
                    config.set(worldPath, null);
                }
                changed = true;
                plugin.getLogger().warning("Removed " + removed
                        + " Metropolis-owned PlotSquared autoload area entr"
                        + (removed == 1 ? "y" : "ies") + " for legacy world '"
                        + worldName + "'. Its world folder and block data were left untouched.");
            }

            if (changed) {
                config.save(ps.getWorldsFile());
                plugin.getLogger().warning("Metropolis legacy PlotSquared autoload migration saved. "
                        + "R52/R55/R57/R58 test-world folders were not deleted or renamed.");
            }
        } catch (Exception failure) {
            plugin.getLogger().severe("Could not retire Metropolis-owned PlotSquared autoload entries: "
                    + failure.getMessage());
            plugin.getLogger().severe("Existing plotworld folders were left untouched.");
        }
    }

    /**
     * Report loaded worlds that collide with PlotWorld under Windows'
     * case-insensitive directory semantics. Never unload or delete them here.
     */
    public static void warnAboutPlotWorldNameCollision(MetropolisPlugin plugin) {
        for (World loaded : Bukkit.getWorlds()) {
            if (CommandMetro.PLOTWORLD_NAME.equalsIgnoreCase(loaded.getName())
                    && !CommandMetro.PLOTWORLD_NAME.equals(loaded.getName())) {
                plugin.getLogger().severe("A loaded world named '" + loaded.getName()
                        + "' collides with the requested '" + CommandMetro.PLOTWORLD_NAME
                        + "' name on case-insensitive filesystems. Metropolis will not rename, unload, "
                        + "or delete that world; move its folder or change server.properties level-name "
                        + "before running /metro plotworld.");
            }
        }

        File worldContainer = Bukkit.getWorldContainer();
        File[] folders = worldContainer.listFiles(File::isDirectory);
        if (folders == null) return;
        for (File folder : folders) {
            if (CommandMetro.PLOTWORLD_NAME.equalsIgnoreCase(folder.getName())
                    && !CommandMetro.PLOTWORLD_NAME.equals(folder.getName())) {
                plugin.getLogger().severe("World folder '" + folder.getName()
                        + "' case-insensitively collides with PlotWorld. Metropolis will not alter it.");
            }
        }
    }

    /**
     * PlotSquared wraps the Bukkit generator supplied by Metropolis in a
     * BukkitPlotGenerator during world initialization. Treat that wrapper as
     * our generator only when its underlying platform generator is the Metropolis
     * substrate provider; a generic P2 generator must never be mistaken for it.
     */
    static boolean isMetropolisPlotworldGenerator(ChunkGenerator generator) {
        if (generator instanceof PlotworldChunkGenerator) return true;
        return generator instanceof BukkitPlotGenerator wrapper
                && wrapper.getPlatformGenerator() instanceof PlotworldChunkGenerator;
    }

    /**
     * Apply PlotSquared's persistent merge state without calling Plot.mergePlot().
     *
     * PlotSquared 7.6.1's mergePlot() performs an unconditional lookup of a
     * north-adjacent plot during east/west merges. That lookup is not null-safe
     * for a finite PARTIAL area whose first row begins at plot ID 1. The
     * operations below are the same public PlotSquared state transitions used
     * by mergePlot(): clear ratings, persist both reciprocal merge edges, and
     * merge plot metadata. Optional road cleanup is also delegated to
     * PlotSquared's PlotModificationManager, with boundary-safe diagonal checks.
     */
    static void mergeAdjacentPlots(Plot first, Plot second, boolean removeRoads) throws IOException {
        if (first == null || second == null || first.equals(second)) {
            throw new IOException("PlotSquared could not resolve two distinct adjacent plot cells.");
        }

        boolean sameX = first.getId().getX() == second.getId().getX();
        Plot lesser;
        Plot greater;
        Direction forward;
        Direction reverse;
        if (sameX) {
            int delta = Math.abs(first.getId().getY() - second.getId().getY());
            if (delta != 1) throw new IOException("PlotSquared cells are not vertically adjacent.");
            if (first.getId().getY() < second.getId().getY()) {
                lesser = first;
                greater = second;
            } else {
                lesser = second;
                greater = first;
            }
            forward = Direction.SOUTH;
            reverse = Direction.NORTH;
        } else {
            int delta = Math.abs(first.getId().getX() - second.getId().getX());
            if (delta != 1 || first.getId().getY() != second.getId().getY()) {
                throw new IOException("PlotSquared cells are not horizontally adjacent.");
            }
            if (first.getId().getX() < second.getId().getX()) {
                lesser = first;
                greater = second;
            } else {
                lesser = second;
                greater = first;
            }
            forward = Direction.EAST;
            reverse = Direction.WEST;
        }

        lesser.clearRatings();
        greater.clearRatings();
        if (!lesser.isMerged(forward)) lesser.setMerged(forward, true);
        if (!greater.isMerged(reverse)) greater.setMerged(reverse, true);
        lesser.mergeData(greater);

        if (removeRoads) removeMergedRoadsSafely(lesser, greater, sameX);
    }

    private static void removeMergedRoadsSafely(Plot lesser, Plot greater, boolean vertical) {
        if (vertical) {
            lesser.getPlotModificationManager().removeRoadSouth(null);
            Plot eastDiagonal = greater.getRelative(Direction.EAST);
            if (eastDiagonal != null && eastDiagonal.isMerged(Direction.NORTHWEST)) {
                lesser.getPlotModificationManager().removeRoadSouthEast(null);
            }
            Plot westBelow = greater.getRelative(Direction.WEST);
            if (westBelow != null && westBelow.isMerged(Direction.NORTHEAST)) {
                Plot northwest = westBelow.getRelative(Direction.NORTH);
                if (northwest != null) northwest.getPlotModificationManager().removeRoadSouthEast(null);
            }
            return;
        }

        Plot southDiagonal = greater.getRelative(Direction.SOUTH);
        if (southDiagonal != null && southDiagonal.isMerged(Direction.NORTHWEST)) {
            lesser.getPlotModificationManager().removeRoadSouthEast(null);
        }
        lesser.getPlotModificationManager().removeRoadEast(null);
        Plot northAbove = greater.getRelative(Direction.NORTH);
        if (northAbove != null && northAbove.isMerged(Direction.SOUTHWEST)) {
            Plot northwest = northAbove.getRelative(Direction.WEST);
            if (northwest != null) northwest.getPlotModificationManager().removeRoadSouthEast(null);
        }
    }

    /**
     * R57 is a fresh-build iteration: it never attaches to or resumes an old
     * PlotWorld. The operator starts each test with a clean world directory and
     * no already-registered PlotSquared area. Nothing is deleted automatically.
     */
    static void ensureFreshTargetAvailable() throws IOException {
        Plugin plotSquaredPlugin = Bukkit.getPluginManager().getPlugin("PlotSquared");
        if (plotSquaredPlugin == null || !plotSquaredPlugin.isEnabled()) {
            throw new IOException("PlotSquared 7.6.1 is required and must be enabled before Metropolis.");
        }
        if (!Bukkit.getPluginManager().isPluginEnabled("WorldEdit")) {
            throw new IOException("WorldEdit is required by PlotSquared and Metropolis.");
        }
        for (World loaded : Bukkit.getWorlds()) {
            if (CommandMetro.PLOTWORLD_NAME.equalsIgnoreCase(loaded.getName())) {
                throw new IOException("PlotWorld cannot be created because the loaded world '"
                        + loaded.getName() + "' matches its name case-insensitively. "
                        + "On Windows, 'plotworld' and 'PlotWorld' are the same folder. "
                        + "This is likely the old R52 plotworld; stop the server, change server.properties "
                        + "level-name if it points to that world, and move the old folder to a backup name. "
                        + "Metropolis will not overwrite or delete it.");
            }
        }
        File worldContainer = Bukkit.getWorldContainer();
        File[] existingFolders = worldContainer.listFiles(File::isDirectory);
        if (existingFolders != null) {
            for (File existingFolder : existingFolders) {
                if (CommandMetro.PLOTWORLD_NAME.equalsIgnoreCase(existingFolder.getName())) {
                    throw new IOException("PlotWorld cannot be created because the existing folder '"
                            + existingFolder.getName() + "' collides with the requested name. "
                            + "Windows does not distinguish 'plotworld' from 'PlotWorld'. "
                            + "Move the old folder to a backup location while the server is stopped; "
                            + "Metropolis will not overwrite or delete it.");
                }
            }
        }
        File worldFolder = new File(worldContainer, CommandMetro.PLOTWORLD_NAME);
        if (worldFolder.exists()) {
            throw new IOException("A PlotWorld folder already exists. Stop the server and move it to a backup location "
                    + "before starting a fresh R59 build. Existing world data will not be overwritten or deleted.");
        }
        PlotArea registered = PlotSquared.get().getPlotAreaManager()
                .getPlotArea(CommandMetro.PLOTWORLD_NAME, AREA_ID);
        if (registered != null) {
            throw new IOException("PlotSquared already has a registered PlotWorld area. Clear the previous test world's PlotSquared data before starting a fresh iteration.");
        }
    }

    static AreaHandle create(MetropolisPlugin plugin, SchematicPlotLayout.Plan plan) throws IOException {
        ensureFreshTargetAvailable();

        PlotSquared ps = PlotSquared.get();
        PlotArea area = null;
        World world = null;

        PlotSquared.platform().setupUtils().updateGenerators(true);
            IndependentPlotGenerator defaultGenerator = PlotSquared.platform().defaultGenerator();
            PlotArea model = defaultGenerator.getNewPlotArea(
                    CommandMetro.PLOTWORLD_NAME,
                    AREA_ID,
                    PlotId.of(1, 1),
                    PlotId.of(plan.widthPlots, plan.depthPlots));
            if (!(model instanceof ClassicPlotWorld classic)) {
                throw new IOException("PlotSquared's default generator is not a ClassicPlotWorld; cannot configure the Metro grid safely.");
            }

            configureClassicWorld(classic);
            String areaKey = AREA_ID + "-" + PlotId.of(1, 1) + "-"
                    + PlotId.of(plan.widthPlots, plan.depthPlots);
            String areaPath = "worlds." + CommandMetro.PLOTWORLD_NAME + ".areas." + areaKey;
            ps.getWorldConfiguration().set(areaPath + ".road.offset.x", ROAD_OFFSET);
            ps.getWorldConfiguration().set(areaPath + ".road.offset.z", ROAD_OFFSET);
            try {
                ps.getWorldConfiguration().save(ps.getWorldsFile());
            } catch (IOException failure) {
                throw new IOException("Could not persist PlotSquared's plot-grid origin.", failure);
            }

            PlotAreaBuilder builder = PlotAreaBuilder.ofPlotArea(model)
                    .worldName(CommandMetro.PLOTWORLD_NAME)
                    .areaName(AREA_ID)
                    .plotManager(PlotSquared.platform().pluginName())
                    .generatorName(plugin.getName())
                    .plotAreaType(PlotAreaType.PARTIAL)
                    .terrainType(PlotAreaTerrainType.NONE)
                    .minimumId(PlotId.of(1, 1))
                    .maximumId(PlotId.of(plan.widthPlots, plan.depthPlots));
            defaultGenerator.processAreaSetup(builder);

            // The generator is constructed during setupWorld(), and Paper may
            // create spawn chunks immediately. Persist the exact asset-cell
            // reservations first so even those first chunks use the selective
            // substrate rule. The mask is retained for later on-demand chunks
            // and future server restarts.
            PlotworldTerrainMask.fromPlan(plan).save(
                    new File(plugin.getDataFolder(), PlotworldTerrainMask.FILE_NAME));

            String created = PlotSquared.platform().setupUtils().setupWorld(builder);
            if (!CommandMetro.PLOTWORLD_NAME.equals(created)) {
                throw new IOException("PlotSquared did not create the expected world: " + created);
            }
            world = Bukkit.getWorld(CommandMetro.PLOTWORLD_NAME);
            if (world == null) {
                throw new IOException("PlotSquared saved the area but Paper did not create its Metro generator world.");
            }
            // Bukkit's world-load hook normally loads it here. Explicitly load
            // only if that hook has not yet registered the finite area.
            area = ps.getPlotAreaManager().getPlotArea(CommandMetro.PLOTWORLD_NAME, AREA_ID);
            if (area == null) {
                ps.loadWorld(CommandMetro.PLOTWORLD_NAME, null);
                area = ps.getPlotAreaManager().getPlotArea(CommandMetro.PLOTWORLD_NAME, AREA_ID);
            }

        if (world == null) world = Bukkit.getWorld(CommandMetro.PLOTWORLD_NAME);
        if (world == null || area == null) {
            throw new IOException("PlotSquared did not register the Metro plotworld and its finite area.");
        }
        ensureAugmentedGenerator(world);
        validateArea(area, plan);
        AreaHandle handle = new AreaHandle(world, area, plan);
        validateTerrainMaskAlignment(handle, plan);
        return handle;
    }

    /**
     * PlotSquared's PARTIAL-area generator is installed as a world block
     * populator. Explicitly attach it here as well: world creation and area
     * registration are separate operations, and the asset queue must never
     * proceed with only the Metropolis substrate generator active.
     */
    private static void ensureAugmentedGenerator(World world) throws IOException {
        if (world == null) throw new IOException("PlotSquared cannot augment a missing plotworld.");
        PlotArea area = PlotSquared.get().getPlotAreaManager().getPlotArea(world.getName(), AREA_ID);
        if (!(area instanceof HybridPlotWorld hybrid)) {
            throw new IOException("PlotSquared did not load the required HybridPlotWorld area for "
                    + world.getName() + "/" + AREA_ID + ".");
        }
        // P2 may find optional generation schematics in its global folder. They
        // are not part of this asset workspace: the configured native pattern
        // must supply floors, roads and smooth-stone wrappers consistently.
        hybrid.ROAD_SCHEMATIC_ENABLED = false;
        hybrid.PLOT_SCHEMATIC = false;

        BukkitAugmentedGenerator.get(world);
        boolean installed = world.getPopulators().stream()
                .anyMatch(populator -> populator instanceof BukkitAugmentedGenerator);
        if (!installed) {
            throw new IOException("PlotSquared's augmented chunk populator was not installed on "
                    + world.getName() + "; refusing to generate or paste assets without it.");
        }
    }

    /**
     * Validate the chunk-aligned mask against PlotSquared's underlying plot
     * geometry before any bulk preparation or schematic paste is allowed.
     *
     * IMPORTANT: use getPlotIdAbs(), not getPlotId(). getPlotId() deliberately
     * maps road coordinates back to their adjacent plot when that road has
     * already been merged. AreaHandle reserves and merges the asset footprints
     * before this audit runs, so getPlotId() can report a valid PlotId for an
     * internal road strip. getPlotIdAbs() checks the base grid geometry without
     * applying merge ownership, which is exactly what the substrate mask needs.
     *
     * With 16-block plots, 16-block roads and -8 offset, plot interiors occupy
     * even-numbered chunks and road intervals occupy odd-numbered chunks.
     */
    private static void validateTerrainMaskAlignment(AreaHandle handle,
                                                     SchematicPlotLayout.Plan plan) throws IOException {
        Plot first = handle.area.getPlotAbs(PlotId.of(1, 1));
        if (first == null) {
            throw new IOException("PlotSquared cannot resolve the first plot for terrain-mask alignment checks.");
        }
        // The configured -8 road offset makes the first base plot occupy
        // block coordinates 0..15 on both axes. Use its known interior center;
        // the center of a merged asset rectangle could itself be an old road
        // strip and would be an invalid sample after the merges are installed.
        int sampleX = 8;
        int sampleZ = 8;
        int sampleY = handle.area instanceof ClassicPlotWorld classic
                ? classic.PLOT_HEIGHT : PluginConfig.getBuildHeight();
        if (!PlotId.of(1, 1).equals(handle.area.getPlotManager().getPlotIdAbs(sampleX, sampleY, sampleZ))) {
            throw new IOException("PlotSquared's first plot does not begin at the expected block-aligned origin (8,8).");
        }

        for (int plotX = 1; plotX <= plan.widthPlots; plotX++) {
            int expectedChunkX = (plotX - 1) * 2;
            int plotBlockX = expectedChunkX * 16 + 8;
            PlotId actualPlot = handle.area.getPlotManager().getPlotIdAbs(plotBlockX, sampleY, sampleZ);
            if (!PlotId.of(plotX, 1).equals(actualPlot)) {
                throw new IOException("PlotSquared's actual X plot geometry disagrees with the PlotWorld substrate mask "
                        + "at plot column " + plotX + " (expected " + PlotId.of(plotX, 1)
                        + ", got " + actualPlot + ").");
            }
            PlotId roadId = handle.area.getPlotManager().getPlotIdAbs(plotBlockX + 16, sampleY, sampleZ);
            if (roadId != null) {
                throw new IOException("PlotSquared's X road interval is not aligned with the PlotWorld substrate mask "
                        + "between plot columns " + plotX + " and " + (plotX + 1) + ".");
            }
        }

        for (int plotZ = 1; plotZ <= plan.depthPlots; plotZ++) {
            int expectedChunkZ = (plotZ - 1) * 2;
            int plotBlockZ = expectedChunkZ * 16 + 8;
            PlotId actualPlot = handle.area.getPlotManager().getPlotIdAbs(sampleX, sampleY, plotBlockZ);
            if (!PlotId.of(1, plotZ).equals(actualPlot)) {
                throw new IOException("PlotSquared's actual Z plot geometry disagrees with the PlotWorld substrate mask "
                        + "at plot row " + plotZ + " (expected " + PlotId.of(1, plotZ)
                        + ", got " + actualPlot + ").");
            }
            PlotId roadId = handle.area.getPlotManager().getPlotIdAbs(sampleX, sampleY, plotBlockZ + 16);
            if (roadId != null) {
                throw new IOException("PlotSquared's Z road interval is not aligned with the PlotWorld substrate mask "
                        + "between plot rows " + plotZ + " and " + (plotZ + 1) + ".");
            }
        }
    }

    /**
     * Only chunks needed to construct the schematic workspace are forced
     * during the initial build: every merged asset footprint (including its
     * full floor margins and internal road strips), the safe-spawn plot, the
     * central PlotSquared generator verification, and four outer-wrapper
     * verification points. Other finite-area chunks remain normal,
     * claimable PlotSquared chunks and generate on demand.
     */
    static List<Long> requiredPreparationChunks(AreaHandle handle,
                                                List<SchematicPlotLayout.Slot> slots) throws IOException {
        if (handle == null || handle.area == null || slots == null || slots.isEmpty()) {
            throw new IOException("Cannot prepare PlotSquared chunks without a registered area and asset slots.");
        }
        TreeSet<Long> chunks = new TreeSet<>(
                Comparator.comparingInt((Long key) -> (int) (key >> 32))
                        .thenComparingInt(key -> (int) (long) key));

        for (SchematicPlotLayout.Slot slot : slots) {
            if (slot.plotWidthBlocks < 1 || slot.plotLengthBlocks < 1) {
                throw new IOException("PlotSquared returned an empty merged footprint for "
                        + slot.request.stableKey + ".");
            }
            // Include the complete merged rectangle and its one-block
            // external edge. PlotSquared may place smooth-stone wall/wrapper
            // blocks just outside the merged region, in the neighboring road
            // chunks; those must exist before the asset road cleanup/paste.
            addBlockRectangle(chunks, slot.plotMinX - 1, slot.plotMinZ - 1,
                    Math.addExact(slot.plotWidthBlocks, 2),
                    Math.addExact(slot.plotLengthBlocks, 2));
            // Cutout indicators and paste bounds sit inside the reserved 16-
            // block floor margins. Ensure their perimeter is also covered.
            addBlockRectangle(chunks, slot.x - 1, slot.z - 1,
                    slot.width + 2, slot.length + 2);
        }

        if (handle.spawnPlot.getRegions().size() != 1) {
            throw new IOException("PlotSquared's safe-spawn plot does not resolve to one rectangular region.");
        }
        addRegionChunks(chunks, handle.spawnPlot.getRegions().iterator().next());

        // verifyAugmentedChunk inspects the first plot and its east boundary.
        addChunk(chunks, 0, 0);
        addChunk(chunks, 1, 0);

        // verifyOuterBoundaryWrappers checks one point on each face. Generate
        // those four support chunks now; every other perimeter chunk remains
        // lazily generated by PlotSquared when it is first visited.
        com.plotsquared.core.location.Location bottom =
                handle.area.getPlotManager().getPlotBottomLocAbs(handle.area.getMin());
        com.plotsquared.core.location.Location top =
                handle.area.getPlotManager().getPlotTopLocAbs(handle.area.getMax());
        int middleX = (bottom.getX() + top.getX()) / 2;
        int middleZ = (bottom.getZ() + top.getZ()) / 2;
        addBlockChunk(chunks, bottom.getX() - 1, middleZ);
        addBlockChunk(chunks, top.getX() + 1, middleZ);
        addBlockChunk(chunks, middleX, bottom.getZ() - 1);
        addBlockChunk(chunks, middleX, top.getZ() + 1);

        return List.copyOf(chunks);
    }

    private static void addRegionChunks(Set<Long> chunks, CuboidRegion region) {
        int minX = region.getMinimumPoint().x();
        int maxX = region.getMaximumPoint().x();
        int minZ = region.getMinimumPoint().z();
        int maxZ = region.getMaximumPoint().z();
        addBlockRectangle(chunks, minX, minZ, maxX - minX + 1, maxZ - minZ + 1);
    }

    private static void addBlockRectangle(Set<Long> chunks, int minX, int minZ,
                                          int width, int length) {
        if (width < 1 || length < 1) return;
        int maxX = Math.addExact(minX, width - 1);
        int maxZ = Math.addExact(minZ, length - 1);
        for (int chunkX = Math.floorDiv(minX, 16); chunkX <= Math.floorDiv(maxX, 16); chunkX++) {
            for (int chunkZ = Math.floorDiv(minZ, 16); chunkZ <= Math.floorDiv(maxZ, 16); chunkZ++) {
                addChunk(chunks, chunkX, chunkZ);
            }
        }
    }

    private static void addBlockChunk(Set<Long> chunks, int blockX, int blockZ) {
        addChunk(chunks, Math.floorDiv(blockX, 16), Math.floorDiv(blockZ, 16));
    }

    private static void addChunk(Set<Long> chunks, int chunkX, int chunkZ) {
        chunks.add(((long) chunkX << 32) | (chunkZ & 0xffffffffL));
    }

    /**
     * Remove the physical road strips inside one rectangular asset claim.
     * PlotSquared's 7.6.1 HybridGen draws its grid from coordinates; persistent
     * merge flags protect the connected claim but do not themselves erase the
     * already-generated roads. Queue the same native P2 road-removal operations
     * used by /plot merge, including each internal southeast junction.
     */
    static void removeInternalRoads(AreaHandle handle, SchematicPlotLayout.Slot slot) throws IOException {
        if (handle == null || slot == null) {
            throw new IOException("Missing PlotSquared area or schematic slot for merged-road removal.");
        }
        int minX = slot.plotX;
        int minZ = slot.plotZ;
        int maxX = minX + slot.plotWidth - 1;
        int maxZ = minZ + slot.plotLength - 1;
        QueueCoordinator queue = PlotSquared.platform().globalBlockQueue()
                .getNewQueue(BukkitAdapter.adapt(handle.world));
        queue.setForceSync(true);
        int operations = 0;

        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                Plot cell = handle.area.getPlotAbs(PlotId.of(x, z));
                if (cell == null) {
                    throw new IOException("PlotSquared lost reserved asset cell " + x + ";" + z
                            + " before its internal roads could be removed.");
                }
                if (x < maxX) {
                    cell.getPlotModificationManager().removeRoadEast(queue);
                    operations++;
                }
                if (z < maxZ) {
                    cell.getPlotModificationManager().removeRoadSouth(queue);
                    operations++;
                }
                if (x < maxX && z < maxZ) {
                    cell.getPlotModificationManager().removeRoadSouthEast(queue);
                    operations++;
                }
            }
        }
        if (operations > 0 && !queue.enqueue()) {
            throw new IOException("PlotSquared could not apply the internal road-removal queue for "
                    + slot.request.stableKey + ".");
        }
    }

    /**
     * A world creator may have generated spawn chunks before PlotSquared's
     * area-load event installs its populator. Re-run P2's own augmenter for
     * those already-generated chunks; new chunks are populated by Bukkit
     * normally after ensureAugmentedGenerator().
     */
    static void augmentPreviouslyGeneratedChunk(AreaHandle handle, Chunk chunk) {
        if (handle == null || chunk == null) {
            throw new IllegalArgumentException("A loaded PlotSquared area and chunk are required.");
        }
        long seed = handle.world.getSeed()
                ^ ((long) chunk.getX() << 32)
                ^ (chunk.getZ() & 0xffffffffL);
        BukkitAugmentedGenerator.get(handle.world).populate(handle.world, new Random(seed), chunk);
    }

    /**
     * Called immediately after the central grid chunk is generated. The floor
     * and outer wall are distinct from the substrate supplied by Metropolis;
     * their presence proves that PlotSquared's PARTIAL-area populator actually
     * ran before any schematic slice is allowed to paste.
     */
    static void verifyAugmentedChunk(AreaHandle handle) throws IOException {
        if (handle == null || handle.world == null || handle.area == null) {
            throw new IOException("PlotSquared area is unavailable during generator verification.");
        }
        if (!(handle.area instanceof ClassicPlotWorld classic)) {
            throw new IOException("The active PlotSquared area is not a ClassicPlotWorld.");
        }
        boolean installed = handle.world.getPopulators().stream()
                .anyMatch(populator -> populator instanceof BukkitAugmentedGenerator);
        if (!installed) {
            throw new IOException("PlotSquared's augmented generator disappeared before grid generation.");
        }
        int floorY = classic.PLOT_HEIGHT;
        Material plotFloor = handle.world.getBlockAt(8, floorY, 8).getType();
        Material roadFloor = handle.world.getBlockAt(24, floorY, 8).getType();
        Material internalWall = handle.world.getBlockAt(16, classic.WALL_HEIGHT + 1, 8).getType();
        boolean validPlotFloor = plotFloor == Material.GRASS_BLOCK;
        boolean validRoadFloor = roadFloor == Material.GREEN_CONCRETE || roadFloor == Material.LIME_CONCRETE;
        if (!validPlotFloor || !validRoadFloor || internalWall != Material.SMOOTH_STONE_SLAB) {
            throw new IOException("PlotSquared's augmented generator did not paint the configured grass-plot / concrete-road grid "
                    + "in chunks 0,0 and 1,0 (plot floor=" + plotFloor + ", road floor=" + roadFloor
                    + ", wall=" + internalWall + "). "
                    + "The substrate-only world was not accepted and schematic placement will not begin.");
        }
    }


    /**
     * Verify the R58 substrate contract before placement begins:
     * - an ordinary spawn plot has real dirt over stone;
     * - a road has no substrate underneath its green/lime concrete surface;
     * - a schematic-reserved plot cell has no substrate beneath its P2 floor.
     *
     * Samples are taken from prepared chunks, before internal asset roads are
     * removed and before schematics are pasted.
     */
    static void verifySelectiveSubstrate(AreaHandle handle,
                                         SchematicPlotLayout.Slot reservedSlot) throws IOException {
        if (handle == null || reservedSlot == null
                || !(handle.area instanceof ClassicPlotWorld classic)) {
            throw new IOException("Cannot verify selective PlotWorld substrate without a ClassicPlotWorld and asset slot.");
        }
        int floorY = classic.PLOT_HEIGHT;
        CuboidRegion spawnRegion = handle.spawnPlot.getRegions().iterator().next();
        int spawnX = spawnRegion.getMinimumPoint().x() + spawnRegion.getWidth() / 2;
        int spawnZ = spawnRegion.getMinimumPoint().z() + spawnRegion.getLength() / 2;

        Material spawnFloor = handle.world.getBlockAt(spawnX, floorY, spawnZ).getType();
        Material spawnDirt = handle.world.getBlockAt(spawnX, floorY - 1, spawnZ).getType();
        Material spawnStone = handle.world.getBlockAt(spawnX, floorY - 4, spawnZ).getType();
        if (spawnFloor != Material.GRASS_BLOCK
                || spawnDirt != Material.DIRT || spawnStone != Material.STONE) {
            throw new IOException("An ordinary claimable spawn plot does not have its expected P2 floor and real 3D substrate "
                    + "(floor=" + spawnFloor + ", below=" + spawnDirt + ", deeper=" + spawnStone + ").");
        }

        int reservedX = (reservedSlot.plotX - 1) * GRID_PERIOD + 8;
        int reservedZ = (reservedSlot.plotZ - 1) * GRID_PERIOD + 8;
        Material reservedFloor = handle.world.getBlockAt(reservedX, floorY, reservedZ).getType();
        Material reservedBelow = handle.world.getBlockAt(reservedX, floorY - 1, reservedZ).getType();
        if (reservedFloor != Material.GRASS_BLOCK || !reservedBelow.isAir()) {
            throw new IOException("A schematic-reserved plot cell unexpectedly contains substrate or lost its P2 floor "
                    + "(floor=" + reservedFloor + ", below=" + reservedBelow + ").");
        }

        int roadX = (reservedSlot.plotX - 1) * GRID_PERIOD + PLOT_BLOCKS + 8;
        Material roadFloor = handle.world.getBlockAt(roadX, floorY, reservedZ).getType();
        Material roadBelow = handle.world.getBlockAt(roadX, floorY - 1, reservedZ).getType();
        if ((roadFloor != Material.GREEN_CONCRETE && roadFloor != Material.LIME_CONCRETE)
                || !roadBelow.isAir()) {
            throw new IOException("A PlotSquared road unexpectedly contains substrate or lost its green/lime concrete surface "
                    + "(road=" + roadFloor + ", below=" + roadBelow + ").");
        }
    }

    /**
     * Verify both outer faces of PlotSquared's finite base plot after the
     * prepared boundary chunks have been generated. This catches a missing
     * smooth-stone wrapper rather than checking only an interior plot wall.
     */
    static void verifyOuterBoundaryWrappers(AreaHandle handle) throws IOException {
        if (handle == null || handle.world == null || handle.area == null) {
            throw new IOException("PlotSquared area is unavailable during outer-wrapper verification.");
        }
        if (!(handle.area instanceof ClassicPlotWorld classic)) {
            throw new IOException("The active PlotSquared area is not a ClassicPlotWorld.");
        }
        com.plotsquared.core.location.Location bottom =
                handle.area.getPlotManager().getPlotBottomLocAbs(handle.area.getMin());
        com.plotsquared.core.location.Location top =
                handle.area.getPlotManager().getPlotTopLocAbs(handle.area.getMax());
        int wallY = classic.WALL_HEIGHT + 1;
        int middleX = (bottom.getX() + top.getX()) / 2;
        int middleZ = (bottom.getZ() + top.getZ()) / 2;
        // HybridGen puts each boundary wall one block beyond the plot's
        // top/bottom coordinates (PATH_WIDTH_LOWER / PATH_WIDTH_UPPER).
        Material west = handle.world.getBlockAt(bottom.getX() - 1, wallY, middleZ).getType();
        Material east = handle.world.getBlockAt(top.getX() + 1, wallY, middleZ).getType();
        Material north = handle.world.getBlockAt(middleX, wallY, bottom.getZ() - 1).getType();
        Material south = handle.world.getBlockAt(middleX, wallY, top.getZ() + 1).getType();
        if (west != Material.SMOOTH_STONE_SLAB || east != Material.SMOOTH_STONE_SLAB
                || north != Material.SMOOTH_STONE_SLAB || south != Material.SMOOTH_STONE_SLAB) {
            throw new IOException("PlotSquared did not retain smooth-stone slab wrappers on all four outer grid faces "
                    + "(west=" + west + ", east=" + east + ", north=" + north + ", south=" + south + ").");
        }
    }

    private static void validateArea(PlotArea area, SchematicPlotLayout.Plan plan) throws IOException {
        if (area.getType() != PlotAreaType.PARTIAL || area.getTerrain() != PlotAreaTerrainType.NONE) {
            throw new IOException("The Metropolis world is not registered as a PlotSquared PARTIAL/NONE area.");
        }
        if (!PlotId.of(1, 1).equals(area.getMin())) {
            throw new IOException("The saved PlotSquared area has an unexpected minimum plot ID.");
        }
        if (plan != null && !PlotId.of(plan.widthPlots, plan.depthPlots).equals(area.getMax())) {
            throw new IOException("The existing PlotSquared area has different finite plot bounds from this asset plan. It was left unchanged.");
        }
        if (!(area instanceof HybridPlotWorld hybrid)
                || hybrid.PLOT_WIDTH != PLOT_BLOCKS
                || hybrid.ROAD_WIDTH != ROAD_BLOCKS
                || hybrid.ROAD_OFFSET_X != ROAD_OFFSET
                || hybrid.ROAD_OFFSET_Z != ROAD_OFFSET
                || hybrid.ROAD_SCHEMATIC_ENABLED
                || hybrid.PLOT_SCHEMATIC) {
            throw new IOException("The loaded PlotSquared area does not match the required native 16-block grid with Metropolis-controlled block patterns.");
        }
    }

    private static void configureClassicWorld(ClassicPlotWorld area) {
        area.PLOT_WIDTH = PLOT_BLOCKS;
        area.ROAD_WIDTH = ROAD_BLOCKS;
        area.ROAD_OFFSET_X = ROAD_OFFSET;
        area.ROAD_OFFSET_Z = ROAD_OFFSET;
        area.SIZE = (short) GRID_PERIOD;

        int floorY = Math.min(PluginConfig.getBuildHeight(), 318);
        area.PLOT_HEIGHT = floorY;
        area.ROAD_HEIGHT = floorY;
        area.WALL_HEIGHT = floorY;
        area.PLOT_BEDROCK = true;
        area.PLACE_TOP_BLOCK = true;
        area.MAIN_BLOCK = new BlockBucket("minecraft:stone");
        // Ordinary plot floors remain grass. The two green concretes belong
        // to the striped road surface and replace the former stone-brick road.
        // Perimeter wrappers remain smooth-stone slabs; resin is reserved for cutout cues.
        area.TOP_BLOCK = new BlockBucket("minecraft:grass_block");
        area.ROAD_BLOCK = new BlockBucket("50%minecraft:green_concrete,50%minecraft:lime_concrete");
        area.WALL_BLOCK = new BlockBucket("minecraft:smooth_stone_slab");
        area.CLAIMED_WALL_BLOCK = new BlockBucket("minecraft:smooth_stone_slab");
        area.WALL_FILLING = new BlockBucket("minecraft:air");
    }

    static final class AreaHandle {
        final World world;
        final PlotArea area;
        final int minChunkX;
        final int maxChunkX;
        final int minChunkZ;
        final int maxChunkZ;
        final Plot spawnPlot;

        AreaHandle(World world, PlotArea area, SchematicPlotLayout.Plan plan) throws IOException {
            this.world = world;
            this.area = area;
            CuboidRegion bounds = area.getRegion();
            this.minChunkX = Math.floorDiv(bounds.getMinimumPoint().x(), 16);
            this.maxChunkX = Math.floorDiv(bounds.getMaximumPoint().x(), 16);
            this.minChunkZ = Math.floorDiv(bounds.getMinimumPoint().z(), 16);
            this.maxChunkZ = Math.floorDiv(bounds.getMaximumPoint().z(), 16);

            // Turn every asset footprint into a real PlotSquared merged plot.
            // Every constituent cell is explicitly server-owned, so players
            // cannot claim or build over the schematics and P2 controls access.
            for (SchematicPlotLayout.Slot slot : plan.slots) {
                resolveAndReserve(slot);
            }
            this.spawnPlot = firstFreePlot(plan.widthPlots, plan.depthPlots);
            if (this.spawnPlot == null) {
                throw new IOException("The finite PlotSquared area has no vacant cell for a safe spawn.");
            }
        }

        AreaHandle(World world, PlotArea area) throws IOException {
            this.world = world;
            this.area = area;
            CuboidRegion bounds = area.getRegion();
            this.minChunkX = Math.floorDiv(bounds.getMinimumPoint().x(), 16);
            this.maxChunkX = Math.floorDiv(bounds.getMaximumPoint().x(), 16);
            this.minChunkZ = Math.floorDiv(bounds.getMinimumPoint().z(), 16);
            this.maxChunkZ = Math.floorDiv(bounds.getMaximumPoint().z(), 16);
            this.spawnPlot = firstFreePlot(area.getMax().getX(), area.getMax().getY());
            if (this.spawnPlot == null) {
                throw new IOException("The saved PlotSquared area has no unclaimed plot cell for a safe spawn.");
            }
        }

        private void resolveAndReserve(SchematicPlotLayout.Slot slot) throws IOException {
            int minX = slot.plotX;
            int minZ = slot.plotZ;
            int maxX = minX + slot.plotWidth - 1;
            int maxZ = minZ + slot.plotLength - 1;
            List<Plot> cells = new ArrayList<>(slot.plotWidth * slot.plotLength);

            for (int x = minX; x <= maxX; x++) {
                for (int z = minZ; z <= maxZ; z++) {
                    Plot cell = area.getPlotAbs(PlotId.of(x, z));
                    if (cell == null) throw new IOException("PlotSquared could not resolve plot cell " + x + ";" + z);
                    if (cell.hasOwner() && !DBFunc.SERVER.equals(cell.getOwnerAbs())) {
                        throw new IOException("Asset assignment overlaps a player-owned PlotSquared cell " + x + ";" + z);
                    }
                    if (!cell.hasOwner()) cell.setOwner(DBFunc.SERVER);
                    if (!cell.setFlag(ServerPlotFlag.SERVER_PLOT_TRUE)) {
                        throw new IOException("Could not mark PlotSquared asset cell as server-reserved: " + x + ";" + z);
                    }
                    cells.add(cell);
                }
            }

            // Persist the connected claim and reciprocal merge edges through
            // PlotSquared. HybridGen still paints its regular coordinate grid,
            // independent of these merge flags, so internal road blocks are
            // physically removed after the asset footprint chunks are generated
            // and before schematic pastes begin.
            for (int x = minX; x <= maxX; x++) {
                for (int z = minZ; z <= maxZ; z++) {
                    Plot cell = area.getPlotAbs(PlotId.of(x, z));
                    if (x < maxX) {
                        mergeAdjacentPlots(cell, area.getPlotAbs(PlotId.of(x + 1, z)), false);
                    }
                    if (z < maxZ) {
                        mergeAdjacentPlots(cell, area.getPlotAbs(PlotId.of(x, z + 1)), false);
                    }
                }
            }

            Plot merged = area.getPlotAbs(PlotId.of(minX, minZ)).getBasePlot(false);
            Set<CuboidRegion> regions = merged.getRegions();
            if (regions.size() != 1) {
                throw new IOException("PlotSquared returned a non-rectangular merged region for asset " + slot.request.stableKey);
            }
            CuboidRegion region = regions.iterator().next();
            int regionMinX = region.getMinimumPoint().x();
            int regionMinZ = region.getMinimumPoint().z();
            int regionWidth = region.getWidth();
            int regionLength = region.getLength();

            int freeX = regionWidth - slot.request.width - 32;
            int freeZ = regionLength - slot.request.length - 32;
            if (freeX < 0 || freeZ < 0) {
                throw new IOException("PlotSquared's merged plot does not provide a full 16-block floor margin around " + slot.request.stableKey);
            }
            // Keep paste anchors chunk-aligned while distributing spare
            // 16-block margins evenly in whole 32-block grid steps.
            int marginX = 16 + (freeX / 32) * 16;
            int marginZ = 16 + (freeZ / 32) * 16;
            slot.x = regionMinX + marginX;
            slot.z = regionMinZ + marginZ;
            slot.plotMinX = regionMinX;
            slot.plotMinZ = regionMinZ;
            slot.plotWidthBlocks = regionWidth;
            slot.plotLengthBlocks = regionLength;
        }

        private Plot firstFreePlot(int widthPlots, int depthPlots) {
            for (int x = 1; x <= widthPlots; x++) {
                for (int z = 1; z <= depthPlots; z++) {
                    Plot plot = area.getPlotAbs(PlotId.of(x, z));
                    if (plot != null && !plot.hasOwner()) return plot;
                }
            }
            return null;
        }

        Location spawnLocation(int floorY) {
            CuboidRegion region = spawnPlot.getRegions().iterator().next();
            return new Location(world,
                    region.getMinimumPoint().x() + region.getWidth() / 2.0,
                    floorY + 1.0,
                    region.getMinimumPoint().z() + region.getLength() / 2.0);
        }

        Plot plotAt(int x, int y, int z) {
            PlotId id = area.getPlotManager().getPlotId(x, y, z);
            return id == null ? null : area.getPlotAbs(id);
        }
    }
}
