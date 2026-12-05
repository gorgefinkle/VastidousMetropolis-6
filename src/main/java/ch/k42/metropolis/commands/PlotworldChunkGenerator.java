package ch.k42.metropolis.commands;

import ch.k42.metropolis.plugin.MetropolisPlugin;
import ch.k42.metropolis.plugin.PluginConfig;
import java.io.File;
import java.util.List;
import java.util.Random;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Biome;
import org.bukkit.generator.BiomeProvider;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.generator.WorldInfo;

/**
 * Base terrain provider for the Metropolis PlotSquared schematic workspace.
 *
 * PlotSquared owns plot floors, roads and perimeter wrappers. Metropolis
 * supplies the full 3D substrate only below ordinary, unreserved plot cells.
 * Roads and cells reserved/merged for schematic assets intentionally receive
 * no substrate; their visible surfaces and structures are supplied by
 * PlotSquared and the schematic pastes respectively.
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

    private final PlotworldTerrainMask terrainMask;
    private final boolean invalidTerrainMask;

    public PlotworldChunkGenerator() {
        this.terrainMask = null;
        this.invalidTerrainMask = false;
    }

    public PlotworldChunkGenerator(MetropolisPlugin plugin) {
        this(plugin, true);
    }

    /**
     * Legacy R52/R55 worlds keep their original full-substrate behavior. They
     * must never use an R58/R59 mask, because that mask describes a different
     * finite grid and different asset reservations.
     */
    public PlotworldChunkGenerator(MetropolisPlugin plugin, boolean selectiveSubstrate) {
        if (!selectiveSubstrate) {
            this.terrainMask = null;
            this.invalidTerrainMask = false;
            return;
        }

        PlotworldTerrainMask loaded = null;
        boolean invalid = false;
        File maskFile = new File(plugin.getDataFolder(), PlotworldTerrainMask.FILE_NAME);
        try {
            loaded = PlotworldTerrainMask.load(maskFile);
            if (loaded == null) {
                // Compatibility for an older PlotWorld created before R58.
                plugin.getLogger().warning("PlotWorld terrain mask is absent; using legacy full-substrate generation. "
                        + "A new R59 plotworld build writes the selective mask before world creation.");
            } else {
                plugin.getLogger().info("Loaded PlotWorld terrain mask for "
                        + loaded.widthPlots() + "x" + loaded.depthPlots()
                        + " base plots; only ordinary unreserved plots receive substrate.");
            }
        } catch (Exception failure) {
            invalid = true;
            plugin.getLogger().severe("PlotWorld terrain mask is unreadable; refusing to generate substrate "
                    + "until the mask is repaired: " + failure.getMessage());
        }
        this.terrainMask = loaded;
        this.invalidTerrainMask = invalid;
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
        if (invalidTerrainMask) return;
        if (terrainMask != null && !terrainMask.isOrdinaryPlotChunk(chunkX, chunkZ)) {
            return;
        }

        int buildHeight = Math.min(PluginConfig.getBuildHeight(), data.getMaxHeight() - 2);
        int minHeight = data.getMinHeight();
        boolean vanillaUnderworld = PluginConfig.isVanillaUnderworld()
                && worldInfo.getEnvironment() == World.Environment.NORMAL
                && minHeight < 0;
        int bedrockFloor = vanillaUnderworld ? minHeight : Math.max(minHeight, 0);

        // The persisted R58 mask is chunk-aligned with PlotSquared's 16-block
        // plot / 16-block road pattern. Therefore a selected chunk is entirely
        // ordinary plot interior: all 256 columns need the same real substrate.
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
                // PlotSquared paints the ordinary plot's configured green
                // floor after this base terrain stage.
                data.setBlock(x, buildHeight, z, Material.STONE_BRICKS);
            }
        }
    }

    @Override
    public List<org.bukkit.generator.BlockPopulator> getDefaultPopulators(World world) {
        // PlotSquared injects its own augmented plot generator here when it
        // registers the finite PARTIAL area. Metro must not repaint it.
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