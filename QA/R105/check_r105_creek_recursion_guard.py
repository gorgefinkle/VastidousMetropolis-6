#!/usr/bin/env python3
"""R105 source audit for the creek-candidate / boundary-road recursion fix."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]


def read(path: str) -> str:
    return (ROOT / path).read_text(encoding="utf-8")


def require(ok: bool, why: str) -> None:
    if not ok:
        raise SystemExit("FAIL R105 creek recursion audit: " + why)


world_layout = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/layout/WorldLayout.java")
boundary_start = world_layout.index(
    "public synchronized boolean plannedBoundaryStreetAtIgnoringWater"
)
boundary_end = world_layout.index(
    "/** The global lattice's mandatory road", boundary_start
)
boundary = world_layout[boundary_start:boundary_end]

require("lineConflictsIgnoringWater(true, a, b)" in boundary
        and "lineConflictsIgnoringWater(false, b, a)" in boundary,
        "creek-site boundary queries must use the water-independent conflict path")
require("private boolean lineConflictsIgnoringWater(boolean vertical, int line, int seg)"
        in world_layout,
        "the dedicated water-independent conflict entry point is missing")
require("return lineConflicts(vertical, line, seg, false);" in world_layout,
        "the independent path must explicitly disable water-zone evaluation")
require("return lineConflicts(vertical, line, seg, true);" in world_layout,
        "ordinary district planning must retain the water-aware conflict path")
require("if (!conflict && includeWaterZone && zone != null)" in world_layout,
        "only water-aware line-conflict checks may query zoneSliver")
require("((includeWaterZone ? 1L : 0L) << 62)" in world_layout,
        "water-aware and water-independent answers must have distinct cache keys")

probe = read("QA/R105/BoundaryStreetNoCreekRecursionProbe.java")
require("reentrantWaterMask" in probe
        and "plannedBoundaryStreetAtIgnoringWater(x, z)" in probe
        and "waterMaskReads[0] != 0" in probe,
        "runtime regression must make a water lookup re-enter the boundary query")

print("PASS R105 creek recursion audit: candidate alignment no longer enters the live water mask.")
