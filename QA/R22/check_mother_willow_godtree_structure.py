from pathlib import Path

geo = Path("src/main/java/ch/k42/metropolis/grid/urbanGrid/forest/MotherWillowGeometry.java").read_text()
adapter = Path("src/main/java/ch/k42/metropolis/grid/urbanGrid/forest/MotherWillowBlockState.java").read_text()

assert "private static void drawMainBole(Maker maker,P[] nodes,double wind)" in geo
assert "mainBolePoint(nodes,mid).y<y" in geo
assert "double twist=wind+t*9.0" in geo
assert "Math.cos(5.0*angle+twist)" in geo
assert "trunkRadiusAtFraction(t)" in geo
assert "NOMINAL_VERTICAL_ENVELOPE = 275.0" in geo
assert "int[] boughAttachNodes={2,9};" in geo
assert "double[] boughAzimuths={1.02,4.05};" in geo
assert "int[] leaderAttach={5,11,16};" in geo
assert "void leaderStem(P start,double azimuth,double height,double lean,double radius,long salt)" in geo
assert "trunkPath(leaderPath,leaderRadii,salt);" in geo
assert "m.leaderStem(start,a,height,lean,radius,hash(sh,8));" in geo
assert "stats.primaryBoughs++;" in geo
branch_start = geo.index("void branch(P origin")
branch_end = geo.index("void flush()", branch_start)
branch = geo[branch_start:branch_end]
assert "double y=origin.y+riseFraction*length*(1.65*t-.65*t*t)" in branch
assert "void leafSegment(P a,P b)" in geo
leaf_start = geo.index("void leafSegment(P a,P b)")
leaf_end = geo.index("void foliage(P from", leaf_start)
leaf_segment = geo[leaf_start:leaf_end]
assert "putThinLeaf" in leaf_segment
assert "void putThinLeaf(int x,int y,int z)" in geo
assert '"minecraft:yellow_poplar_leaves[persistent=true]"' in geo
assert "branchSegment(prev,cur" not in leaf_segment
assert "leafSegment(prev,cur)" in geo
bulb_start = geo.index("void bulb(P c,double r,boolean wood,long salt,String axis,boolean root)")
bulb_end = geo.index("void segment(P a,P b", bulb_start)
assert "rand(" not in geo[bulb_start:bulb_end]
assert "if(!wood&&rand(" not in geo
assert "MAX_HORIZONTAL_REACH_BLOCKS = 416" in geo
assert 'state.startsWith("minecraft:poplar_log[")' in adapter
assert 'state.startsWith("minecraft:yellow_poplar_leaves")' in adapter
print("PASS R22 swept bole, co-dominant leaders, rising wood scaffold, leaf-only pendants, no voxel dither")
