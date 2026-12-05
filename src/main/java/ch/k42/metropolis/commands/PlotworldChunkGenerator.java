package ch.k42.metropolis.commands;

import ch.k42.metropolis.plugin.MetropolisPlugin;
import ch.k42.metropolis.plugin.PluginConfig;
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
 * Base terrain provider for the Metropolis schematic world.
 *
 * This generator deliberately does NOT draw plots, roads, plot floors or
 * borders. PlotSquared's PARTIAL area generator owns those surfaces and
 * augments every chunk in its finite region after this base terrain is made.
 * This provider only supplies the underlying substrate and safe spawn.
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

    public PlotworldChunkGenerator() {
    }

    public PlotworldChunkGenerator(MetropolisPlugin plugin) {
        // Constructor signature is used by PlotSquared's Bukkit generator
        // discovery; all plot surfaces are supplied by PlotSquared itself.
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
                // PlotSquared replaces this neutral substrate surface within
                // its finite PARTIAL area with grass plots and stone-brick roads.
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
