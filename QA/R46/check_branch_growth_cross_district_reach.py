#!/usr/bin/env python3
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]

def read(path: str) -> str:
    return (ROOT / path).read_text(encoding="utf-8")

normal = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/provider/DecayProviderNormal.java")
branch = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/provider/DecayProviderBranch.java")
bounds = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/provider/BranchGrowthBoundsPolicy.java")
drain = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/provider/BranchGrowthDrain.java")
plugin_yml = read("src/main/resources/plugin.yml")

def must(condition: bool, message: str) -> None:
    if not condition:
        raise AssertionError(message)

expected_version = "0.1.62-R46-Branch-Growth-Cross-District-Reach"
must(f"version: {expected_version}" in plugin_yml, "plugin.yml must identify R46")

must("BranchGrowthBoundsPolicy.calculate(" in normal
     and "PluginConfig.isBranchConstrainToOwnLot()" in normal,
     "the existing branchConstrainToOwnLot setting must actually select the growth envelope")
must("PluginConfig.getBranchMaxChainLength()" in normal
     and "PluginConfig.getBranchMaxHorizontalSpan()" in normal
     and "PluginConfig.getBranchMaxHeight()" in normal
     and "PluginConfig.getBranchSagRatio()" in normal,
     "the unconstrained envelope must be derived from configured chain/hop/sag geometry")
must("ctx.boundsMinX = offsetBound(x1, -horizontalReach)" in normal
     and "ctx.boundsMaxX = offsetBound(x2, horizontalReach)" in normal
     and "ctx.boundsMinY = offsetBound(y1, -verticalReach)" in normal
     and "ctx.boundsMinZ = offsetBound(z1, -horizontalReach)" in normal,
     "branch context bounds must use the computed horizontal and vertical reach")

must("Math.max(MIN_CHAIN_LENGTH" in bounds and "horizontalPerHop * hops" in bounds
     and "verticalDropPerHop * hops" in bounds,
     "the reach policy must account for every configured chain hop")
must("finiteNonNegative(sagRatio)" in bounds
     and "branchHangMaxLength" in bounds and "slimeMaxLength" in bounds
     and "slimeMaxClimbHeight" in bounds,
     "the envelope must contain sag, hanging leaves and attached slime growth")
must("MAX_COORDINATE_REACH" in bounds and "toReach(" in bounds,
     "extreme configuration must remain bounded to legal world coordinates")

build = branch[branch.index("private BranchResult buildBranch(GNode a, GNode b, World world, Ctx ctx, boolean smoothHorizontalSag)"):
               branch.index("private BranchResult connectBranchPoints(")]
connector = branch[branch.index("private BranchResult connectBranchPoints("):
                   branch.index("private void commitBranchGeometry(")]
must("if (!this.owner.withinBounds(point, ctx))" in build
     and "return null;" in build,
     "a branch candidate that exits its valid/readiness envelope must be rejected as a whole")
must("if (!this.owner.withinBounds(point, ctx))" in connector
     and "return new BranchResult(null, false);" in connector,
     "connector interpolation must not skip out-of-envelope points and accept a disconnected endpoint")
must("continue;" not in build[build.index("if (!this.owner.withinBounds(point, ctx))"):],
     "buildBranch must not silently jump over a forbidden point")
must("continue;" not in connector[connector.index("if (!this.owner.withinBounds(point, ctx))"):],
     "connectBranchPoints must not silently jump over a forbidden point")

within = normal[normal.index("boolean withinBounds("):normal.index("void placeLeaf(")]
ready = normal[normal.index("private boolean isPopulationCompleteNeighbourChunk"):normal.index("void placeLeaf(")]
must("ChunkPopulationFlags.isComplete" in ready
     and "world.isChunkLoaded(chunkX, chunkZ)" in ready
     and "incompleteChunks.add(key)" in ready,
     "cross-district reach must retain natural-loaded and population-complete dependency gating")
must("isPopulationCompleteNeighbourChunk" in within and "sourceChunk" in within,
     "only the source parcel bypasses neighbour population readiness")

must("refreshChunksInBounds" not in normal
     and "refreshChunksForSupportHits" in normal
     and "this.refreshChunksForSupportHits(pending.world, pending.supportHits)" in normal,
     "wider geometry bounds must not trigger a full rectangular chunk refresh")
refresh = normal[normal.index("private void refreshChunksForSupportHits"):normal.index("private static int offsetBound")]
must("for (int i = 0; i < supportHits.size(); i++)" in refresh
     and "refreshed.add(key)" in refresh,
     "source vine chunks should be refreshed once each; exact branch target chunks are refreshed by the paint plan")

for forbidden in ("getChunkAtAsync", "addPluginChunkTicket", "removePluginChunkTicket"):
    must(forbidden not in drain, f"branch growth drain must not force-load or ticket chunks: {forbidden}")
must("BranchGrowthWaitIndex<Job>" in drain and "notifyChunkPopulationComplete" in drain,
     "the existing event-driven dependency wake-up path must be retained")

print("PASS R46 branch audit: configured cross-district reach, no silent path skipping, exact refresh and natural population gating")
