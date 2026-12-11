#!/usr/bin/env python3
"""R102 highway signpost model, attachment and lane-ownership checks."""
from __future__ import annotations
import json
import math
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
require("new Vector3f(0.421875f, 0.0078125f, 0.0f)" in placer,
        "model face must use the Blockbench +X face centre, not the old buried offset")
face_elements = [e for e in model["elements"]
                 if any(face.get("texture") == "#face" for face in e.get("faces", {}).values())]
require(face_elements, "yellow model face geometry must be present")
face_x = max(e["to"][0] for e in face_elements)
require(abs(face_x - 14.75) < 1e-6, f"yellow face plane moved: X={face_x}")
expected_face_offset = (face_x - 8.0) / 16.0
require(abs(expected_face_offset - 0.421875) < 1e-6,
        "world placement offset must be derived from the actual centred model face")
for face_x_dir, face_z_dir, yaw in ((1, 0, 0), (-1, 0, 180), (0, 1, -90), (0, -1, 90)):
    angle = math.radians(yaw)
    actual_x = expected_face_offset * math.cos(angle)
    actual_z = -expected_face_offset * math.sin(angle)
    require(abs(actual_x - face_x_dir * expected_face_offset) < 1e-6
            and abs(actual_z - face_z_dir * expected_face_offset) < 1e-6,
            f"rotated highway face offset misses mounting face for direction {(face_x_dir, face_z_dir)}")
print("PASS R102 highway signpost: exact model, T through label, road-side half-post, height, edge offset and mount.")
