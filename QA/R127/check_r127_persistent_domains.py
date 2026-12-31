#!/usr/bin/env python3
"""Source-level guardrails for R127's inherited bounded, persistent world-plan cache."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]

def read(rel):
    return (ROOT / rel).read_text(encoding="utf-8")

world = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/layout/WorldLayout.java")
store = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/layout/WorldLayoutDomainStore.java")
regions = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/layout/PlanRegions.java")
morph = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/districts/MorphomosRegion.java")
landmarks = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/districts/LandmarkPlans.java")
river_lots = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/districts/BoundedRiverLots.java")
grid = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/UrbanGrid.java")
pom = read("pom.xml")
plugin = read("src/main/resources/plugin.yml")

checks = {
    "no canonical unbounded Domain object maps": "byCell" not in world and "byId" not in world and "nextId" not in world,
    "bounded compact super-cell owner hints": "CELL_OWNER_CACHE_LIMIT = 16_384" in world and "Map<Long, Long> cellOwners" in world,
    "bounded domain working set has both count and byte ceilings": "DOMAIN_CACHE_LIMIT = 96" in world and "DOMAIN_CACHE_BYTES_LIMIT = 48L * 1024L * 1024L" in world,
    "domain IDs derive from canonical component anchors": "anchorA" in world and "stableKey = key(anchorCellX, anchorCellZ)" in world,
    "domain snapshots carry format and checksum": "private static final int FORMAT = 1" in store and "CRC32" in store,
    "only fully audited domains are persisted": "!d.coverageAudited" in store and "compressed.length > MAX_COMPRESSED_BYTES" in store,
    "domain snapshots use durable temporary-file replacement": "channel.force(true)" in store and "ATOMIC_MOVE" in store and "Files.createDirectories(target.getParent())" in store,
    "snapshot reads validate component membership": "super-cell membership mismatch" in store and "reconstructedMembers" in store,
    "planner-owned object identities are not serialized unsafely": "!d.landmarks.isEmpty() || !d.creekOutletRing.isEmpty()" in store,
    "snapshots restore all ownership/context masks": "writeBooleans2D(out, d.owned" in store and "d.contexts.put(r" in store,
    "PlanRegions coordinate memo tables are bounded": regions.count("boundedMap(COOREINATE_CACHE_LIMIT)") >= 3,
    "PlanRegions domain memo tables are bounded": "DOMAIN_CACHE_LIMIT = 32" in regions and "Map<Long, Map<WorldLayout.Rect" in regions,
    "reloaded rectangles compare by value": "boolean equals(Object other)" in world and "public int hashCode()" in world,
    "planned Morphomos regions have stable world-plan value identity": "StableIdentity(long planIdentity" in morph and "stableIdentity.equals" in morph and "layout.stablePlanIdentity()" in regions,
    "farm route memo reuses recreated planned region identities": "Objects.equals(this.region, k.region)" in read("src/main/java/ch/k42/metropolis/grid/urbanGrid/farm/FarmRoads.java"),
    "world-plan identity is fingerprinted before plan callbacks": "setPlanFingerprint(fingerprint.toString())" in grid and "stablePlanIdentity()" in world,
    "landmark site proposal memo tables are bounded": "SITE_MEMO_LIMIT = 8_192" in landmarks and "boundedMap(SITE_MEMO_LIMIT)" in landmarks,
    "fixed creek-lot lookup maps are bounded": "SITE_MEMO_LIMIT = 4_096" in river_lots and "boundedMap(SITE_MEMO_LIMIT)" in river_lots,
    "snapshot store is attached before world plan callbacks": (lambda init: init.index("setSnapshotDirectory(store") < init.index("ContextProvider contexts = generator.getContextProvider()"))(grid[grid.index("public static void prepareWorldPlan("):grid.index("private static void installCreeks(")]),
    "inherited R127/R128/R129 pom version and artifact name": any(
        f"<version>R{revision}</version>" in pom and f"<finalName>Metropolis_R{revision}_DEV</finalName>" in pom
        for revision in (127, 128, 129, 130, 131, 132, 133, 134)
    ),
    "plugin metadata matches R127/R128/R129": any(
        f"version: R{revision}" in plugin for revision in (127, 128, 129, 130, 131, 132, 133, 134)
    ),
}
failed = [name for name, passed in checks.items() if not passed]
for name, passed in checks.items():
    print(("PASS" if passed else "FAIL") + " " + name)
if failed:
    raise SystemExit("R127 inherited persistent-domain source audit failed: " + "; ".join(failed))
print(f"R127 inherited persistent-domain source audit: {len(checks)} checks passed")
