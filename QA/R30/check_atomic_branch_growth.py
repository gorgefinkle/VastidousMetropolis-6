from pathlib import Path

branch = Path("src/main/java/ch/k42/metropolis/grid/urbanGrid/provider/DecayProviderBranch.java").read_text()
normal = Path("src/main/java/ch/k42/metropolis/grid/urbanGrid/provider/DecayProviderNormal.java").read_text()

def method(source, start, end):
    a = source.index(start)
    b = source.index(end, a)
    return source[a:b]

build = method(branch, "private BranchResult buildBranch(GNode a, GNode b, World world, Ctx ctx, boolean smoothHorizontalSag)", "private BranchResult connectBranchPoints")
connect = method(branch, "private BranchResult connectBranchPoints", "private boolean commitBranchGeometry")
commit = method(branch, "private boolean commitBranchGeometry", "private void collectHangingLeaves")
hang = method(branch, "private void collectHangingLeaves", "initialClearance is the seed's OWN")
bounds = method(normal, "boolean withinBounds(GNode point, Ctx ctx)", "void placeLeaf")

assert "if (!this.owner.withinBounds(point, ctx)) {\n                return null;" in build
assert "if (!this.owner.withinBounds(point, ctx)) {\n                return new BranchResult(null, false);" in connect
assert "if (!this.owner.withinBounds(point, ctx)) return false;" in commit
assert commit.index("for (GNode point : pendingPoints)") < commit.index("this.placeTrackedBranchLeaf(block);")
assert commit.index("for (GNode point : pendingHangingLeaves)") < commit.index("this.placeTrackedBranchLeaf(block);")
assert "continue;" not in build[build.index("if (!this.owner.withinBounds(point, ctx))"):]
assert "continue;" not in connect[connect.index("if (!this.owner.withinBounds(point, ctx))"):]
assert "if (!this.owner.withinBounds(n, ctx)) return;" in hang
assert "isPopulatedNeighbourParcel" in bounds
assert "return neighbour != null && neighbour.isPopulated();" in bounds
assert "!Parcel.isStreet(neighbour)" not in bounds
print("PASS branch centreline rejects incomplete paths before commit")
print("PASS interpolated bridge gaps reject the entire candidate")
print("PASS full centreline and staged foliage are preflighted before any placement")
print("PASS populated neighbouring parcels, including streets, are valid cross-boundary space")
print("PASS unpopulated/unknown parcels cannot leave partial branches")
