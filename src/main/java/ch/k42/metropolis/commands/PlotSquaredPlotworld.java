package ch.k42.metropolis.commands;

import ch.k42.metropolis.plugin.MetropolisPlugin;
import ch.k42.metropolis.plugin.PluginConfig;
import com.plotsquared.core.PlotSquared;
import com.plotsquared.core.database.DBFunc;
import com.plotsquared.core.generator.ClassicPlotWorld;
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
import org.bukkit.World;
import org.bukkit.plugin.Plugin;
import com.sk89q.worldedit.regions.CuboidRegion;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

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
                throw new IOException("A plotworld folder already exists but its PlotSquared area is missing. It was left untouched; migrate or rename it before creating the R55 PlotSquared world.");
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
        if (area.getType() != PlotAreaType.PARTIAL || area.getTerrain() != PlotAreaTerrainType.NONE) {
            throw new IOException("The existing Metro PlotSquared area is not configured as PARTIAL/NONE; refusing to generate into a different plot layout.");
        }
        if (!PlotId.of(1, 1).equals(area.getMin())
                || !PlotId.of(plan.widthPlots, plan.depthPlots).equals(area.getMax())) {
            throw new IOException("The existing PlotSquared area has different finite plot bounds from this asset plan. It was left unchanged.");
        }
        if (!(area instanceof ClassicPlotWorld classic)
                || classic.PLOT_WIDTH != PLOT_BLOCKS
                || classic.ROAD_WIDTH != ROAD_BLOCKS
                || classic.ROAD_OFFSET_X != ROAD_OFFSET
                || classic.ROAD_OFFSET_Z != ROAD_OFFSET) {
            throw new IOException("The loaded PlotSquared area does not match the required 16-block plot / 16-block road grid.");
        }
        return new AreaHandle(world, area, plan);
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
        area.TOP_BLOCK = new BlockBucket("minecraft:grass_block");
        area.ROAD_BLOCK = new BlockBucket("minecraft:stone_bricks");
        area.WALL_BLOCK = new BlockBucket("minecraft:resin_brick_slab");
        area.CLAIMED_WALL_BLOCK = new BlockBucket("minecraft:resin_brick_slab");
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

            Plot free = firstFreePlot(plan);
            if (free == null) {
                throw new IOException("The finite PlotSquared area has no vacant cell for a safe spawn.");
            }
            this.spawnPlot = free;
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

            // P2's own merge operation removes the internal road logically and
            // persists the connected plot as one protected claim. Terrain is
            // not painted here; the PlotSquared chunk generator reads the
            // persisted merged edges when the grid chunks are first created.
            for (int x = minX; x <= maxX; x++) {
                for (int z = minZ; z <= maxZ; z++) {
                    Plot cell = area.getPlotAbs(PlotId.of(x, z));
                    if (x < maxX) {
                        cell.mergePlot(area.getPlotAbs(PlotId.of(x + 1, z)), false, null);
                    }
                    if (z < maxZ) {
                        cell.mergePlot(area.getPlotAbs(PlotId.of(x, z + 1)), false, null);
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

        private Plot firstFreePlot(SchematicPlotLayout.Plan plan) {
            for (int x = 1; x <= plan.widthPlots; x++) {
                for (int z = 1; z <= plan.depthPlots; z++) {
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
