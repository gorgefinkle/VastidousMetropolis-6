#!/usr/bin/env python3
"""R102 highway signpost model, attachment and lane-ownership checks."""
from __future__ import annotations
import json
from pathlib import Path
ROOT = Path(__file__).resolve().parents[2]
def read(path: str) -> str:
    return (ROOT / path).read_text(encoding="utf-8")
def require(ok: bool, why: str) -> None:
    if not ok:
        raise SystemExit("FAIL R102 highway signpost audit: " + why)
model = json.loads(read("src/main/resources/craftengine/metropolis_signs/assets/metropolis/models/item/highway_sign.json"))
require(len(model.get("elements", [])) == 30, "retain all original 30 Blockbench cuboids")
mins = [min(e["from"][axis] for e in model["elements"]) for axis in range(3)]
maxs = [max(e["to"][axis] for e in model["elements"]) for axis in range(3)]
require(mins == [12, 2, -16] and maxs == [15, 14.25, 32], f"source geometry changed: {mins}..{maxs}")
placer = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/HighwayOverheadSignPlacer.java")
layout = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/HighwaySignpostLayout.java")
road = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/RoadParcel.java")
highway = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/HighwayParcel.java")
require("placeStreetApproachHalf" in road and "rightHalfCells()" in placer, "joining street must own only the driver-right half post")
require("populateHighwayTIntersection" not in highway, "do not place a municipal road-name post on the highway T")
require("↑ Continue on " in placer and "incomingDirection" in placer, "through blade must show the current highway and straight arrow")
require("SUPPORT_DEPTH = 1" in layout and "Cell(16, 1" in layout and "Cell(16, 13" in layout, "support must be one block taller with footings still on road surface")
require("new Vector3f(0.34375f, 0.0078125f, 0.0f)" in placer, "model face must be aligned to the mounting block face")
print("PASS R102 highway signpost: exact model, T through label, road-side half-post, height, edge offset and mount.")
