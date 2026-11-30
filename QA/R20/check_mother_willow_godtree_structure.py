from pathlib import Path

geo = Path("src/main/java/ch/k42/metropolis/grid/urbanGrid/forest/MotherWillowGeometry.java").read_text()

# A substantial old-growth bole feeds five major GodTree reference boughs.
assert "return 20.5 * Math.pow(1.0 - 0.82 * t, 0.82);" in geo
assert "20.5*Math.pow(1-.82*(t-1.0/19),.82)" in geo
assert "int[] boughAttachNodes={3,6,9,12,14};" in geo
assert "boughRootRadius(attach,.44+rand(hash(bh,6))*.05)" in geo
assert "Math.min(rootRadius,parentRadius*.50)" in geo

# The woody structure has successively heavier forks, then fine terminal twigs.
assert "if(order==2)" in geo and "if(order>=3)" in geo
assert "stats.primaryForks++" in geo and "stats.secondaryForks++" in geo
assert "stats.terminalForks++" in geo and "stats.terminalBranchlets+=branchlets" in geo
assert "double sag=order==0?.16" in geo
assert ":order==1?.36" in geo and ":order==2?.62" in geo and ":.90+rand(hash(tag,26))*.18" in geo

# Several long, drooping foliage curtains attach to continuous pendant twigs.
fol_start = geo.index("void foliage(P from,long salt,double maturity)")
fol_end = geo.index("A sparse, long-lived woody scaffold", fol_start)
fol = geo[fol_start:fol_end]
assert "curtains=2+(int)(rand(hash(salt,1))*2)" in fol
assert "double drop=50.0+rand(hash(sh,5))*34.0*maturity" in fol
assert "branchSegment(prev,cur" in fol
assert "bulb(cur,radius,false" in fol
assert "branchSegment(cur,mid" in fol and "branchSegment(mid,pendant" in fol
assert "bulb(prev,1.35+" in fol

# Each distal branchlet gets only a middle and terminal pendant, not a wall of overlap.
branch_start = geo.index("void branch(P origin")
terminal_start = geo.index("if(order>=3){", branch_start)
terminal_end = geo.index("if(order==2){", terminal_start)
terminal = geo[terminal_start:terminal_end]
assert "foliage(mid," in terminal and "foliage(pts[steps]" in terminal
assert terminal.count("foliage(") == 2

# Every leaf cluster is written as a complete volume; random size is fine,
# random deletion of individual leaf voxels is not.
bulb_start = geo.index("void bulb(P c,double r,boolean wood,long salt,String axis,boolean root)")
bulb_end = geo.index("void segment(P a,P b", bulb_start)
assert "rand(" not in geo[bulb_start:bulb_end]
assert "if(!wood&&rand(" not in geo

print("PASS R20 GodTree trunk, five major boughs, hierarchical forks, weeping canopy, and no voxel dither")
