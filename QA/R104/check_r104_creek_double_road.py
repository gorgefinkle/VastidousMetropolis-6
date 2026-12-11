#!/usr/bin/env python3
"""R104 regression audit for duplicate road bands beside fixed creek-origin parks."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]


def read(path: str) -> str:
    return (ROOT / path).read_text(encoding="utf-8")


def require(ok: bool, why: str) -> None:
    if not ok:
        raise SystemExit("FAIL R104 creek double-road audit: " + why)


world_layout = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/layout/WorldLayout.java")
urban_grid = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/UrbanGrid.java")
frontage = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/layout/HighwayFrontageRoads.java")
probe = read("QA/R104/BoundedParkRingRoadsProbe.java")

require("plannedBoundaryStreetAtIgnoringWater" in world_layout,
        "WorldLayout must expose the exact seed-stable boundary street predicate")
helper = world_layout[world_layout.index("public synchronized boolean plannedBoundaryStreetAtIgnoringWater"):
                      world_layout.index("/** The global lattice's mandatory road", 
                                         world_layout.index("public synchronized boolean plannedBoundaryStreetAtIgnoringWater"))]
require("lineConflictsIgnoringWater(true, a, b)" in helper
        and "lineConflictsIgnoringWater(false, b, a)" in helper,
        "the boundary predicate must evaluate each coordinate's true super-cell segment without querying live creek water")
require("layout.plannedBoundaryStreetAtIgnoringWater(x,z)" in urban_grid,
        "creek alignment and ring validation must share WorldLayout's real road predicate")
require("floorDiv(z-layout.offZ(),pitch)==Math.floorDiv(minZ-layout.offZ(),pitch)" not in urban_grid,
        "old same-segment shortcut must not hide roads on the ring's adjacent segment")
require("FixedParkRingRoads.alignToExistingRoad" in urban_grid
        and "FixedParkRingRoads.parallelsNewRing" in urban_grid,
        "candidate alignment and double-ring rejection must consume the same road mask")

require("externalRoads" in frontage
        and "parallelRun >= 2" in frontage
        and "eligibleFarmBoundaryCapCore(d, water, highway, rect," in frontage
        and "side, minimum, maximum, externalRoads);" in frontage
        and "externalRoads.at(x, capZ + 1)" in frontage,
        "the FARM domain-edge road-cap donation must reject an adjacent external road run")
require("testBoundaryCapRejectsParallelExternalStreet" in read(
    "src/test/java/ch/k42/metropolis/grid/urbanGrid/layout/HighwayFrontageGapAbsorptionProbe.java"),
    "domain-edge external-road veto needs a direct regression test")
require("adjacent-segment road" in probe and "alignToExistingRoad" in probe
        and "parallelsNewRing" in probe,
        "adjacent-segment creek-park road alignment probe is missing")

print("PASS R104 creek double-road audit: exact adjacent-segment road alignment and external FARM-cap veto.")
