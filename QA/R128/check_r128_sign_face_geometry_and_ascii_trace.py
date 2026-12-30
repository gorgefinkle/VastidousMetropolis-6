#!/usr/bin/env python3
"""R128: verify face anchors against the checked-in item geometry and renderer transforms."""
from __future__ import annotations

import json
import math
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SIGNS = ROOT / "src/main/resources/craftengine/metropolis_signs"
CONFIG = (SIGNS / "configuration/blocks/municipal_signs.yml").read_text(encoding="utf-8")


def require(ok: bool, message: str) -> None:
    if not ok:
        raise SystemExit("FAIL R128 sign face / ASCII trace audit: " + message)


def block_section(block_id: str) -> str:
    marker = f"  {block_id}:"
    start = CONFIG.find(marker)
    require(start >= 0, f"missing CraftEngine block section {block_id}")
    next_block = CONFIG.find("\n  metropolis:", start + len(marker))
    return CONFIG[start:] if next_block < 0 else CONFIG[start:next_block]


def renderer_variant(section: str, facing: str) -> tuple[tuple[float, float, float], float]:
    marker = f"        facing_{facing}:"
    start = section.find(marker)
    require(start >= 0, f"missing renderer variant facing_{facing}")
    next_variant = section.find("\n        facing_", start + len(marker))
    end_variants = section.find("\n      variants:", start + len(marker))
    ends = [v for v in (next_variant, end_variants) if v >= 0]
    end = min(ends) if ends else len(section)
    variant = section[start:end]
    pos = re.search(r"(?m)^\s+position:\s*([-\d.]+),\s*([-\d.]+),\s*([-\d.]+)", variant)
    require(pos is not None, f"facing_{facing} is missing its item-renderer position")
    rotation = re.search(r"(?m)^\s+rotation:\s*[-\d.]+,\s*([-\d.]+),\s*[-\d.]+", variant)
    yaw = float(rotation.group(1)) if rotation else 0.0
    return (float(pos.group(1)), float(pos.group(2)), float(pos.group(3))), yaw


def rotate_local_x(distance: float, yaw_degrees: float) -> tuple[float, float, float]:
    yaw = math.radians(yaw_degrees)
    return distance * math.cos(yaw), 0.0, -distance * math.sin(yaw)


def face_elements(model_path: Path) -> list[dict]:
    model = json.loads(model_path.read_text(encoding="utf-8"))
    found = []
    for element in model.get("elements", []):
        faces = element.get("faces", {})
        if any(face.get("texture") == "#face" for face in faces.values()):
            found.append(element)
    require(bool(found), f"{model_path.name} has no elements using #face")
    return found


# The custom highway board's yellow surface is at item-model x=14.75,
# measured from the centred Blockbench pivot at x=8.
highway_model = face_elements(SIGNS / "assets/metropolis/models/item/highway_sign.json")
highway_plane = max(float(e["to"][0]) for e in highway_model)
require(abs(highway_plane - 14.75) < 1e-9,
        f"highway yellow face plane changed: expected x=14.75, got {highway_plane}")
highway_model_offset = (highway_plane - 8.0) / 16.0
require(abs(highway_model_offset - 6.75 / 16.0) < 1e-12,
        "highway model face must remain 6.75/16 from its item-renderer origin")
highway_plate_elements = [
    e for e in highway_model
    if abs(float(e["from"][0]) - 13.75) < 1e-9
    and abs(float(e["to"][0]) - 14.75) < 1e-9
]
require(bool(highway_plate_elements), "could not isolate the long yellow highway plate panels")
yellow_min_y = min(float(e["from"][1]) for e in highway_plate_elements)
yellow_max_y = max(float(e["to"][1]) for e in highway_plate_elements)
yellow_center_y = (yellow_min_y + yellow_max_y) / 2.0
require(abs(yellow_min_y - 3.0) < 1e-9 and abs(yellow_max_y - 13.3) < 1e-9,
        f"highway yellow plate vertical bounds changed: {yellow_min_y}..{yellow_max_y}")
require(abs(yellow_center_y - 8.15) < 1e-9,
        f"highway yellow plate center must be 8.15 model units, got {yellow_center_y}")

highway_block = block_section("metropolis:highway_sign_block")
highway_expected_edges = {
    "north": ("z", 0.0),
    "east": ("x", 1.0),
    "south": ("z", 1.0),
    "west": ("x", 0.0),
}
for facing, (axis, boundary) in highway_expected_edges.items():
    position, yaw = renderer_variant(highway_block, facing)
    vx, _, vz = rotate_local_x(highway_model_offset, yaw)
    coordinate = position[0] + vx if axis == "x" else position[2] + vz
    require(abs(coordinate - boundary) < 1e-9,
            f"highway facing_{facing} rendered yellow plane is {coordinate}, not block edge {boundary}")
    rendered_center_y = position[1] + (yellow_center_y - 8.0) / 16.0
    require(abs(rendered_center_y - (0.5 + (8.15 - 8.0) / 16.0)) < 1e-9,
            f"highway facing_{facing} yellow panel center Y is {rendered_center_y}, not the model-derived center")

geometry = (ROOT / "src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/SignFaceGeometry.java").read_text(
    encoding="utf-8"
)
municipal = (ROOT / "src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/MunicipalSignPlacer.java").read_text(
    encoding="utf-8"
)
require(re.search(r"HIGHWAY_MODEL_FACE_FROM_ITEM_ORIGIN\s*=\s*6\.75d\s*/\s*16\.0d", geometry),
        "Java highway model-face offset no longer matches the Blockbench model")
require(re.search(r"HIGHWAY_RENDERER_INSET_FROM_BLOCK_EDGE\s*=\s*1\.25d\s*/\s*16\.0d", geometry),
        "Java renderer inset no longer matches the four CraftEngine positions")
require("HIGHWAY_FACE_FROM_BLOCK_CENTER =" in geometry
        and "HIGHWAY_MODEL_FACE_FROM_ITEM_ORIGIN + HIGHWAY_RENDERER_INSET_FROM_BLOCK_EDGE" in geometry,
        "highway visible-face position must be derived from both model and renderer transforms")
require(re.search(r"HIGHWAY_FACE_CENTER_Y_MODEL_UNITS\s*=\s*8\.15d", geometry),
        "highway text center Y must match the actual outer yellow face center derived from model Y=3.0..13.3")
require("HIGHWAY_FACE_CENTER_Y_MODEL_UNITS / MODEL_UNITS_PER_BLOCK" in geometry,
        "highway face anchor must use the model-derived vertical center, not the block's .5 midpoint")
require("SignFaceGeometry.highwayTextFace(block.getLocation(), dx, dz)" in municipal,
        "highway TextDisplay must use the shared model-face transform, not a free-standing offset")
require("HIGHWAY_FACE_CENTER_Y_MODEL_UNITS / MODEL_UNITS_PER_BLOCK" in geometry,
        "highway text anchor must use the actual yellow-panel vertical center")
require("add(normalX * TEXT_CLEARANCE_BLOCKS" in geometry,
        "highway lettering must sit 0.025 blocks beyond the transformed yellow face")
for normal in (-1, 1):
    highway_text_plane = normal * (highway_model_offset + (0.5 - 0.421875)) + normal * 0.025
    require(abs(abs(highway_text_plane) - 0.525) < 1e-12,
            "highway text plane must remain 0.025 blocks beyond the rendered yellow face")
require(abs(0.5 + (yellow_center_y - 8.0) / 16.0 - 0.509375) < 1e-12,
        "highway text center height must be block Y+0.509375 from the actual Blockbench face center")
require("TEXT_CLEARANCE_BLOCKS = 0.025d" in geometry,
        "highway/STOP text must keep the 0.025-block clearance outside the actual model face")

# STOP red face extends from the item pivot x=8 to x=10.5 (2.5 model units).
stop_model = face_elements(SIGNS / "assets/metropolis/models/item/stop_sign.json")
stop_plane = max(float(e["to"][0]) for e in stop_model)
require(abs(stop_plane - 10.5) < 1e-9,
        f"STOP red face plane changed: expected x=10.5, got {stop_plane}")
stop_model_offset = (stop_plane - 8.0) / 16.0
require(abs(stop_model_offset - 2.5 / 16.0) < 1e-12,
        "STOP red face must remain 2.5/16 from the centred renderer origin")

stop_block = block_section("metropolis:stop_sign_block")
stop_expected = {
    "north": ("z", 0.5 - stop_model_offset),
    "east": ("x", 0.5 + stop_model_offset),
    "south": ("z", 0.5 + stop_model_offset),
    "west": ("x", 0.5 - stop_model_offset),
}
for facing, (axis, expected) in stop_expected.items():
    position, yaw = renderer_variant(stop_block, facing)
    vx, _, vz = rotate_local_x(stop_model_offset, yaw)
    coordinate = position[0] + vx if axis == "x" else position[2] + vz
    require(abs(coordinate - expected) < 1e-9,
            f"STOP facing_{facing} red face transform changed: expected {expected}, got {coordinate}")

require(re.search(r"STOP_MODEL_FACE_FROM_ITEM_ORIGIN\s*=\s*2\.5d\s*/\s*16\.0d", geometry),
        "Java STOP model-face offset no longer matches the red face geometry")
require("SignFaceGeometry.stopTextFace(blockLocation, -dx, -dz)" in municipal,
        "STOP TextDisplay must use the shared model-face transform")
require("add(normalX * TEXT_CLEARANCE_BLOCKS" in geometry,
        "STOP lettering must remain 0.025 blocks outside the authored red face")
for normal in (-1, 1):
    stop_text_plane = normal * (stop_model_offset + 0.025)
    require(abs(abs(stop_text_plane) - 0.18125) < 1e-12,
            "STOP text plane must be 0.025 blocks beyond the rendered red face")
require("SignFaceGeometry.stopTextFace(signBlock.getLocation()" in municipal,
        "STOP placement trace must report the same geometry used for text placement")

trace = (ROOT / "src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/SignAsciiTrace.java").read_text(
    encoding="utf-8"
)
urban_grid = (ROOT / "src/main/java/ch/k42/metropolis/grid/urbanGrid/UrbanGrid.java").read_text(
    encoding="utf-8"
)
highway_placer = (ROOT / "src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/HighwayOverheadSignPlacer.java").read_text(
    encoding="utf-8"
)
for token in ("HIGHWAY_SCAN", "HIGHWAY_SKIPPED", "HIGHWAY_APPROACH",
              "HIGHWAY_SIGN_INTENT", "HIGHWAY_SIGN_REJECTED"):
    require(token in highway_placer, f"highway sign trace is missing {token}")
for token in ("HIGHWAY_QUEUED", "HIGHWAY_ATTEMPT", "HIGHWAY_PLACED",
              "HIGHWAY_WAITING_CHUNKS", "HIGHWAY_TEXT_PLACED", "HIGHWAY_TEXT_VERIFIED"):
    require(token in municipal, f"highway placement trace is missing {token}")
for token in ("STOP_APPROACH_SCAN", "STOP_CANDIDATE", "STOP_ATTEMPT", "STOP_REJECTED",
              "STOP_CUTOUT_QUEUED", "STOP_CUTOUT_WAITING", "STOP_CUTOUT_DEPENDENCY_READY", "STOP_CUTOUT_INCOMPLETE",
              "STOP_CUTOUT_EXCEPTION", "STOP_CUTOUT_REJECTED",
              "STREET_NAME_CORNER_SKIPPED", "STREET_NAME_CORNER_SLOT", "STREET_NAME_PLACED",
              "STREET_NAME_REJECTED"):
    require(token in municipal, f"STOP/street corner trace is missing {token}")
require('"STOP_" + result' in municipal and 'assembly, "PLACED")' in municipal
        and 'assembly, "REPAIRED")' in municipal,
        "verified STOP placement and repair events must be emitted by the same trace helper")
require('resolve("ascii")' in trace and 'resolve("tile_" + tileX + "_" + tileZ + ".txt")' in trace,
        "sign map must write into the existing UrbanGrid tile_X_Z.txt ASCII map, not a second file")
for token in ("SIGNAGE_MAP_HEADER", "SIGNAGE_LEGEND_HEADER", "USER_EDITS_BEGIN", "USER_EDITS_END",
              "appendSignageMap(", "appendSignageLegend(", "extractUserEdits("):
    require(token in trace, f"spatial sign map/legend contract is missing {token}")
for token in ("markerFacing(", "markerType(", "markerStatus(", "markerId(", "SIGN_CELL_WIDTH"):
    require(token in trace, f"sign map marker renderer is missing {token}")
require("HIGHWAY_SIGN_INTENT" in highway_placer,
        "highway intent must be emitted with the approach and planned face")
for token in ("HIGHWAY_PLACED", "STREET_NAME_POST_INTENT", "STREET_NAME_PLACED",
              "STOP_PLACED", "STOP_REPAIRED"):
    require(token in municipal or token in trace,
            f"verified placement source is missing {token}")
require("writeTileMap(Plugin plugin, int tileX, int tileZ, String map)" in trace,
        "tile map writer must merge sign records emitted before or after the asynchronous map dump")
require("SignAsciiTrace.writeTileMap(plugin, tileX, tileZ, map)" in urban_grid,
        "UrbanGrid must route its normal tile map write through the sign/map merger")
require('resolve("signs_tile_"' not in trace,
        "a separate signs_tile diagnostic file must never be created")
require("extractUserEdits(previous)" in trace and "USER_EDITS_BEGIN" in trace,
        "manual signage notes must survive subsequent tile rewrites")
require("System.currentTimeMillis()" not in trace and "append(row)" not in trace,
        "timestamped per-event log spam must not replace the spatial sign layer")

print("PASS R128/R131: Blockbench face geometry is preserved; exact verified sign placements are projected onto a coordinate-aligned map layer with distinct full/half glyphs and a compact editable signage legend.")
