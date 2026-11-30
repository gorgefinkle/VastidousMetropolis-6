from pathlib import Path

bio = Path("src/main/java/ch/k42/metropolis/grid/urbanGrid/forest/BiomeEcology.java").read_text()
geo = Path("src/main/java/ch/k42/metropolis/grid/urbanGrid/forest/MotherWillowGeometry.java").read_text()

# Candidate eligibility is a root-location check, not a 780-block biome-footprint test.
assert "return pick(wild,x,z,seed)==WildBiome.BLOOMLANDS;" in bio
candidate = bio[bio.index("static boolean hasMotherWillowFootprint(Object wild,int x,int z,long seed)"):
                bio.index("private static boolean inChunk", bio.index("static boolean hasMotherWillowFootprint(Object wild,int x,int z,long seed)"))]
assert "int[] radii" not in candidate
assert "decorationCellChance(seed,gx,gz,spacing,3,.28)" not in bio
assert "spacing==224?MotherWillowGeometry.MAX_HORIZONTAL_REACH_BLOCKS+16" in bio
assert "static final int MAX_HORIZONTAL_REACH_BLOCKS = 400" in geo

# Voxel scaling must fill transformed block volumes; no random per-voxel leaf dropout.
assert "Transform the full source voxel volume" in geo
assert "Math.ceil(tx-hx" in geo and "Math.ceil(ty-hy" in geo
bulb_start = geo.index("void bulb(P c,double r,boolean wood,long salt,String axis,boolean root)")
bulb_end = geo.index("void segment(P a,P b", bulb_start)
bulb = geo[bulb_start:bulb_end]
assert "rand(" not in bulb, "leaf/wood voxels inside a cluster must not be randomly dropped"
assert "put(x,y,z,wood,axis,root)" in bulb
assert "if(!wood&&rand(" not in geo

# The complete GodTree scaffold and canopy must remain discoverable across chunk slices.
assert "stats.maxRadius=Math.max" in geo
assert "int[] boughAttachNodes={3,6,9,12,14}" in geo
print("PASS R20 root-only Bloomlands eligibility, full-volume voxel rasterization, and no dither")
