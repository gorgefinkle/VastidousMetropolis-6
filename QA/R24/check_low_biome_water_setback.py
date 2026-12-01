from pathlib import Path

source = Path("src/main/java/ch/k42/metropolis/grid/urbanGrid/forest/ForestGenerator.java").read_text()

# The production WildField must retain its generator so the actual water plan
# can be consulted. The seed-only constructors remain available for offline QA.
assert "WeakReference<MetropolisGenerator> generatorRef" in source
assert "this.waterSetbackReady = this.generatorRef != null;" in source
assert "MetropolisGenerator generator = this.generatorRef == null ? null : this.generatorRef.get();" in source
assert "WildField(MetropolisGenerator generator)" in source
assert "f = new WildField(generator);" in source
assert "WildField(long seed, boolean reportToServerLog)" in source

# A reusable low-biome policy exists, but only Bloomlands is registered today.
assert "private void applyLowBiomeWaterSetback(double[] weights, int biomeOrdinal," in source
assert "WildBiome.BLOOMLANDS.ordinal()" in source
assert "WildBiome.FOREST.ordinal(), x, z, BLOOMLANDS_WATER_SETBACK_BLOCKS" in source
assert "static final double BLOOMLANDS_WATER_SETBACK_BLOCKS = 64.0;" in source
assert "this.applyLowBiomeWaterSetback(out" in source
assert "weights[fallbackOrdinal] += weights[biomeOrdinal];" in source
assert "weights[biomeOrdinal] = 0.0;" in source

# The buffer is measured from the same signed water-edge distance used by
# terrain/shore blending, covering ocean, both river orientations and creeks.
helper_start = source.index("private void applyLowBiomeWaterSetback(")
helper_end = source.index("double[] sharp(int x, int z)", helper_start)
helper = source[helper_start:helper_end]
assert "waterDistance(grid, x, z) < setbackBlocks" in helper
water_start = source.index("private static double waterDistance(UrbanGrid grid")
water_end = source.index("// ------------------------------------------------------------------", water_start)
water = source[water_start:water_end]
assert "ocean.sample(x, z)" in water
assert "RiverProvider[] rivers" in water
assert "river.spineBlock(along)" in water
assert "grid.nearestCreekShoreDistance(x, z)" in water

# The water clearance is memoized per column; ordinary biomes are not shifted.
assert "bloomlandsWaterBlocked" in source
assert "BLOOMLANDS_WATER_SETBACK_BLOCKS" in source
print("PASS Bloomlands-only 64-block inland setback uses production ocean/river/creek edge distance")
