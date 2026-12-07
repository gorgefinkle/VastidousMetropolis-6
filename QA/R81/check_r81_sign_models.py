#!/usr/bin/env python3
"""Static regression checks for the R81 CraftEngine municipal-sign renderer."""

from __future__ import annotations

import json
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
CONFIG = ROOT / "src/main/resources/craftengine/metropolis_signs/configuration/blocks/municipal_signs.yml"
ASSETS = ROOT / "src/main/resources/craftengine/metropolis_signs/assets/metropolis/models/item"

text = CONFIG.read_text(encoding="utf-8")

expected = {
    "metropolis:road_sign_block": "metropolis:road_sign",
    "metropolis:highway_sign_block": "metropolis:highway_sign",
}

def section_for(block_id: str) -> str:
    marker = f"  {block_id}:"
    start = text.find(marker)
    if start < 0:
        raise AssertionError(f"Missing block section: {block_id}")
    end = text.find("\n  metropolis:", start + len(marker))
    return text[start:] if end < 0 else text[start:end]

for block_id, item_id in expected.items():
    block = section_for(block_id)
    patterns = {
        "axis_x": r"(?ms)^        axis_x:\n(.*?)(?=^        axis_z:\n)",
        "axis_z": r"(?ms)^        axis_z:\n(.*?)(?=^      variants:\n)",
    }
    for axis, pattern in patterns.items():
        match = re.search(pattern, block)
        if not match:
            raise AssertionError(f"{block_id} is missing {axis} appearance")
        appearance = match.group(1)
        required = [
            "type: item_display",
            f"item: {item_id}",
            "position: 0.5,0.5,0.5",
            "display_transform: none",
        ]
        for fragment in required:
            if fragment not in appearance:
                raise AssertionError(f"{block_id}/{axis} missing {fragment!r}")
        if "type: block_display" in appearance:
            raise AssertionError(f"{block_id}/{axis} still reconstructs the sign from block displays")
        expected_rotation = "rotation: 0,90,0" if axis == "axis_x" else None
        if expected_rotation and expected_rotation not in appearance:
            raise AssertionError(f"{block_id}/{axis} has incorrect 90-degree orientation")
        if axis == "axis_z" and "rotation:" in appearance:
            raise AssertionError(f"{block_id}/{axis} should retain the source item-model orientation")

expected_bounds = {
    "road_sign.json": ([6, 0, -16], [9, 15.75, 32]),
    "highway_sign.json": ([6, 0, -16], [9, 32, 32]),
}
for item_name, (expected_min, expected_max) in expected_bounds.items():
    model = json.loads((ASSETS / item_name).read_text(encoding="utf-8"))
    if model.get("parent") != "minecraft:block/block":
        raise AssertionError(f"{item_name} does not use the expected block model parent")
    elements = model.get("elements")
    if not isinstance(elements, list) or len(elements) != 23:
        raise AssertionError(f"{item_name} expected 23 source cuboids; got {len(elements) if isinstance(elements, list) else 'none'}")
    mins = [min(element["from"][axis] for element in elements) for axis in range(3)]
    maxs = [max(element["to"][axis] for element in elements) for axis in range(3)]
    if mins != expected_min or maxs != expected_max:
        raise AssertionError(f"{item_name} source model bounds changed: {mins}..{maxs}")

# The uploaded street model deliberately contains one broad green panel whose
# opposite east/west faces are the exact text-placement guides.
road = json.loads((ASSETS / "road_sign.json").read_text(encoding="utf-8"))
panel = next((element for element in road["elements"]
              if element["from"] == [7, 1, -12] and element["to"] == [8, 15, 28]), None)
if panel is None:
    raise AssertionError("Street sign lost its two authored text-face panel")
if "east" not in panel["faces"] or "west" not in panel["faces"]:
    raise AssertionError("Street sign must retain both opposite text faces")
if panel["faces"]["east"]["uv"] != [0, 0, 1, 1] or panel["faces"]["west"]["uv"] != [0, 0, 1, 1]:
    raise AssertionError("Street sign's front/back panel UVs changed")
face_width = panel["to"][2] - panel["from"][2]
face_height = panel["to"][1] - panel["from"][1]
face_thickness = panel["to"][0] - panel["from"][0]
if (face_width, face_height, face_thickness) != (40, 14, 1):
    raise AssertionError("Street sign face dimensions changed; update text layout to match the Blockbench model")


if text.count("type: item_display") != 4:
    raise AssertionError("Expected exactly four native item-display appearances")
if "type: block_display" in text:
    raise AssertionError("Legacy block-display sign geometry remains in the configuration")

print("R81 sign model audit passed: four native item-display appearances; one-block street and unchanged two-block highway geometry.")
