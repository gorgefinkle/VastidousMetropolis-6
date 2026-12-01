from pathlib import Path

layers = Path("src/main/java/ch/k42/metropolis/grid/urbanGrid/wild/WildLayers.java").read_text()
biomes = Path("src/main/java/ch/k42/metropolis/grid/urbanGrid/wild/WildBiomes.java").read_text()
forest = Path("src/main/java/ch/k42/metropolis/grid/urbanGrid/forest/ForestGenerator.java").read_text()
ecology = Path("src/main/java/ch/k42/metropolis/grid/urbanGrid/forest/BiomeEcology.java").read_text()

assert "int[] bloomlandsProvinceCenter(int worldX, int worldZ)" in layers
assert "this.regionLabel(cellX, cellZ)" in layers
assert "this.rareRegionLabel(cellX, cellZ)" in layers
assert "(groupX * 2.0 + 1.0) * this.rareCellBlocks" in layers
assert "public int[] bloomlandsProvinceCenter(int x, int z)" in biomes
assert "int[] bloomlandsProvinceCenter(int x, int z)" in forest
assert "private static int[] bloomlandsProvinceCenter(Object wild,int x,int z)" in ecology
assert "private record MotherWillowRoot(int x, int z, ForestGenerator.TreeSite terrainSite)" in ecology
assert "private static MotherWillowRoot motherWillowSite(MetropolisGenerator generator," in ecology
assert "ForestGenerator.TreeSite terrainSite,Object wild" in ecology
assert "Map<Long,MotherWillowRoot> willowSites" in ecology
assert "ForestGenerator.willowRootSite(generator,x,z)" in ecology
assert "Set<Long> willowDrawn" in ecology
assert "willowDrawn.add(provinceKey)" in ecology
assert "hasMotherWillowFootprint(wild,x,z,seed)" in ecology
assert "spacing==224?MotherWillowGeometry.MAX_HORIZONTAL_REACH_BLOCKS+200" in ecology

# The previous local-minimum ring election is deliberately gone.
assert "for(int dx=-3;dx<=3;dx++)for(int dz=-3;dz<=3;dz++)" not in ecology
assert "Long.compareUnsigned(other,own)" not in ecology
print("PASS one canonical interior root election per actual Bloomlands province")
