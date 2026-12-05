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
import java.util.Random;

/**
 * The PlotSquared adapter for Metropolis's schematic workspace.
 *
 * PlotSquared owns the finite PARTIAL area, cell coordinates, floor and road
 * generation, borders, merge records and claim protection. Metro only maps
 * each source schematic onto PlotSquared plot IDs and pastes into the region
 * returned by PlotSquared.
 */
final class PlotSquaredPlotworld {
    static final String AREA_ID = "metropolis_assets";
    static final int PLOT_BLOCKS = 16;
    static final int ROAD_BLOCKS = 16;
    static final int GRID_PERIOD = PLOT_BLOCKS + ROAD_BLOCKS;
    static final int ROAD_OFFSET = -8; // P2's first plot floor begins at block 0

    private PlotSquaredPlotworld() { }

    /**
     * PlotSquared wraps the Bukkit generator supplied by Metropolis in a
     * BukkitPlotGenerator during world initialization. Treat that wrapper as
     * our generator only when its underlying platform generator is the R55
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

    static AreaHandle create(MetropolisPlugin plugin, SchematicPlotLayout.Plan plan) throws IOException {
        Plugin plotSquaredPlugin = Bukkit.getPluginManager().getPlugin("PlotSquared");
        if (plotSquaredPlugin == null || !plotSquaredPlugin.isEnabled()) {
            throw new IOException("PlotSquared 7.6.1 is required and must be enabled before Metropolis.");
        }
        if (!Bukkit.getPluginManager().isPluginEnabled("WorldEdit")) {
            throw new IOException("WorldEdit is required by PlotSquared and Metropolis.");
        }

        PlotSquared ps = PlotSquared.get();
        PlotArea area = ps.getPlotAreaManager().getPlotArea(CommandMetro.PLOTWORLD_NAME, AREA_ID);
        World world = Bukkit.getWorld(CommandMetro.PLOTWORLD_NAME);

        if (area == null) {
            File worldFolder = new File(Bukkit.getWorldContainer(), CommandMetro.PLOTWORLD_NAME);
            if (world != null || worldFolder.exists()) {
                // Never retrofit PlotSquared over an unrelated or partial older
                // Metro world. That could change existing block/claim geometry.
                throw new IOException("A plotworld folder already exists but its PlotSquared area is missing. It was left untouched; migrate or rename it before creating the Metropolis PlotSquared world.");
            }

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
        }

        if (world == null) world = Bukkit.getWorld(CommandMetro.PLOTWORLD_NAME);
        if (world == null || area == null) {
            throw new IOException("PlotSquared did not register the Metro plotworld and its finite area.");
        }
        ensureAugmentedGenerator(world);
        validateArea(area, plan);
        return new AreaHandle(world, area, plan);
    }

    /**
     * Reattach an existing Metropolis plotworld after a restart. PlotSquared reads the
     * persisted PARTIAL area from its worlds configuration; this verifies that
     * it really reloaded the area instead of letting Metro open a P2-free copy.
     */
    static AreaHandle attachExisting(MetropolisPlugin plugin, World world) throws IOException {
        Plugin plotSquaredPlugin = Bukkit.getPluginManager().getPlugin("PlotSquared");
        if (plotSquaredPlugin == null || !plotSquaredPlugin.isEnabled()) {
            throw new IOException("PlotSquared 7.6.1 is required to open the saved Metropolis plotworld.");
        }
        if (world == null || !CommandMetro.PLOTWORLD_NAME.equals(world.getName())) {
            throw new IOException("The supplied world is not a Metropolis PlotSquared plotworld.");
        }
        PlotSquared ps = PlotSquared.get();
        PlotArea area = ps.getPlotAreaManager().getPlotArea(world.getName(), AREA_ID);
        if (area == null) {
            ps.loadWorld(world.getName(), null);
            area = ps.getPlotAreaManager().getPlotArea(world.getName(), AREA_ID);
        }
        if (area == null) {
            throw new IOException("PlotSquared did not reload the saved finite PARTIAL area. The world was not opened as a generic Metro world.");
        }
        ensureAugmentedGenerator(world);
        validateArea(area, null);
        return new AreaHandle(world, area);
    }

    /**
     * Resume a Metropolis bootstrap that stopped before it began generating chunks.
     * The existing PlotSquared area and any already-persisted server plot
     * records are retained; reservation and merge setup is idempotent.
     */
    static AreaHandle resumeExisting(MetropolisPlugin plugin, World world,
                                     SchematicPlotLayout.Plan plan) throws IOException {
        Plugin plotSquaredPlugin = Bukkit.getPluginManager().getPlugin("PlotSquared");
        if (plotSquaredPlugin == null || !plotSquaredPlugin.isEnabled()) {
            throw new IOException("PlotSquared 7.6.1 is required to resume the saved Metropolis plotworld.");
        }
        if (world == null || !CommandMetro.PLOTWORLD_NAME.equals(world.getName())) {
            throw new IOException("The supplied world is not a Metropolis PlotSquared plotworld.");
        }
        PlotArea area = PlotSquared.get().getPlotAreaManager().getPlotArea(world.getName(), AREA_ID);
        if (area == null) {
            throw new IOException("The existing world has no registered PlotSquared area to resume.");
        }
        ensureAugmentedGenerator(world);
        validateArea(area, plan);
        return new AreaHandle(world, area, plan);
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
        Material internalWall = handle.world.getBlockAt(16, classic.WALL_HEIGHT + 1, 8).getType();
        boolean validFloor = plotFloor == Material.GREEN_CONCRETE || plotFloor == Material.LIME_CONCRETE;
        if (!validFloor || internalWall != Material.SMOOTH_STONE_SLAB) {
            throw new IOException("PlotSquared's augmented generator did not paint the configured grid in chunk 0,0 "
                    + "(plot floor=" + plotFloor + ", wall=" + internalWall + "). "
                    + "The substrate-only world was not accepted and schematic placement will not begin.");
        }
    }

    /**
     * A partial first bootstrap may have reserved server-owned cells before
     * it failed. Those records are safe to resume. A player-owned plot is a
     * strong signal that this incomplete world has become user data and must
     * be left untouched by automatic recovery.
     */
    static boolean hasPlayerOwnedPlots(World world) {
        if (world == null) return true;
        PlotArea area = PlotSquared.get().getPlotAreaManager().getPlotArea(world.getName(), AREA_ID);
        if (area == null) return true;
        for (Plot plot : area.getPlots()) {
            if (plot.hasOwner() && !DBFunc.SERVER.equals(plot.getOwnerAbs())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Verify both outer faces of PlotSquared's final base plot after all
     * merged-claim road strips have been removed. This catches a missing P2
     * wrapper at the finite grid boundary rather than checking only an
     * interior plot wall.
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
        // Each P2 plot floor is a deterministic-per-column 50/50 mix of
        // the two green concretes. Streets remain stone brick; perimeter
        // wrappers are smooth-stone slabs. Resin is reserved for cutout cues.
        area.TOP_BLOCK = new BlockBucket("50%minecraft:green_concrete,50%minecraft:lime_concrete");
        area.ROAD_BLOCK = new BlockBucket("minecraft:stone_bricks");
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
            // independent of these merge flags, so the internal road blocks are
            // physically removed later by removeInternalRoads() after the full
            // base grid has been generated and before schematic pastes begin.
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
