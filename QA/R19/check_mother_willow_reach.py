from pathlib import Path

bio = Path("src/main/java/ch/k42/metropolis/grid/urbanGrid/forest/BiomeEcology.java").read_text()
geo = Path("src/main/java/ch/k42/metropolis/grid/urbanGrid/forest/MotherWillowGeometry.java").read_text()
layers = Path("src/main/java/ch/k42/metropolis/grid/urbanGrid/wild/WildLayers.java").read_text()

# Candidate eligibility is a root-location check, never a canopy-sized biome ring.
assert "return pick(wild,x,z,seed)==WildBiome.BLOOMLANDS;" in bio
assert "int[] radii={100,195,290,390}" not in bio
assert "decorationCellChance(seed,gx,gz,spacing,3,.28)" not in bio

# All chunk slices discover the same complete generated tree around its province anchor.
assert "spacing==224?MotherWillowGeometry.MAX_HORIZONTAL_REACH_BLOCKS+200" in bio
assert "static final int MAX_HORIZONTAL_REACH_BLOCKS = 400" in geo
assert "int[] bloomlandsProvinceCenter(int worldX, int worldZ)" in layers
assert "this.regionLabel(cellX, cellZ)" in layers
assert "this.rareRegionLabel(cellX, cellZ)" in layers
assert "(groupX * 2.0 + 1.0) * this.rareCellBlocks" in layers
assert "willowDrawn.add(provinceKey)" in bio
assert "motherWillowSite(wild,site,center[0],center[1]" in bio

# Voxel scaling fills transformed block volumes; no random per-voxel leaf dropout.
assert "Transform the full source voxel volume" in geo
assert "Math.ceil(tx-hx" in geo and "Math.ceil(ty-hy" in geo
bulb_start = geo.index("void bulb(P c,double r,boolean wood,long salt,String axis,boolean root)")
bulb_end = geo.index("void segment(P a,P b", bulb_start)
bulb = geo[bulb_start:bulb_end]
assert "rand(" not in bulb, "leaf/wood voxels inside a cluster must not be randomly dropped"
assert "put(x,y,z,wood,axis,root)" in bulb
assert "if(!wood&&rand(" not in geo

# Five major boughs remain part of the connected scaffold.
assert "int[] boughAttachNodes={3,6,9,12,14}" in geo
print("PASS R20 province anchor, per-province election, full-volume voxel rasterization, and no dither")
