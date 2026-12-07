package ch.k42.metropolis.commands;

import ch.k42.metropolis.plugin.MetropolisPlugin;
import ch.k42.metropolis.plugin.PluginConfig;
import java.io.File;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicBoolean;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Biome;
import org.bukkit.generator.BiomeProvider;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.generator.WorldInfo;

/**
 * One-pass PlotWorld generation. Every 16x16 chunk is exactly one PlotSquared
 * cell. Authored asset cells and ordinary claimable plots use grass; the
 * explicitly reserved one-chunk separators use one uniform gray-concrete
 * surface. There are no alternating road/intersection chunk patterns.
 */
public final class PlotworldChunkGenerator extends ChunkGenerator {
    private static final BiomeProvider BIOMES = new BiomeProvider() {
        @Override
        public Biome getBiome(WorldInfo worldInfo, int x, int y, int z) {
            return Biome.PLAINS;
        }

        @Override
        public List<Biome> getBiomes(WorldInfo worldInfo) {
            return List.of(Biome.PLAINS);
        }
    };

    private static final int STONE_DEPTH = PlotworldStoneDepth.MAX_DEPTH;
    private static final Material NON_PLOT_SURFACE = Material.GRAY_CONCRETE;

    private final MetropolisPlugin plugin;
    private final PlotworldTerrainMask topology;
    private final boolean legacyFullSubstrate;
    private final boolean invalidTopology;
    private final AtomicBoolean depthWarningLogged = new AtomicBoolean();

    public PlotworldChunkGenerator() {
        this.plugin = null;
        this.topology = null;
        this.legacyFullSubstrate = false;
        this.invalidTopology = false;
    }

    public PlotworldChunkGenerator(MetropolisPlugin plugin) {
        this(plugin, true);
    }

    public PlotworldChunkGenerator(MetropolisPlugin plugin, boolean directTopology) {
        this.plugin = plugin;
        this.legacyFullSubstrate = !directTopology;
        if (!directTopology) {
            this.topology = null;
            this.invalidTopology = false;
            return;
        }

        PlotworldTerrainMask loaded = null;
        boolean invalid = false;
        File maskFile = new File(plugin.getDataFolder(), PlotworldTerrainMask.FILE_NAME);
        try {
            loaded = PlotworldTerrainMask.load(maskFile);
            if (loaded == null) {
                invalid = true;
                plugin.getLogger().severe("R79 PlotWorld topology mask is missing. Refusing to generate an unplanned grid.");
            } else {
                plugin.getLogger().info("Loaded R74 PlotWorld topology: "
                        + loaded.widthPlots() + "x" + loaded.depthPlots() + " one-chunk cells; "
                        + loaded.reservedCellCount() + " schematic chunks; "
                        + loaded.separatorCellCount() + " uniform concrete separator chunks.");
            }
        } catch (Exception failure) {
            invalid = true;
            plugin.getLogger().severe("R74 PlotWorld topology is unreadable; refusing to generate "
                    + "an unplanned grid: " + failure.getMessage());
        }
        this.topology = loaded;
        this.invalidTopology = invalid;
    }

    @Override
    public boolean shouldGenerateNoise(WorldInfo worldInfo, Random random, int chunkX, int chunkZ) {
        // PlotWorld owns its finite footprint. Never delegate Vanilla noise,
        // including outside the planned grid where chunks must remain void.
        return false;
    }

    @Override
    public boolean shouldGenerateSurface(WorldInfo worldInfo, Random random, int chunkX, int chunkZ) {
        return false;
    }

    @Override
    public boolean shouldGenerateCaves(WorldInfo worldInfo, Random random, int chunkX, int chunkZ) {
        return false;
    }

    @Override
    public boolean shouldGenerateStructures(WorldInfo worldInfo, Random random, int chunkX, int chunkZ) {
        return false;
    }

    @Override
    public boolean shouldGenerateMobs(WorldInfo worldInfo, Random random, int chunkX, int chunkZ) {
        return false;
    }

    @Override
    public boolean shouldGenerateDecorations(WorldInfo worldInfo, Random random, int chunkX, int chunkZ) {
        return false;
    }

    @Override
    public void generateNoise(WorldInfo worldInfo, Random random, int chunkX, int chunkZ, ChunkData data) {
        if (legacyFullSubstrate) {
            generateLegacySubstrate(worldInfo, random, data);
            return;
        }
        if (invalidTopology || topology == null || !topology.containsCell(chunkX, chunkZ)) return;

        int floorY = Math.min(PluginConfig.getBuildHeight(), data.getMaxHeight() - 2);
        int minY = data.getMinHeight();
        if (floorY < minY + 4 || floorY + 1 >= data.getMaxHeight()) return;

        if (topology.isSeparatorCell(chunkX, chunkZ)) {
            // A non-plot chunk is always the same complete 16x16 concrete pad.
            // No edge stripes, corner caps, direction-specific road chunks,
            // or checkerboard intersections are generated.
            data.setRegion(0, floorY, 0, 16, floorY + 1, 16, NON_PLOT_SURFACE);
            drawPlotPerimeter(data, floorY, chunkX, chunkZ);
            return;
        }

        if (topology.isWaterCell(chunkX, chunkZ)) {
            // Boat schematics occupy real one-chunk PlotSquared cells, but
            // their surrounding reserved footprint is a water volume, not a
            // land claim substrate. Fill through the surface so the boat
            // paste can carve its hull/waterline into a consistent sea.
            data.setRegion(0, minY, 0, 16, floorY + 1, 16, Material.WATER);
            return;
        }

        generatePlotCell(data, floorY, minY, !topology.isReservedCell(chunkX, chunkZ));
    }

    /**
     * Paint a type-specific raised indicator border on the concrete plotfloor side
     * of every schematic or ordinary grass plot. Ground remains uniform gray concrete across every
     * non-plot chunk; only the one-block raised perimeter is a slab line, and
     * CONFIG cutout markers replace its slabs in-place after schematic paste.
     */
    private Material indicatorSlabForPlot(int plotChunkX, int plotChunkZ) {
        // Only the raised perimeter indicator changes: schematic assets use
        // resin-brick slabs, while future claimable plots use smooth-stone slabs.
        // Gray-concrete separators and plotfloor top surfaces stay untouched.
        return topology.isReservedCell(plotChunkX, plotChunkZ)
                ? Material.RESIN_BRICK_SLAB : Material.SMOOTH_STONE_SLAB;
    }

    private void drawPlotPerimeter(ChunkData data, int floorY, int chunkX, int chunkZ) {
        int borderY = floorY + 1;
        if (topology.isPlotCell(chunkX - 1, chunkZ)) {
            data.setRegion(0, borderY, 0, 1, borderY + 1, 16, indicatorSlabForPlot(chunkX - 1, chunkZ));
        }
        if (topology.isPlotCell(chunkX + 1, chunkZ)) {
            data.setRegion(15, borderY, 0, 16, borderY + 1, 16, indicatorSlabForPlot(chunkX + 1, chunkZ));
        }
        if (topology.isPlotCell(chunkX, chunkZ - 1)) {
            data.setRegion(0, borderY, 0, 16, borderY + 1, 1, indicatorSlabForPlot(chunkX, chunkZ - 1));
        }
        if (topology.isPlotCell(chunkX, chunkZ + 1)) {
            data.setRegion(0, borderY, 15, 16, borderY + 1, 16, indicatorSlabForPlot(chunkX, chunkZ + 1));
        }

        // The four diagonal buffer cells close each corner of the raised
        // slab outline. Cardinal neighbours carry full 16-block slab runs;
        // these corner caps join those runs without creating extra road cells.
        if (topology.isPlotCell(chunkX - 1, chunkZ - 1)) {
            data.setBlock(0, borderY, 0, indicatorSlabForPlot(chunkX - 1, chunkZ - 1));
        }
        if (topology.isPlotCell(chunkX + 1, chunkZ - 1)) {
            data.setBlock(15, borderY, 0, indicatorSlabForPlot(chunkX + 1, chunkZ - 1));
        }
        if (topology.isPlotCell(chunkX - 1, chunkZ + 1)) {
            data.setBlock(0, borderY, 15, indicatorSlabForPlot(chunkX - 1, chunkZ + 1));
        }
        if (topology.isPlotCell(chunkX + 1, chunkZ + 1)) {
            data.setBlock(15, borderY, 15, indicatorSlabForPlot(chunkX + 1, chunkZ + 1));
        }
    }

    /** Number of stone layers available below the three dirt layers, capped at the configured substrate depth. */
    static int effectiveStoneDepth(int floorY, int minY) {
        return PlotworldStoneDepth.effectiveStoneDepth(floorY, minY);
    }

    private void generatePlotCell(ChunkData data, int floorY, int minY, boolean ordinaryClaimable) {
        if (ordinaryClaimable) {
            int stoneTopExclusive = floorY - 3;
            int effectiveDepth = effectiveStoneDepth(floorY, minY);
            int stoneBottom = stoneTopExclusive - effectiveDepth;
            if (effectiveDepth > 0) {
                data.setRegion(0, stoneBottom, 0, 16, stoneTopExclusive, 16, Material.STONE);
            }
            if (effectiveDepth < STONE_DEPTH && plugin != null
                    && depthWarningLogged.compareAndSet(false, true)) {
                plugin.getLogger().warning("PlotWorld requested " + STONE_DEPTH
                        + " stone layers below its three dirt layers, but this dimension only has room for "
                        + effectiveDepth + " stone layers below Y=" + floorY
                        + ". The substrate is clipped at the world's minimum build height ("
                        + minY + "); world height is not changed.");
            }
            data.setRegion(0, floorY - 3, 0, 16, floorY, 16, Material.DIRT);
        }
        // Asset cells and player-claimable cells share the grass floor;
        // only ordinary claimable plots receive a dirt/stone substrate.
        data.setRegion(0, floorY, 0, 16, floorY + 1, 16, Material.GRASS_BLOCK);
    }

    /** Historical isolated plotworld names retain their old full substrate. */
    private void generateLegacySubstrate(WorldInfo worldInfo, Random random, ChunkData data) {
        int buildHeight = Math.min(PluginConfig.getBuildHeight(), data.getMaxHeight() - 2);
        int minHeight = data.getMinHeight();
        boolean vanillaUnderworld = PluginConfig.isVanillaUnderworld()
                && worldInfo.getEnvironment() == World.Environment.NORMAL
                && minHeight < 0;
        int bedrockFloor = vanillaUnderworld ? minHeight : Math.max(minHeight, 0);

        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                data.setBlock(x, bedrockFloor, z, Material.BEDROCK);
                for (int layer = 1; layer <= 4 && bedrockFloor + layer < buildHeight - 2; layer++) {
                    if (random.nextDouble() < (5 - layer) / 5.0) {
                        data.setBlock(x, bedrockFloor + layer, z, Material.BEDROCK);
                    }
                }
                for (int y = bedrockFloor + 5; y < buildHeight - 3; y++) {
                    Material substrate = vanillaUnderworld && y < 0
                            ? Material.DEEPSLATE : Material.STONE;
                    if (vanillaUnderworld && y >= 0 && y < 8
                            && random.nextDouble() < (8 - y) / 8.0) {
                        substrate = Material.DEEPSLATE;
                    }
                    data.setBlock(x, y, z, substrate);
                }
                for (int y = buildHeight - 3; y < buildHeight; y++) {
                    data.setBlock(x, y, z, Material.DIRT);
                }
                data.setBlock(x, buildHeight, z, Material.STONE_BRICKS);
            }
        }
    }

    @Override
    public List<org.bukkit.generator.BlockPopulator> getDefaultPopulators(World world) {
        return List.of();
    }

    @Override
    public BiomeProvider getDefaultBiomeProvider(WorldInfo worldInfo) {
        return BIOMES;
    }

    @Override
    public org.bukkit.Location getFixedSpawnLocation(World world, Random random) {
        int buildHeight = Math.min(PluginConfig.getBuildHeight(), world.getMaxHeight() - 2);
        return new org.bukkit.Location(world, 8.5, buildHeight + 1.0, 8.5);
    }
}
