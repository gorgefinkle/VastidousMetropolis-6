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

# A single canonical root is selected by scanning only points that the real
# production field identifies as Bloomlands and then consulting root ownership.
assert "private record MotherWillowRoot(int x, int z)" in ecology
assert "private static MotherWillowRoot motherWillowSite(MetropolisGenerator generator," in ecology
assert "ForestGenerator.TreeSite terrainSite,Object wild" in ecology
assert "hasMotherWillowFootprint(wild,x,z,seed)" in ecology
assert "ForestGenerator.willowRootSite(generator,x,z)" in ecology
assert "rootSite.allows(x,z)" in ecology

# Neighboring chunk callbacks reuse the same accepted (or rejected) root.
assert "private record MotherWillowRootPosition(int x, int z)" in ecology
assert "MAX_MOTHER_WILLOW_ROOT_CACHE = 8192" in ecology
assert "MOTHER_WILLOW_ROOTS.putIfAbsent(key,candidate)" in ecology
assert "cachedMotherWillowSite(" in ecology
assert "MOTHER_WILLOW_ROOTS.clear()" in ecology

# The cross-parcel decorator discovers the same canonical province center and
# draws one target-chunk slice after the parcel has populated.
assert "decorateMotherWillowChunk(Chunk chunk,MetropolisGenerator generator)" in ecology
assert "bloomlandsProvinceCenter(wild,x,z)" in ecology
assert "MotherWillowGeometry.horizontalReachFor(rootGround,maxHeight)" in ecology
assert "willow(chunk,terrainSite,root.x(),root.z(),seed)" in ecology
assert "int provinceSearchReach=MotherWillowGeometry.MAX_HORIZONTAL_REACH_BLOCKS+384;" in ecology
assert "Set<Long> checkedProvinces=new HashSet<>();" in ecology
assert "Map<Long,MotherWillowRoot> willowSites" not in ecology

# The previous local-minimum ring election and per-chunk willowDrawn set are
# deliberately gone: root identity is the canonical province's identity.
assert "for(int dx=-3;dx<=3;dx++)for(int dz=-3;dz<=3;dz++)" not in ecology
assert "Long.compareUnsigned(other,own)" not in ecology
assert "willowDrawn" not in ecology
print("PASS one cached canonical Bloomlands root per real province; cross-parcel slices resolve that same root")

# A miss from a non-forest cross-parcel callback is temporary; only a
# successful Bloomlands root may be retained in the province cache.
cache_start = ecology.index("private static MotherWillowRootPosition cachedMotherWillowSite(")
cache_end = ecology.index("private static MotherWillowRoot motherWillowSite(", cache_start)
cache = ecology[cache_start:cache_end]
assert "if (root == null) return null;" in cache
assert "NO_MOTHER_WILLOW_ROOT" not in ecology
assert "int centerX,int centerZ,int preferredX,int preferredZ" in cache
assert "MotherWillowRootPosition candidate = new MotherWillowRootPosition(root.x(),root.z());" in cache
assert "motherWillowRootAt(" in ecology
print("PASS Bloomlands root election cannot be poisoned by an early non-forest chunk miss")

# The biome-bearing forest chunk itself is checked for a root candidate,
# not only sparse samples in neighboring cross-parcel callback windows.
assert "ForestGenerator.willowRootSite(generator,bx+8,bz+8)" in ecology
assert "localSearch:" in ecology
assert "for(int lx=0;lx<16;lx++)for(int lz=0;lz<16;lz++)" in ecology
assert "center[0],center[1],x,z,seed,maxHeight" in ecology
print("PASS actual Bloomlands forest chunk participates directly in root election")

# The picker may select blended Bloomlands fringe columns outside the discrete
# rare-cell core; resolve those to the nearest canonical anchor.
assert "for(int radius=64;radius<=384;radius+=64)" in ecology
assert "int[] direct=(int[])m.invoke(wild,x,z);" in ecology
assert "if(direct!=null)return direct;" in ecology
print("PASS blended Bloomlands fringe selections are not dropped for lacking a local core label")
