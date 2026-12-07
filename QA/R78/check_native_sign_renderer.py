#!/usr/bin/env python3
"""Static regression checks for the R78 CraftEngine municipal-sign renderer."""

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

for item_name in ("road_sign.json", "highway_sign.json"):
    model = json.loads((ASSETS / item_name).read_text(encoding="utf-8"))
    if model.get("parent") != "minecraft:block/block":
        raise AssertionError(f"{item_name} does not use the expected block model parent")
    elements = model.get("elements")
    if not isinstance(elements, list) or len(elements) != 23:
        raise AssertionError(f"{item_name} expected 23 source cuboids; got {len(elements) if isinstance(elements, list) else 'none'}")
    mins = [min(element["from"][axis] for element in elements) for axis in range(3)]
    maxs = [max(element["to"][axis] for element in elements) for axis in range(3)]
    if mins != [6, 0, -16] or maxs != [9, 32, 32]:
        raise AssertionError(f"{item_name} source model bounds changed: {mins}..{maxs}")

if text.count("type: item_display") != 4:
    raise AssertionError("Expected exactly four native item-display appearances")
if "type: block_display" in text:
    raise AssertionError("Legacy block-display sign geometry remains in the configuration")

print("R78 native sign renderer audit passed: 4 appearances use the exact 23-cuboid item models.")
