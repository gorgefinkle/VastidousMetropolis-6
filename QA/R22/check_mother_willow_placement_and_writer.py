from pathlib import Path

bio = Path("src/main/java/ch/k42/metropolis/grid/urbanGrid/forest/BiomeEcology.java").read_text()
forest = Path("src/main/java/ch/k42/metropolis/grid/urbanGrid/forest/ForestGenerator.java").read_text()
geo = Path("src/main/java/ch/k42/metropolis/grid/urbanGrid/forest/MotherWillowGeometry.java").read_text()
layers = Path("src/main/java/ch/k42/metropolis/grid/urbanGrid/wild/WildLayers.java").read_text()

assert "return pick(wild,x,z,seed)==WildBiome.BLOOMLANDS;" in bio
assert "int[] radii={100,195,290,390}" not in bio
assert "decorationCellChance(seed,gx,gz,spacing,3,.28)" not in bio
assert "spacing==224?MotherWillowGeometry.MAX_HORIZONTAL_REACH_BLOCKS+200" in bio
assert "static final int MAX_HORIZONTAL_REACH_BLOCKS = 416" in geo
assert "int[] bloomlandsProvinceCenter(int worldX, int worldZ)" in layers
assert "willowDrawn.add(provinceKey)" in bio
assert "motherWillowSite(generator,willowTerrain,wild,center[0],center[1]" in bio
assert "ForestGenerator.willowTerrainSite(generator)" in bio
assert "static TreeSite willowTerrainSite(MetropolisGenerator generator)" in forest
assert "grid.getMorphomosRegionAt(cx, cz)" in forest
assert "this.grid.isWorldPlannedCreekForestAt(cx, cz)" in forest
assert "ForestGenerator.willowRootSite(generator,x,z)" in bio
assert "rootSite.allows(x,z)" in bio
assert "root.terrainSite()" in bio
assert "willow(chunk,site,root.terrainSite(),root.x(),root.z(),seed)" in bio
assert "static TreeSite willowRootSite(MetropolisGenerator generator, int x, int z)" in forest
assert "wildBiomeOwner(generator, x >> 4, z >> 4)" in forest
assert "ForestGenerator.TreeSite terrainSite" in bio
assert "groundAt(int x,int z){return terrainSite.groundAt(x,z);}" in bio
assert "default boolean allowsWillowBlock(int x, int z) { return allows(x, z); }" in forest
assert "public boolean allowsWillowBlock(int x, int z)" in forest
assert "layoutKind == WorldLayout.LANE" in forest
assert "layoutKind == WorldLayout.STREET" in forest
assert "layoutKind == WorldLayout.BLOCK && blockContext != ContextType.FOREST" in forest
assert "layout.contextAt(cx, cz)" in forest
assert "this.grid.isPortConstructionCell(cx, cz)" in forest
assert "this.grid.isPortGradedCell(cx, cz)" in forest
assert "this.grid.isPlanStreet(cx, cz)" in forest
assert "water.kindAt(cx, cz)" in forest
assert "water.zoneKind(cx, cz)" in forest
assert "owner.getContext() == ContextType.FOREST" in forest
willow_start = bio.index("private static void willow(Chunk")
willow_end = bio.index("/** Varied limestone/tuff boulders", willow_start)
willow = bio[willow_start:willow_end]
assert "writerSite.allowsWillowBlock(x,z)" in willow
assert "willowRoot(c,writerSite,terrainSite,x,y,z,axis)" in willow
assert "willowLog(c,writerSite,x,y,z,axis)" in willow
assert "willowPut(c,writerSite,x,y,z,Material.OAK_LEAVES)" in willow
assert "!site.allows(x,z)" not in willow
for method in ("willowPut", "willowLog", "willowRoot"):
    start = bio.index("private static void " + method + "(")
    following = bio.find("private static void ", start + 20)
    body = bio[start:following if following >= 0 else len(bio)]
    assert "site.allowsWillowBlock(x,z)" in body or "writerSite.allowsWillowBlock(x,z)" in body, method
assert "public boolean allows(int x, int z)" in forest
assert "return this.sameKind(x >> 4, z >> 4);" in forest
print("PASS deterministic Bloomlands province placement and Willow-only soft-seam writer protections")
