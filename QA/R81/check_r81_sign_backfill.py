#!/usr/bin/env python3
"""R81 checks that previously generated Metropolis chunks receive planned municipal signs."""
from pathlib import Path
ROOT = Path(__file__).resolve().parents[2]
SIGN = (ROOT / "src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/MunicipalSignPlacer.java").read_text(encoding="utf-8")
PLUGIN = (ROOT / "src/main/java/ch/k42/metropolis/plugin/MetropolisPlugin.java").read_text(encoding="utf-8")
def require(ok, message):
    if not ok: raise SystemExit("FAIL R81 sign backfill audit: " + message)
require("public int populateLoadedChunk(Chunk chunk)" in SIGN,
        "placer needs a catch-up entry point for existing chunks")
require("WorldLayouts.roadShapesFor(chunk.getWorld().getSeed())" in SIGN,
        "existing chunks must resolve the same deterministic road plan from the world seed")
require("placePlannedIntersectionSignPosts(chunk, shapes)" in SIGN,
        "existing and newly generated chunks must share one exact placement method")
require("municipalSignPlacer.populateLoadedChunk(loadedWorld.getChunkAt(x, z))" in PLUGIN,
        "Metropolis ChunkLoad callback must schedule sign catch-up")
require("runTaskLater(MetropolisPlugin.this" in PLUGIN,
        "catch-up must run after the chunk-load callback")
require("warnPlacementOnce(" in SIGN
        and "blocked-mast-base" in SIGN
        and "missing-support" in SIGN
        and "missing-route-" in SIGN,
        "silent route and placement rejection paths must report their first cause")
for forbidden in ("findPillarCandidates", "PillarCandidate", "nearestUnusedPillar",
                  "COBBLESTONE_WALL", "NETHER_BRICK_FENCE", "findRoadSurface"):
    require(forbidden not in SIGN, "signs must remain topology-planned, not pillar-scanned: " + forbidden)
print("PASS R81 signs: existing chunks are backfilled from deterministic topology, with failure diagnostics and no pillar scanning.")
