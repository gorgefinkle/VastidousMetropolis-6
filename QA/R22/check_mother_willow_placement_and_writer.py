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
assert "willow(chunk,root.terrainSite(),root.x(),root.z(),seed)" in bio
assert "static TreeSite willowRootSite(MetropolisGenerator generator, int x, int z)" in forest
assert "wildBiomeOwner(generator, x >> 4, z >> 4)" in forest
assert "ForestGenerator.TreeSite terrainSite" in bio
assert "groundAt(int x,int z){return terrainSite.groundAt(x,z);}" in bio
# Root election retains the one-time site safety check. Once selected,
# Mother Willow is painted without a second per-block layout/parcel veto.
assert "rootSite.allows(x,z)" in bio
assert "allowsWillowBlock" not in forest
assert "allowsWillowBlock" not in bio
willow_start = bio.index("private static void willow(Chunk")
willow_end = bio.index("/** Varied limestone/tuff boulders", willow_start)
willow = bio[willow_start:willow_end]
assert "willowRoot(c,terrainSite,x,y,z,axis)" in willow
assert "willowLog(c,x,y,z,axis)" in willow
assert "willowPut(c,x,y,z,Material.OAK_LEAVES)" in willow
assert "site.allows(" not in willow
assert "public boolean allows(int x,int z){return true;}" in willow
for method in ("willowPut", "willowLog", "willowRoot"):
    start = bio.index("private static void " + method + "(")
    following = bio.find("private static void ", start + 20)
    body = bio[start:following if following >= 0 else len(bio)]
    assert "allows(" not in body and "allowsWillowBlock" not in body, method
    assert "inChunk(c,x,z)" in body and "validVegetationY" in body, method
assert "if (!replaceable(b.getType())) return;" in bio
assert "if (!replaceable(b.getType()) && b.getType() != Material.OAK_LEAVES" in bio
assert "existing!=Material.STONE" in bio and "existing!=Material.GRASS_BLOCK" in bio
assert "static TreeSite willowRootSite(MetropolisGenerator generator, int x, int z)" in forest
print("PASS root-only site eligibility; no per-block Willow ownership veto; natural replacement guards retained")
