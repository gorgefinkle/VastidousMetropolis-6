package ch.k42.metropolis.commands;

import ch.k42.metropolis.plugin.MetropolisPlugin;
import ch.k42.metropolis.plugin.PluginConfig;
import com.plotsquared.core.PlotSquared;
import com.plotsquared.bukkit.generator.BukkitPlotGenerator;
import com.plotsquared.bukkit.generator.BukkitAugmentedGenerator;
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
import java.util.List;
import java.util.Set;

/**
 * The PlotSquared adapter for Metropolis's schematic workspace.
 *
 * PlotSquared owns the finite PARTIAL area, 16x16 cell coordinates, merge
 * records and claim protection. Metropolis disables PlotSquared's native road
 * cadence and reserves complete one-chunk concrete separators itself, giving
 * every schematic an exact chunk-rounded merged claim.
 */
public final class PlotSquaredPlotworld {
    static final String AREA_ID = "metropolis_assets";
    static final int PLOT_BLOCKS = 16;
    static final int ROAD_BLOCKS = 0;
    static final int GRID_PERIOD = PLOT_BLOCKS;
    static final int ROAD_OFFSET = 0; // each P2 cell is exactly one chunk; separators are explicit cells

    private PlotSquaredPlotworld() { }

    /**
     * Bound the playable workspace to the complete planned one-chunk grid.
     * Minecraft's
     * world border is square; for a rectangular layout it is sized to the
     * longer axis and centered on the exact planned bounds. The direct
     * generator emits no terrain outside the rectangular grid, so the extra
     * square-border corners are void rather than an endless flat plane.
     */
    static void configureWorkspaceWorldBorder(AreaHandle handle,
                                              SchematicPlotLayout.Plan plan) throws IOException {
        if (handle == null || handle.world == null || plan == null) {
            throw new IOException("Cannot configure the PlotWorld border without a world and finite layout plan.");
        }

        long minBlockX = Math.multiplyExact((long) plan.minChunkX, 16L);
        long minBlockZ = Math.multiplyExact((long) plan.minChunkZ, 16L);
        long maxBlockXExclusive = Math.multiplyExact((long) plan.maxChunkX + 1L, 16L);
        long maxBlockZExclusive = Math.multiplyExact((long) plan.maxChunkZ + 1L, 16L);
        long width = Math.subtractExact(maxBlockXExclusive, minBlockX);
        long depth = Math.subtractExact(maxBlockZExclusive, minBlockZ);
        long borderSize = Math.max(width, depth);

        if (width < 1L || depth < 1L || borderSize > 59_999_968L) {
            throw new IOException("The planned PlotWorld grid cannot fit inside Minecraft's supported world-border size "
                    + "(grid=" + width + "x" + depth + ", border=" + borderSize + ").");
        }

        org.bukkit.WorldBorder border = handle.world.getWorldBorder();
        border.setCenter((minBlockX + maxBlockXExclusive) / 2.0d,
                (minBlockZ + maxBlockZExclusive) / 2.0d);
        border.setSize((double) borderSize);
        border.setDamageBuffer(0.0d);
        border.setWarningDistance(16);
        border.setWarningTime(10);
    }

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
                // Keep the current completed workspace's PlotSquared area
                // configuration across restarts. Removing this entry after
                // PlotWorld creation would leave its region files on disk but
                // silently discard the area definition needed for claims,
                // plot ownership and teleporting back into the workspace.
                File workspaceFolder = new File(Bukkit.getWorldContainer(), worldName);
                if (CommandMetro.PLOTWORLD_NAME.equals(worldName)
                        && CommandMetro.hasCompletedWorkspaceMarker(workspaceFolder)) {
                    plugin.getLogger().info("Preserving the completed PlotWorld PlotSquared area configuration for restart.");
                    continue;
                }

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
            // These values must survive a server restart: a reloaded area with
            // PlotSquared's old nonzero road width would reinterpret every cell
            // and invalidate the immutable R74 chunk topology.
            ps.getWorldConfiguration().set(areaPath + ".plot.size", PLOT_BLOCKS);
            ps.getWorldConfiguration().set(areaPath + ".road.width", ROAD_BLOCKS);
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
        disableAugmentedGenerator(world);
        verifyAugmentedGeneratorDisabled(world);
        validateArea(area, plan);
        AreaHandle handle = new AreaHandle(world, area, plan);
        validateTerrainMaskAlignment(handle, plan);
        return handle;
    }

    /**
     * R64 deliberately bypasses PlotSquared's PARTIAL-area augmented populator.
     * Its AugmentedUtils path clears and repaints every block in every prepared
     * chunk. Metropolis now writes PlotSquared-compatible surface geometry
     * directly into ChunkData using the precomputed per-asset merge topology.
     * PlotSquared still owns the finite area, plot IDs, claims and merge flags.
     */
    public static void disableAugmentedGenerator(World world) {
        if (world == null) return;
        PlotArea area = PlotSquared.get().getPlotAreaManager().getPlotArea(world.getName(), AREA_ID);
        if (area instanceof HybridPlotWorld hybrid) {
            // P2 must not inject optional global road/plot schematics when its
            // manager services later claim and merge operations.
            hybrid.ROAD_SCHEMATIC_ENABLED = false;
            hybrid.PLOT_SCHEMATIC = false;
        }
        world.getPopulators().removeIf(populator -> populator instanceof BukkitAugmentedGenerator);
    }

    private static void verifyAugmentedGeneratorDisabled(World world) throws IOException {
        if (world == null) throw new IOException("The PlotWorld is missing.");
        boolean installed = world.getPopulators().stream()
                .anyMatch(populator -> populator instanceof BukkitAugmentedGenerator);
        if (installed) {
            throw new IOException("PlotSquared's clear-and-repaint augmented populator is still active. "
                    + "R64 requires direct chunk-data generation to avoid double-generation.");
        }
    }

    /**
     * Validate the chunk-aligned mask against PlotSquared's underlying plot
     * geometry before any bulk preparation or schematic paste is allowed.
     *
     * getPlotIdAbs() checks PlotSquared's underlying cell grid without applying
     * merge ownership. With ROAD_WIDTH=0, each 16x16 cell maps directly to one
     * physical chunk; the area region's one-block wrapper is checked separately.
     */
    private static void validateTerrainMaskAlignment(AreaHandle handle,
                                                     SchematicPlotLayout.Plan plan) throws IOException {
        int sampleY = handle.area instanceof ClassicPlotWorld classic
                ? classic.PLOT_HEIGHT : PluginConfig.getBuildHeight();
        for (int plotX = 1; plotX <= plan.widthPlots; plotX++) {
            for (int plotZ = 1; plotZ <= plan.depthPlots; plotZ++) {
                int chunkX = plotX - 1;
                int chunkZ = plotZ - 1;
                int blockX = chunkX * 16 + 8;
                int blockZ = chunkZ * 16 + 8;
                PlotId actual = handle.area.getPlotManager().getPlotIdAbs(blockX, sampleY, blockZ);
                if (!PlotId.of(plotX, plotZ).equals(actual)) {
                    throw new IOException("PlotSquared's one-chunk cell geometry disagrees with the PlotWorld mask "
                            + "at chunk [" + chunkX + "," + chunkZ + "] (expected "
                            + PlotId.of(plotX, plotZ) + ", got " + actual + ").");
                }
            }
        }
        CuboidRegion areaBounds = handle.area.getRegion();
        if (areaBounds.getMinimumPoint().x() != -1 || areaBounds.getMinimumPoint().z() != -1
                || areaBounds.getMaximumPoint().x() != plan.widthPlots * 16
                || areaBounds.getMaximumPoint().z() != plan.depthPlots * 16) {
            throw new IOException("PlotSquared's zero-road region wrapper does not match the exact one-chunk grid.");
        }
    }

    /** Prepare the exact finite one-chunk grid from the immutable R74 topology. */
    static List<Long> allGridChunks(AreaHandle handle) throws IOException {
        if (handle == null || handle.world == null || handle.area == null) {
            throw new IOException("Cannot enumerate the finite PlotSquared grid before its area is registered.");
        }
        long width = (long) handle.maxChunkX - handle.minChunkX + 1L;
        long depth = (long) handle.maxChunkZ - handle.minChunkZ + 1L;
        if (width < 1L || depth < 1L || Math.multiplyExact(width, depth) > Integer.MAX_VALUE) {
            throw new IOException("The finite PlotSquared grid has invalid chunk bounds.");
        }
        List<Long> chunks = new ArrayList<>(Math.toIntExact(width * depth));
        for (int chunkX = handle.minChunkX; chunkX <= handle.maxChunkX; chunkX++) {
            for (int chunkZ = handle.minChunkZ; chunkZ <= handle.maxChunkZ; chunkZ++) {
                chunks.add(((long) chunkX << 32) | (chunkZ & 0xffffffffL));
            }
        }
        return List.copyOf(chunks);
    }

    /** The immutable R74 mask is persisted before world creation; never replay AugmentedUtils. */
    static void assertDirectChunk(AreaHandle handle, Chunk chunk) throws IOException {
        if (handle == null || chunk == null) {
            throw new IOException("A loaded PlotSquared area and generated chunk are required.");
        }
        verifyAugmentedGeneratorDisabled(handle.world);
    }

    /** Verify an entire non-plot chunk is one uniform concrete pad with a hollow underside. */
    static void verifyDirectGridChunk(AreaHandle handle) throws IOException {
        if (handle == null || handle.world == null || handle.area == null) {
            throw new IOException("PlotSquared area is unavailable during direct-grid verification.");
        }
        if (!(handle.area instanceof ClassicPlotWorld classic)) {
            throw new IOException("The active PlotSquared area is not a ClassicPlotWorld.");
        }
        verifyAugmentedGeneratorDisabled(handle.world);

        // The outer one-chunk margin is deliberately a concrete separator.
        // Unlike the old alternating P2 road/intersection geometry, every
        // non-plot chunk has the same 16x16 gray-concrete surface.
        int floorY = classic.PLOT_HEIGHT;
        for (int localX = 0; localX < 16; localX++) {
            for (int localZ = 0; localZ < 16; localZ++) {
                Material surface = handle.world.getBlockAt(localX, floorY, localZ).getType();
                Material below = handle.world.getBlockAt(localX, floorY - 1, localZ).getType();
                if (surface != Material.GRAY_CONCRETE || !below.isAir()) {
                    throw new IOException("R74 one-chunk separator is not uniformly gray concrete and hollow "
                            + "at local block [" + localX + "," + localZ + "] "
                            + "(surface=" + surface + ", below=" + below + ").");
                }
            }
        }
    }

    /** Verify grass claimable plots, the expected substrate, and an exact asset-sized PlotSquared merge. */
    static void verifySelectiveSubstrate(AreaHandle handle,
                                         SchematicPlotLayout.Slot reservedSlot) throws IOException {
        if (handle == null || reservedSlot == null
                || !(handle.area instanceof ClassicPlotWorld classic)) {
            throw new IOException("Cannot verify PlotWorld substrate without a ClassicPlotWorld and asset slot.");
        }
        int floorY = classic.PLOT_HEIGHT;
        if (handle.spawnPlot.getRegions().size() != 1) {
            throw new IOException("The ordinary verification plot is not one rectangular region.");
        }
        CuboidRegion spawnRegion = handle.spawnPlot.getRegions().iterator().next();
        if (spawnRegion.getWidth() != 16 || spawnRegion.getLength() != 16) {
            throw new IOException("A claimable PlotSquared cell is not exactly one 16x16 chunk ("
                    + spawnRegion.getWidth() + "x" + spawnRegion.getLength() + ").");
        }
        int spawnX = spawnRegion.getMinimumPoint().x() + 8;
        int spawnZ = spawnRegion.getMinimumPoint().z() + 8;

        Material spawnFloor = handle.world.getBlockAt(spawnX, floorY, spawnZ).getType();
        for (int depth = 1; depth <= 3; depth++) {
            Material dirt = handle.world.getBlockAt(spawnX, floorY - depth, spawnZ).getType();
            if (dirt != Material.DIRT) {
                throw new IOException("Ordinary claimable plot is missing dirt layer " + depth
                        + " beneath its grass surface (found " + dirt + ").");
            }
        }
        Material spawnStone = handle.world.getBlockAt(spawnX, floorY - 4, spawnZ).getType();
        if (spawnFloor != Material.GRASS_BLOCK || spawnStone != Material.STONE) {
            throw new IOException("Ordinary claimable plot does not have grass / 3 dirt / stone substrate "
                    + "(floor=" + spawnFloor + ", deeper=" + spawnStone + ").");
        }

        int reservedMinX = (reservedSlot.plotX - 1) * PLOT_BLOCKS;
        int reservedMinZ = (reservedSlot.plotZ - 1) * PLOT_BLOCKS;
        int expectedWidth = reservedSlot.plotWidth * PLOT_BLOCKS;
        int expectedLength = reservedSlot.plotLength * PLOT_BLOCKS;
        if (reservedSlot.plotWidthBlocks != expectedWidth || reservedSlot.plotLengthBlocks != expectedLength
                || reservedSlot.plotMinX != reservedMinX || reservedSlot.plotMinZ != reservedMinZ) {
            throw new IOException("PlotSquared's merged asset rectangle does not equal its exact chunk-rounded "
                    + "schematic footprint (expected=" + expectedWidth + "x" + expectedLength
                    + ", actual=" + reservedSlot.plotWidthBlocks + "x" + reservedSlot.plotLengthBlocks + ").");
        }
        int reservedX = reservedMinX + 8;
        int reservedZ = reservedMinZ + 8;
        Material reservedFloor = handle.world.getBlockAt(reservedX, floorY, reservedZ).getType();
        Material reservedBelow = handle.world.getBlockAt(reservedX, floorY - 1, reservedZ).getType();
        if (SchematicPlotLayout.isWaterSlot(reservedSlot.request)) {
            if (reservedFloor != Material.WATER || reservedBelow != Material.WATER) {
                throw new IOException("A boat schematic-reserved chunk must be water through its substrate "
                        + "(floor=" + reservedFloor + ", below=" + reservedBelow + ").");
            }
        } else if (reservedFloor != Material.GRASS_BLOCK || !reservedBelow.isAir()) {
            throw new IOException("A land schematic-reserved chunk must have grass with no substrate below "
                    + "(floor=" + reservedFloor + ", below=" + reservedBelow + ").");
        }

        // The separator at the finite grid origin must be a complete concrete
        // chunk, not a directional road strip or checkerboard intersection.
        Material separatorFloor = handle.world.getBlockAt(8, floorY, 8).getType();
        Material separatorBelow = handle.world.getBlockAt(8, floorY - 1, 8).getType();
        if (separatorFloor != Material.GRAY_CONCRETE || !separatorBelow.isAir()) {
            throw new IOException("A reserved non-plot chunk is not uniformly gray concrete with a hollow underside.");
        }
    }

    /**
     * Verify every vacant PlotSquared cell is a bounded grass plot, and every
     * other non-schematic cell is an explicitly protected concrete plotfloor
     * chunk. Both schematic and claimable plot edges use resin-brick slabs.
     */
    static void verifyOuterBoundaryWrappers(AreaHandle handle) throws IOException {
        if (handle == null || handle.world == null || handle.plan == null
                || !(handle.area instanceof ClassicPlotWorld classic)) {
            throw new IOException("PlotSquared area is unavailable during plotfloor verification.");
        }
        int floorY = classic.PLOT_HEIGHT;
        if (handle.plan.separatorCells.isEmpty() || handle.plan.unclaimedCells.isEmpty()) {
            throw new IOException("The finite workspace must contain both protected plotfloor and claimable grass plots.");
        }

        Set<Long> separators = new java.util.HashSet<>();
        for (SchematicPlotLayout.Cell cell : handle.plan.separatorCells) {
            separators.add(cellKey(cell.x(), cell.z()));
        }

        // All designated claim cells must remain individually claimable
        // 16x16 plots. Each of their eight surrounding cells is server-owned
        // concrete, so no grass area can merge visually into a giant field.
        int sampleStride = Math.max(1, handle.plan.unclaimedCells.size() / 32);
        for (int i = 0; i < handle.plan.unclaimedCells.size(); i++) {
            SchematicPlotLayout.Cell cell = handle.plan.unclaimedCells.get(i);
            Plot plot = handle.area.getPlotAbs(PlotId.of(cell.x() + 1, cell.z() + 1));
            if (plot == null || plot.hasOwner() || plot.getRegions().size() != 1) {
                throw new IOException("Planned empty plot [" + cell.x() + "," + cell.z()
                        + "] is not one unclaimed PlotSquared cell.");
            }
            CuboidRegion region = plot.getRegions().iterator().next();
            if (region.getWidth() != 16 || region.getLength() != 16) {
                throw new IOException("An empty PlotSquared plot is not exactly one 16x16 chunk at ["
                        + cell.x() + "," + cell.z() + "].");
            }
            for (int dz = -1; dz <= 1; dz++) {
                for (int dx = -1; dx <= 1; dx++) {
                    if (dx == 0 && dz == 0) continue;
                    int nx = cell.x() + dx;
                    int nz = cell.z() + dz;
                    if (!separators.contains(cellKey(nx, nz))) {
                        throw new IOException("Empty plot [" + cell.x() + "," + cell.z()
                                + "] is missing its complete eight-cell concrete buffer at [" + nx + "," + nz + "].");
                    }
                    Plot buffer = handle.area.getPlotAbs(PlotId.of(nx + 1, nz + 1));
                    if (buffer == null || !DBFunc.SERVER.equals(buffer.getOwnerAbs())
                            || !buffer.getFlag(ServerPlotFlag.SERVER_PLOT_TRUE)) {
                        throw new IOException("Plotfloor cell [" + nx + "," + nz
                                + "] is not protected from player claims.");
                    }
                }
            }

            // Unclaimed plots use smooth-stone indicator edging. Schematic
            // footprints retain resin-brick edging in the separate check below.
            if (i % sampleStride == 0 || i == handle.plan.unclaimedCells.size() - 1) {
                int minX = cell.x() * 16;
                int minZ = cell.z() * 16;
                int centerX = minX + 8;
                int centerZ = minZ + 8;
                Material west = handle.world.getBlockAt(minX - 1, floorY + 1, centerZ).getType();
                Material east = handle.world.getBlockAt(minX + 16, floorY + 1, centerZ).getType();
                Material north = handle.world.getBlockAt(centerX, floorY + 1, minZ - 1).getType();
                Material south = handle.world.getBlockAt(centerX, floorY + 1, minZ + 16).getType();
                if (west != Material.SMOOTH_STONE_SLAB || east != Material.SMOOTH_STONE_SLAB
                        || north != Material.SMOOTH_STONE_SLAB || south != Material.SMOOTH_STONE_SLAB) {
                    throw new IOException("An unclaimed grass plot is missing its smooth-stone slab indicator ring at ["
                            + cell.x() + "," + cell.z() + "] (west=" + west + ", east=" + east
                            + ", north=" + north + ", south=" + south + ").");
                }
            }
        }

        // Check every schematic allocation, not just the first one. The
        // source bounds stay exact; each surrounding plotfloor edge is outside
        // the clipboard and receives the resin-brick slab indicator.
        for (SchematicPlotLayout.Slot slot : handle.plan.slots) {
            int westX = slot.plotMinX - 1;
            int eastX = slot.plotMinX + slot.plotWidthBlocks;
            int northZ = slot.plotMinZ - 1;
            int southZ = slot.plotMinZ + slot.plotLengthBlocks;
            int centerX = slot.plotMinX + slot.plotWidthBlocks / 2;
            int centerZ = slot.plotMinZ + slot.plotLengthBlocks / 2;
            Material west = handle.world.getBlockAt(westX, floorY + 1, centerZ).getType();
            Material east = handle.world.getBlockAt(eastX, floorY + 1, centerZ).getType();
            Material north = handle.world.getBlockAt(centerX, floorY + 1, northZ).getType();
            Material south = handle.world.getBlockAt(centerX, floorY + 1, southZ).getType();
            if (west != Material.RESIN_BRICK_SLAB || east != Material.RESIN_BRICK_SLAB
                    || north != Material.RESIN_BRICK_SLAB || south != Material.RESIN_BRICK_SLAB) {
                throw new IOException("Schematic '" + slot.request.stableKey
                        + "' does not have a complete resin-brick slab perimeter (west=" + west
                        + ", east=" + east + ", north=" + north + ", south=" + south + ").");
            }
        }

        // Check a deterministic spread of separator surfaces and their P2
        // protection state, including the outer perimeter and internal gaps.
        int checks = Math.min(32, handle.plan.separatorCells.size());
        for (int i = 0; i < checks; i++) {
            int index = checks == 1 ? 0
                    : (int) ((long) i * (handle.plan.separatorCells.size() - 1) / (checks - 1));
            SchematicPlotLayout.Cell cell = handle.plan.separatorCells.get(index);
            int x = cell.x() * 16 + 8;
            int z = cell.z() * 16 + 8;
            Material surface = handle.world.getBlockAt(x, floorY, z).getType();
            Material underside = handle.world.getBlockAt(x, floorY - 1, z).getType();
            if (surface != Material.GRAY_CONCRETE || !underside.isAir()) {
                throw new IOException("Plotfloor chunk [" + cell.x() + "," + cell.z()
                        + "] is not a full hollow gray-concrete pad (surface=" + surface
                        + ", below=" + underside + ").");
            }
            Plot plot = handle.area.getPlotAbs(PlotId.of(cell.x() + 1, cell.z() + 1));
            if (plot == null || !DBFunc.SERVER.equals(plot.getOwnerAbs())
                    || !plot.getFlag(ServerPlotFlag.SERVER_PLOT_TRUE)) {
                throw new IOException("Plotfloor chunk [" + cell.x() + "," + cell.z()
                        + "] is not protected as a server-reserved PlotSquared cell.");
            }
        }
    }

    private static long cellKey(int x, int z) {
        return ((long) x << 32) | (z & 0xffffffffL);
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
            throw new IOException("The loaded PlotSquared area does not match the required one-chunk/no-native-road grid.");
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
        area.PLOT_BEDROCK = false;
        area.PLACE_TOP_BLOCK = true;
        area.MAIN_BLOCK = new BlockBucket("minecraft:stone");
        // PlotSquared contributes no road chunks. Metropolis explicitly
        // reserves one-chunk concrete gutters between schematic clusters.
        area.TOP_BLOCK = new BlockBucket("minecraft:grass_block");
        area.ROAD_BLOCK = new BlockBucket("minecraft:gray_concrete");
        area.WALL_BLOCK = new BlockBucket("minecraft:air");
        // ROAD_WIDTH=0 disables PlotSquared wall rows; the concrete gutter is
        // generated once by Metropolis and remains the sole non-plot chunk type.
        area.CLAIMED_WALL_BLOCK = new BlockBucket("minecraft:smooth_stone_slab");
        area.WALL_FILLING = new BlockBucket("minecraft:air");
    }

    static final class AreaHandle {
        final World world;
        final PlotArea area;
        final SchematicPlotLayout.Plan plan;
        final int minChunkX;
        final int maxChunkX;
        final int minChunkZ;
        final int maxChunkZ;
        final Plot spawnPlot;

        AreaHandle(World world, PlotArea area, SchematicPlotLayout.Plan plan) throws IOException {
            this.world = world;
            this.area = area;
            this.plan = plan;
            CuboidRegion bounds = area.getRegion();
            this.minChunkX = plan.minChunkX;
            this.maxChunkX = plan.maxChunkX;
            this.minChunkZ = plan.minChunkZ;
            this.maxChunkZ = plan.maxChunkZ;
            if (bounds.getMinimumPoint().x() != -1 || bounds.getMinimumPoint().z() != -1
                    || bounds.getMaximumPoint().x() != plan.widthPlots * 16
                    || bounds.getMaximumPoint().z() != plan.depthPlots * 16) {
                throw new IOException("PlotSquared's expanded region bounds do not match its exact one-chunk grid.");
            }

            // Turn every asset footprint into a real PlotSquared merged plot.
            // Every constituent cell is explicitly server-owned, so players
            // cannot claim or build over the schematics and P2 controls access.
            for (SchematicPlotLayout.Slot slot : plan.slots) {
                resolveAndReserve(slot, plan.slots);
            }
            reserveSeparatorCells(plan.separatorCells);
            this.spawnPlot = firstFreePlot(plan.widthPlots, plan.depthPlots);
            if (this.spawnPlot == null) {
                throw new IOException("The finite PlotSquared area has no vacant cell for a safe spawn.");
            }
        }

        private void reserveSeparatorCells(List<SchematicPlotLayout.Cell> separators) throws IOException {
            for (SchematicPlotLayout.Cell coordinate : separators) {
                int plotX = coordinate.x() + 1;
                int plotZ = coordinate.z() + 1;
                Plot cell = area.getPlotAbs(PlotId.of(plotX, plotZ));
                if (cell == null) {
                    throw new IOException("PlotSquared could not resolve concrete separator cell "
                            + coordinate.x() + ";" + coordinate.z());
                }
                if (cell.hasOwner() && !DBFunc.SERVER.equals(cell.getOwnerAbs())) {
                    throw new IOException("Concrete separator overlaps a player-owned PlotSquared cell "
                            + plotX + ";" + plotZ);
                }
                if (!cell.hasOwner()) cell.setOwner(DBFunc.SERVER);
                if (!cell.setFlag(ServerPlotFlag.SERVER_PLOT_TRUE)) {
                    throw new IOException("Could not mark concrete separator as server-reserved: "
                            + plotX + ";" + plotZ);
                }
            }
        }

        private void resolveAndReserve(SchematicPlotLayout.Slot slot,
                                        List<SchematicPlotLayout.Slot> allSlots) throws IOException {
            int minX = slot.plotX;
            int minZ = slot.plotZ;
            int maxX = minX + slot.plotWidth - 1;
            int maxZ = minZ + slot.plotLength - 1;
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
                }
            }

            // Persist the connected claim and reciprocal merge edges through
            // PlotSquared. ROAD_WIDTH=0 means these one-chunk cells meet edge
            // to edge; there are no internal road blocks to remove or repaint.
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
            int expectedRegionWidth = Math.multiplyExact(slot.plotWidth, PLOT_BLOCKS);
            int expectedRegionLength = Math.multiplyExact(slot.plotLength, PLOT_BLOCKS);
            if (regionWidth != expectedRegionWidth || regionLength != expectedRegionLength) {
                throw new IOException("PlotSquared's merged footprint is not the exact one-chunk allocation for "
                        + slot.request.stableKey + " (expected=" + expectedRegionWidth + "x" + expectedRegionLength
                        + ", actual=" + regionWidth + "x" + regionLength + ").");
            }

            int freeX = regionWidth - slot.request.width;
            int freeZ = regionLength - slot.request.length;
            if (freeX < 0 || freeZ < 0) {
                throw new IOException("PlotSquared's merged plot is too small for the exact source schematic "
                        + slot.request.stableKey + " (plot=" + regionWidth + "x" + regionLength
                        + ", schematic=" + slot.request.width + "x" + slot.request.length + ").");
            }
            // Preserve source clipboard dimensions exactly inside the exact
            // chunk-rounded merged plot. A one-chunk concrete separator is
            // separately allocated between asset rectangles.
            // Another source begins one cell beyond this merged footprint:
            // the intervening cell is the explicit concrete gutter. Keep any
            // sub-chunk fit remainder on the far side, so that gutter remains
            // exactly one chunk between the authored source bounds.
            SchematicPlotLayout.NeighborSides neighbors =
                    SchematicPlotLayout.neighborsAcrossGutters(slot, allSlots);
            int marginX = SchematicPlotLayout.anchorOffset(freeX, neighbors.west(), neighbors.east());
            int marginZ = SchematicPlotLayout.anchorOffset(freeZ, neighbors.north(), neighbors.south());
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
