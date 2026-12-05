package ch.k42.metropolis.commands;

import ch.k42.metropolis.generator.populators.BedrockFloorPopulator;
import ch.k42.metropolis.generator.populators.CavePopulator;
import ch.k42.metropolis.generator.populators.OrePopulator;
import ch.k42.metropolis.plugin.MetropolisPlugin;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Biome;
import org.bukkit.generator.BiomeProvider;
import org.bukkit.generator.BlockPopulator;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.generator.WorldInfo;

/**
 * Flat municipal work-ground for the schematic catalogue.
 *
 * Unused plot pads start as GREEN_CONCRETE with three layers of DIRT below them.
 * Their plot centres are marked by white-concrete cross-stripes; the plotworld
 * build queue paints every unclaimed street/separator column with STONE_BRICKS.
 *
 * Underground caves, ore veins and bedrock use Metropolis's normal populators.
 * Plot borders are not part of the generator: the catalogue placement queue
 * stamps their lower resin-brick slabs one block above the floor.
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

    private final MetropolisPlugin plugin;

    public PlotworldChunkGenerator() {
        this(null);
    }

    public PlotworldChunkGenerator(MetropolisPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean shouldGenerateNoise(WorldInfo worldInfo, Random random, int chunkX, int chunkZ) {
        // The workspace uses Metropolis's controlled stone/soil strata, not
        // vanilla hills, aquifers or cave decoration.
        return false;
    }

    @Override
    public boolean shouldGenerateDecorations(WorldInfo worldInfo, Random random, int chunkX, int chunkZ) {
        return false;
    }

    @Override
    public void generateNoise(WorldInfo worldInfo, Random random, int chunkX, int chunkZ, ChunkData data) {
        int buildHeight = Math.min(ch.k42.metropolis.plugin.PluginConfig.getBuildHeight(),
                data.getMaxHeight() - 2);
        int minHeight = data.getMinHeight();
        boolean vanillaUnderworld = ch.k42.metropolis.plugin.PluginConfig.isVanillaUnderworld()
                && worldInfo.getEnvironment() == World.Environment.NORMAL
                && minHeight < 0;
        int bedrockFloor = vanillaUnderworld ? minHeight : Math.max(minHeight, 0);

        // Match the ordinary Metropolis substrate: open void below Y=0 when
        // underworld mode is disabled; otherwise use deepslate below the
        // transition and ordinary stone above it.
        int firstStone = bedrockFloor + 5;
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                data.setBlock(x, bedrockFloor, z, Material.BEDROCK);
                for (int layer = 1; layer <= 4 && bedrockFloor + layer < buildHeight - 4; layer++) {
                    if (random.nextDouble() < (5 - layer) / 5.0) {
                        data.setBlock(x, bedrockFloor + layer, z, Material.BEDROCK);
                    }
                }

                for (int y = firstStone; y < buildHeight - 3; y++) {
                    Material substrate = vanillaUnderworld && y < 0 ? Material.DEEPSLATE : Material.STONE;
                    if (vanillaUnderworld && y >= 0 && y < 8
                            && random.nextDouble() < (8 - y) / 8.0) {
                        substrate = Material.DEEPSLATE;
                    }
                    data.setBlock(x, y, z, substrate);
                }

                for (int y = buildHeight - 3; y < buildHeight; y++) {
                    data.setBlock(x, y, z, Material.DIRT);
                }
                // Green concrete is the default floor for future-build plots.
                // The reserved-plot queue overlays a one-block white centre cross.
                // The bounded filler queue replaces every street/separator column.
                data.setBlock(x, buildHeight, z, Material.GREEN_CONCRETE);
            }
        }
    }

    @Override
    public List<BlockPopulator> getDefaultPopulators(World world) {
        if (plugin == null) return List.of();
        List<BlockPopulator> populators = new ArrayList<>();
        // These are the same underground population passes registered by
        // MetropolisGenerator. The city/parcel populator is intentionally not
        // included, so this world never gets roads, buildings or wilderness.
        populators.add(new CavePopulator(world.getSeed()));
        populators.add(new OrePopulator(world, plugin.getPopulatorConfig().getOres()));
        populators.add(new BedrockFloorPopulator(
                ch.k42.metropolis.plugin.PluginConfig.isVanillaUnderworld()
                        && world.getEnvironment() == World.Environment.NORMAL
                        && world.getMinHeight() < 0));
        return populators;
    }

    @Override
    public BiomeProvider getDefaultBiomeProvider(WorldInfo worldInfo) {
        return BIOMES;
    }

    @Override
    public Location getFixedSpawnLocation(World world, Random random) {
        int buildHeight = Math.min(ch.k42.metropolis.plugin.PluginConfig.getBuildHeight(),
                world.getMaxHeight() - 2);
        return new Location(world, 8.5, buildHeight + 1.0, 8.5);
    }
}
