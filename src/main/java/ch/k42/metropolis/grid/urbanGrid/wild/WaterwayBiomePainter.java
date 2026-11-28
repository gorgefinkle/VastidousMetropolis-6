package ch.k42.metropolis.grid.urbanGrid.wild;

import ch.k42.metropolis.grid.urbanGrid.layout.WaterField;
import ch.k42.metropolis.grid.urbanGrid.ocean.OceanDepthTier;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Biome;

/**
 * Writes the vanilla biome identity for water columns from the same
 * world-coordinate hydrology sample that owns their geometry.
 *
 * WildBiome remains the land-habitat distribution (its ordinal is persisted
 * in generation/configuration data). Water is deliberately represented by
 * Bukkit's native aquatic biomes rather than appended to that ordinal enum.
 * This painter is called by the owning water parcel immediately after its
 * water column has been carved; it never infers ownership from nearby land
 * or repaints a completed chunk.
 */
public final class WaterwayBiomePainter {
    private WaterwayBiomePainter() { }

    /**
     * Paint one already-carved open-water column. Returns true only when the
     * canonical hydrology owner says this is water and the water block is
     * actually present at the sampled surface (or its one-block rounding
     * neighbour).
     */
    public static boolean paintOpenWaterColumn(World world, WaterField water, int x, int z) {
        if (world == null || water == null) return false;
        return paintOpenWaterColumn(world, water.hydrologySampleAt(x, z));
    }

    /** Reuse a sample already obtained by the owning parcel's carving loop. */
    public static boolean paintOpenWaterColumn(World world, HydrologySample sample) {
        if (world == null || sample == null || !sample.hasWaterSurface()) return false;

        int surfaceY = sample.waterY();
        if (surfaceY < world.getMinHeight() || surfaceY >= world.getMaxHeight()) return false;

        boolean waterPresent = false;
        for (int dy = -1; dy <= 1; dy++) {
            int y = surfaceY + dy;
            if (y >= world.getMinHeight() && y < world.getMaxHeight()
                    && world.getBlockAt(sample.blockX(), y, sample.blockZ()).getType() == Material.WATER) {
                waterPresent = true;
                break;
            }
        }
        if (!waterPresent) return false;

        Biome biome;
        switch (sample.feature()) {
            case OCEAN:
                biome = OceanDepthTier.getTier(sample.depth()) == OceanDepthTier.DEEP
                        ? BiomeNames.deepOcean() : BiomeNames.ocean();
                break;
            case RIVER:
            case CREEK:
            case LAKE:
            case STREAM:
                biome = Biome.RIVER;
                break;
            default:
                return false;
        }

        try {
            world.setBiome(sample.blockX(), sample.blockZ(), biome);
            return true;
        } catch (Throwable ignored) {
            // Biome tinting/identity must never prevent the water terrain
            // itself from completing on a server with a restricted registry.
            return false;
        }
    }
}
