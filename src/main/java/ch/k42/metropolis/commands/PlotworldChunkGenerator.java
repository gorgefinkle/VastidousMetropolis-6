package ch.k42.metropolis.commands;

import ch.k42.metropolis.plugin.MetropolisPlugin;
import ch.k42.metropolis.plugin.PluginConfig;
import java.io.File;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicBoolean;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Biome;
import org.bukkit.generator.BiomeProvider;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.generator.WorldInfo;

/**
 * Direct, one-pass PlotWorld chunk generator.
 *
 * The complete schematic allocation and merge-edge map are persisted before
 * Paper creates the world. Every new chunk is therefore generated with its
 * final plot/road/asset topology: no PlotSquared clear-and-repaint populator,
 * no post-generation road strips, and no full-height block queue.
 *
 * Only ordinary claimable plot interiors receive the requested simple
 * substrate. Roads, walls and server-reserved asset footprints stay hollow.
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

    private static final int STONE_DEPTH = 200;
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

    /**
     * The old R52/R55 world names remain isolated from the current topology
     * file and keep their historical substrate behavior. Only the exact
     * current PlotWorld uses the R69 direct topology generator.
     */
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
                plugin.getLogger().severe("R69 PlotWorld topology mask is missing. Refusing to generate an unplanned plot grid.");
            } else {
                plugin.getLogger().info("Loaded R69 PlotWorld topology: "
                        + loaded.widthPlots() + "x" + loaded.depthPlots()
                        + " base plots; " + loaded.reservedCellCount() + " reserved cells; "
                        + loaded.eastMergeCount() + " east merges; "
                        + loaded.southMergeCount() + " south merges.");
            }
        } catch (Exception failure) {
            invalid = true;
            plugin.getLogger().severe("R69 PlotWorld topology is unreadable; refusing to generate "
                    + "an unplanned grid: " + failure.getMessage());
        }
        this.topology = loaded;
        this.invalidTopology = invalid;
    }

    @Override
    public boolean shouldGenerateNoise(WorldInfo worldInfo, Random random, int chunkX, int chunkZ) {
        return true;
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
        if (invalidTopology || topology == null) return;

        int floorY = Math.min(PluginConfig.getBuildHeight(), data.getMaxHeight() - 2);
        int minY = data.getMinHeight();
        if (floorY < minY + 4 || floorY + 1 >= data.getMaxHeight()) return;

        boolean plotX = Math.floorMod(chunkX, 2) == 0;
        boolean plotZ = Math.floorMod(chunkZ, 2) == 0;
        int cellX = Math.floorDiv(chunkX, 2);
        int cellZ = Math.floorDiv(chunkZ, 2);

        if (plotX && plotZ) {
            if (!topology.containsCell(cellX, cellZ)) return;
            generatePlotCell(data, floorY, minY, cellX, cellZ);
            return;
        }

        if (!plotX && plotZ) {
            if (cellZ < 0 || cellZ >= topology.depthPlots()
                    || cellX < -1 || cellX >= topology.widthPlots()) return;
            generateEastRoadChunk(data, floorY, minY, chunkX, cellX, cellZ);
            return;
        }

        if (plotX) {
            if (cellX < 0 || cellX >= topology.widthPlots()
                    || cellZ < -1 || cellZ >= topology.depthPlots()) return;
            generateSouthRoadChunk(data, floorY, minY, chunkZ, cellX, cellZ);
            return;
        }

        if (cellX < -1 || cellX >= topology.widthPlots()
                || cellZ < -1 || cellZ >= topology.depthPlots()) return;
        generateRoadIntersection(data, floorY, minY, chunkX, chunkZ, cellX, cellZ);
    }

    private void generatePlotCell(ChunkData data, int floorY, int minY, int cellX, int cellZ) {
        if (!topology.isReservedCell(cellX, cellZ)) {
            int stoneTopExclusive = floorY - 3;
            int stoneBottom = Math.max(minY, stoneTopExclusive - STONE_DEPTH);
            int effectiveDepth = stoneTopExclusive - stoneBottom;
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
        // Asset-reserved cells and ordinary claimable cells share the same
        // grass surface; only ordinary cells receive the dirt/stone substrate.
        data.setRegion(0, floorY, 0, 16, floorY + 1, 16, Material.GRASS_BLOCK);
    }

    /** Road interval east of (cellX, cellZ). */
    private void generateEastRoadChunk(ChunkData data, int floorY, int minY,
                                       int chunkX, int cellX, int cellZ) {
        if (topology.isMergedEastEdge(cellX, cellZ)) {
            // This is an internal road inside one schematic's merged claim.
            // The merged footprint is already final at first generation.
            data.setRegion(0, floorY, 0, 16, floorY + 1, 16, Material.GRASS_BLOCK);
            return;
        }

        // Every non-plot surface block is one solid gray-concrete material.
        data.setRegion(0, floorY, 0, 16, floorY + 1, 16, NON_PLOT_SURFACE);

        Material westWall = wallMaterial(cellX, cellZ);
        Material eastWall = wallMaterial(cellX + 1, cellZ);
        drawVerticalWall(data, floorY, 0, westWall);
        drawVerticalWall(data, floorY, 15, eastWall);
    }

    /** Road interval south of (cellX, cellZ). */
    private void generateSouthRoadChunk(ChunkData data, int floorY, int minY,
                                        int chunkZ, int cellX, int cellZ) {
        if (topology.isMergedSouthEdge(cellX, cellZ)) {
            data.setRegion(0, floorY, 0, 16, floorY + 1, 16, Material.GRASS_BLOCK);
            return;
        }

        // Every non-plot surface block is one solid gray-concrete material.
        data.setRegion(0, floorY, 0, 16, floorY + 1, 16, NON_PLOT_SURFACE);

        Material northWall = wallMaterial(cellX, cellZ);
        Material southWall = wallMaterial(cellX, cellZ + 1);
        drawHorizontalWall(data, floorY, 0, northWall);
        drawHorizontalWall(data, floorY, 15, southWall);
    }

    /** Crossing between two road intervals; these chunks have no wall caps. */
    private void generateRoadIntersection(ChunkData data, int floorY, int minY,
                                          int chunkX, int chunkZ, int cellX, int cellZ) {
        if (topology.isMergedSouthEastCorner(cellX, cellZ)) {
            data.setRegion(0, floorY, 0, 16, floorY + 1, 16, Material.GRASS_BLOCK);
            return;
        }

        data.setRegion(0, floorY, 0, 16, floorY + 1, 16, NON_PLOT_SURFACE);
        drawIntersectionPlotBorders(data, floorY, cellX, cellZ);
    }

    /**
     * When a merged plot reaches an intersection, its outside slab edge must
     * continue across all 16 blocks of that side. Corner-only caps left
     * 14-block holes along the border of 1xN/Nx1 merged schematic plots.
     */
    private void drawIntersectionPlotBorders(ChunkData data, int floorY, int cellX, int cellZ) {
        // Horizontal border segments continue an east-merged plot row.
        if (topology.isMergedEastEdge(cellX, cellZ)) {
            drawHorizontalWall(data, floorY, 0, wallMaterial(cellX, cellZ));
        }
        if (topology.isMergedEastEdge(cellX, cellZ + 1)) {
            drawHorizontalWall(data, floorY, 15, wallMaterial(cellX, cellZ + 1));
        }

        // Vertical border segments continue a south-merged plot column.
        if (topology.isMergedSouthEdge(cellX, cellZ)) {
            drawVerticalWall(data, floorY, 0, wallMaterial(cellX, cellZ));
        }
        if (topology.isMergedSouthEdge(cellX + 1, cellZ)) {
            drawVerticalWall(data, floorY, 15, wallMaterial(cellX + 1, cellZ));
        }

        drawCornerBorder(data, floorY, 0, 0, cellX, cellZ);
        drawCornerBorder(data, floorY, 15, 0, cellX + 1, cellZ);
        drawCornerBorder(data, floorY, 0, 15, cellX, cellZ + 1);
        drawCornerBorder(data, floorY, 15, 15, cellX + 1, cellZ + 1);
    }

    private void drawCornerBorder(ChunkData data, int floorY, int localX, int localZ,
                                  int adjacentCellX, int adjacentCellZ) {
        if (!topology.containsCell(adjacentCellX, adjacentCellZ)) return;
        data.setBlock(localX, floorY + 1, localZ,
                wallMaterial(adjacentCellX, adjacentCellZ));
    }

    private Material wallMaterial(int cellX, int cellZ) {
        return topology.isReservedCell(cellX, cellZ)
                ? Material.RESIN_BRICK_SLAB
                : Material.SANDSTONE_SLAB;
    }

    private static void drawVerticalWall(ChunkData data, int floorY, int localX, Material material) {
        // This road chunk is between two plot chunks along X. The complete
        // wall segment spans all 16 blocks of the adjacent plot chunk along Z.
        data.setRegion(localX, floorY + 1, 0, localX + 1, floorY + 2, 16, material);
    }

    private static void drawHorizontalWall(ChunkData data, int floorY, int localZ, Material material) {
        // This road chunk is between two plot chunks along Z. The complete
        // wall segment spans all 16 blocks of the adjacent plot chunk along X.
        data.setRegion(0, floorY + 1, localZ, 16, floorY + 2, localZ + 1, material);
    }

    /**
     * Compatibility path for the quarantined historical plotworld names.
     * The current PlotWorld never calls this method.
     */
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
        // The R69 PlotWorld must remain a direct ChunkData generator. PlotSquared's
        // PARTIAL-area augmented populator is removed after area registration.
        return List.of();
    }

    @Override
    public BiomeProvider getDefaultBiomeProvider(WorldInfo worldInfo) {
        return BIOMES;
    }

    @Override
    public Location getFixedSpawnLocation(World world, Random random) {
        int buildHeight = Math.min(PluginConfig.getBuildHeight(), world.getMaxHeight() - 2);
        return new Location(world, 8.5, buildHeight + 1.0, 8.5);
    }
}
