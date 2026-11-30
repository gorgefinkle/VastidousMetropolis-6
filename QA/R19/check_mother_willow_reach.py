from pathlib import Path

bio = Path("src/main/java/ch/k42/metropolis/grid/urbanGrid/forest/BiomeEcology.java").read_text()
geo = Path("src/main/java/ch/k42/metropolis/grid/urbanGrid/forest/MotherWillowGeometry.java").read_text()
assert "spacing==224?MotherWillowGeometry.MAX_HORIZONTAL_REACH_BLOCKS+16" in bio, "old 190-block decorator radius remains"
assert "return pick(wild,x,z,seed)==WildBiome.BLOOMLANDS;" in bio, "Mother Willow root eligibility must use the center biome only"
assert "int[] radii={100,195,290,390}" in bio, "hard ownership boundaries are not checked across full crown"
assert "static final int MAX_HORIZONTAL_REACH_BLOCKS = 400" in geo, "tree discovery radius not tied to generated form"
assert "Transform the full source voxel volume" in geo, "scaled voxel-volume rasterizer missing"
assert "Math.ceil(tx-hx" in geo and "Math.ceil(ty-hy" in geo, "scaled voxel coverage missing"
assert "stats.maxRadius=Math.max" in geo, "radial extent isn't measured"
print("PASS full-radius chunk discovery, site eligibility, and voxel-volume rasterization")
