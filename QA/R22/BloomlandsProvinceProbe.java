package ch.k42.metropolis.grid.urbanGrid.wild;

import java.util.HashSet;
import java.util.Set;

/** Confirms every sampled production Bloomlands core resolves to one stable province anchor. */
public final class BloomlandsProvinceProbe {
    public static void main(String[] args) {
        long seed = -1482741523194359869L;
        double[] shares = new double[WildBiome.ALL.length];
        shares[WildBiome.FOREST.ordinal()] = 0.94;
        shares[WildBiome.BLOOMLANDS.ordinal()] = 0.06;
        WildLayers field = new WildLayers(seed, 16.0, shares, new int[0][], 5, 2, 100);

        Set<Long> provinces = new HashSet<>();
        long bloomSamples = 0L;
        for (int x = -8192; x <= 8192; x += 64) {
            for (int z = -8192; z <= 8192; z += 64) {
                if (field.label(x, z) != WildBiome.BLOOMLANDS.ordinal()) continue;
                bloomSamples++;
                int[] anchor = field.bloomlandsProvinceCenter(x, z);
                if (anchor == null || anchor.length != 2) {
                    throw new AssertionError("Bloomlands sample has no canonical province anchor at " + x + "," + z);
                }
                if (field.label(anchor[0], anchor[1]) != WildBiome.BLOOMLANDS.ordinal()) {
                    throw new AssertionError("province anchor is outside Bloomlands at " + anchor[0] + "," + anchor[1]);
                }
                long key = ((long) anchor[0] << 32) ^ (anchor[1] & 0xffffffffL);
                provinces.add(key);
                int[] repeated = field.bloomlandsProvinceCenter(anchor[0], anchor[1]);
                if (repeated == null || repeated[0] != anchor[0] || repeated[1] != anchor[1]) {
                    throw new AssertionError("province anchor is not idempotent");
                }
            }
        }
        if (bloomSamples == 0 || provinces.isEmpty()) {
            throw new AssertionError("test field produced no Bloomlands provinces");
        }
        System.out.println("PASS provinceAnchors=" + provinces.size()
                + " bloomlandsSamples=" + bloomSamples
                + " rareCellBlocks=" + field.rareCellBlocks()
                + " provinceBlocks=" + field.rareProvinceBlocks());
    }
}
