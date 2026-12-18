#!/usr/bin/env python3
"""Static acceptance checks for revision-safe, early Morphomos dissolution caching."""
from pathlib import Path

WORLD = Path("src/main/java/ch/k42/metropolis/grid/urbanGrid/layout/WorldLayout.java").read_text()
REGIONS = Path("src/main/java/ch/k42/metropolis/grid/urbanGrid/layout/PlanRegions.java").read_text()

def require(condition: bool, message: str) -> None:
    if not condition:
        raise SystemExit(f"FAIL R114 Morphomos revision-cache audit: {message}")

require("private long planRevision = 1L;" in WORLD
        and "synchronized long planRevision()" in WORLD,
        "WorldLayout must expose a non-loading monotonic plan revision")

domain_insert = WORLD.index("byId.put(id, d);")
domain_solve = WORLD.index("solve(d, members);", domain_insert)
require("this.planRevision++;" in WORLD[domain_insert:domain_solve],
        "new incomplete domains must invalidate readers before solve/reentrant queries")
domain_commit = WORLD.index("d.planBuildComplete = true;")
require("this.planRevision++;" in WORLD[domain_commit:domain_commit + 300],
        "a completed domain must publish a new committed revision")

bend_start = WORLD.index("private void finalizeBendFringe(Domain d)")
bend_flag = WORLD.index("d.bendFringeFinalized = true;", bend_start)
bend_body = WORLD[bend_flag:bend_start + 800]
require("this.planRevision++;" in bend_body,
        "bend-fringe finalization must invalidate old readers before neighbour inspection")
bend_end = WORLD.index("auditCommittedStreetFrames(d);", bend_start)
require("this.planRevision++;" in WORLD[bend_end:bend_end + 320],
        "the completed fringe/shore ownership changes must publish a revision")

zoner = WORLD.index("public synchronized void setZoner(Zoner zoner)")
zoner_end = WORLD.index("\n   private void zoneBlocks", zoner)
require(WORLD[zoner:zoner_end].count("this.planRevision++;") >= 2,
        "retroactive zoning must invalidate before and after context/road mutation")
require("this.planRevision++;" in WORLD[WORLD.index("public synchronized void setBlockSlack"):WORLD.index("public synchronized List<Domain> failures")],
        "block-slack changes must invalidate cached plans")
require("this.planRevision++;" in WORLD[WORLD.index("public synchronized void setLandmarkPlanner"):WORLD.index("public synchronized void setFixedPlanner")]
        and "this.planRevision++;" in WORLD[WORLD.index("public synchronized void setFixedPlanner"):WORLD.index("public synchronized int creekOutletRingAxisAt")],
        "planner changes must invalidate cached plans")

refresh_start = REGIONS.index("private long refreshPlanRevision()")
refresh_end = REGIONS.index("private static int boundaryFamily", refresh_start)
refresh = REGIONS[refresh_start:refresh_end]
for cache in ("dissolved.clear()", "ruled.clear()", "mixedCache.clear()",
              "exteriorFarmFrameByDomain.clear()", "cache.clear()",
              "rootsByDomain.clear()", "regionsByDomain.clear()"):
    require(cache in refresh, f"plan revision refresh must clear {cache}")

dissolved_start = REGIONS.index("public synchronized boolean dissolvedAt(int x, int z)")
dissolved_end = REGIONS.index("Why the existing Morphomos policy", dissolved_start)
dissolved = REGIONS[dissolved_start:dissolved_end]
cache_lookup = dissolved.index("Boolean known = this.dissolved.get(k);")
protection = dissolved.index("boolean protectedRoad")
require(cache_lookup < protection,
        "dissolved-result cache must be checked before expensive protection predicates")
require("while (true)" in dissolved
        and "this.layout.planRevision() != revision" in dissolved
        and "this.dissolved.put(k, result)" in dissolved,
        "a decision must retry on lazy plan changes and cache only against a stable revision")

for method, signature in (
        ("regionsOf", "private Map<WorldLayout.Rect, MorphomosRegion> regionsOf"),
        ("rootsOf", "private Map<WorldLayout.Rect, WorldLayout.Rect> rootsOf")):
    start = REGIONS.index(signature)
    end = REGIONS.find("\n   private ", start + 30)
    section = REGIONS[start:end]
    require("while (true)" in section
            and "this.layout.planRevision() != revision" in section
            and "this.refreshPlanRevision();" in section,
            f"{method} must rebuild derived regions if the layout changes mid-scan")

require("if (this.layout.planRevision() == revision) return result;" in REGIONS,
        "public Morphomos lookups must return only from a stable revision")
print("PASS R114 Morphomos revision-cache audit: early exact cache hits, full invalidation, and stable-snapshot retries.")
