from pathlib import Path

geo = Path("src/main/java/ch/k42/metropolis/grid/urbanGrid/forest/MotherWillowGeometry.java").read_text()
adapter = Path("src/main/java/ch/k42/metropolis/grid/urbanGrid/forest/MotherWillowBlockState.java").read_text()

# The redesign must be canopy-first: a modest, rapidly tapering bole,
# seven radial crown arms, narrow upper leaders, and many dense leaf sprays.
assert "private static void drawMainBole(Maker maker,P[] nodes,double wind)" in geo
assert "double core=12.8*Math.pow(1.0-t,1.24)+1.35;" in geo
assert "NOMINAL_VERTICAL_ENVELOPE = 275.0" in geo
assert "int[] crownAttachNodes={4,6,8,10,12,14,16};" in geo
assert "double[] crownLengths={112,106,101,96,91,86,80};" in geo
assert "int[] leaderAttach={4,9,14};" in geo
assert "double[] leaderHeights={176,130,86};" in geo
assert "void leaderStem(P start,double azimuth,double height,double lean,double radius,long salt)" in geo
assert "trunkPath(leaderPath,leaderRadii,salt);" in geo

# Branches must sweep outward in elevated shallow arcs, not rise as giant
# wooden forks. Dense canopy growth is generated at multiple branch orders.
branch_start = geo.index("void branch(P origin")
branch_end = geo.index("void flush()", branch_start)
branch = geo[branch_start:branch_end]
assert "riseFraction=.52+rand(hash(tag,23))*.13" in branch
assert "riseFraction=.42+rand(hash(tag,24))*.12" in branch
assert "double radialOffset=Math.hypot(origin.x-centerX,origin.z-centerZ);" in branch
assert "double domeDrop=Math.min(30.0,radialOffset*.16);" in branch
assert "foliage(pts[Math.max(1,(int)(steps*.48))]" in branch
assert "foliage(pts[Math.max(1,(int)(steps*.58))]" in branch
foliage_start = geo.index("void foliage(P from")
foliage_end = geo.index("void branch(P origin", foliage_start)
foliage = geo[foliage_start:foliage_end]
assert "int strands=1+(int)(rand(hash(salt,1))*2);" in foliage
assert "double drop=78.0+rand(hash(sh,4))*62.0*maturity;" in foliage
assert "int nextCluster=3+(int)(rand(hash(sh,8))*5);" in foliage
assert "nextCluster=k+3+(int)(rand(hash(sh,k+202))*5);" in foliage
assert "void leafSegment(P a,P b)" in geo
assert "putThinLeaf" in geo
assert "double lobe=1.0+.075*Math.sin(angle*3.0+phase)" in geo
assert "if(nx*nx+nz*nz+ny*ny<=1.0) put(x,y,z,false,\"y\",false);" in geo
assert '"minecraft:yellow_poplar_leaves[persistent=true]"' in geo
assert "branchSegment(prev,cur" not in geo[geo.index("void leafSegment(P a,P b)"):geo.index("void foliage(P from")]
assert "leafSegment(prev,cur)" in foliage
assert "rand(" not in geo[geo.index("void bulb(P c,double r,boolean wood,long salt,String axis,boolean root)"):geo.index("void segment(P a,P b")]
assert "m.foliage(nodes[19],hash(s,0x41504943414CL),.58);" in geo
assert "MAX_HORIZONTAL_REACH_BLOCKS = 416" in geo
assert 'state.startsWith("minecraft:poplar_log[")' in adapter
assert 'state.startsWith("minecraft:yellow_poplar_leaves")' in adapter
print("PASS R29 organic willow geometry: radial height budget, terminal foliage, irregular ellipsoid clusters, varied 3-7 step sprays, persistent leaves, no voxel dither")
