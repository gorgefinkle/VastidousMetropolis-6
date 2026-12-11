#!/usr/bin/env python3
"""R104 highway signpost model, breakable-block, attachment and lane-ownership checks."""
from __future__ import annotations

import json
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]


def read(path: str) -> str:
    return (ROOT / path).read_text(encoding="utf-8")


def require(ok: bool, why: str) -> None:
    if not ok:
        raise SystemExit("FAIL R104 highway signpost audit: " + why)


model = json.loads(read(
    "src/main/resources/craftengine/metropolis_signs/assets/metropolis/models/item/highway_sign.json"))
require(len(model.get("elements", [])) == 30, "retain all original 30 Blockbench cuboids")
mins = [min(e["from"][axis] for e in model["elements"]) for axis in range(3)]
maxs = [max(e["to"][axis] for e in model["elements"]) for axis in range(3)]
require(mins == [12, 2, -16] and maxs == [15, 14.25, 32],
        f"source geometry changed: {mins}..{maxs}")
face_elements = [e for e in model["elements"]
                 if any(face.get("texture") == "#face" for face in e.get("faces", {}).values())]
require(face_elements, "yellow model face geometry must be present")
face_x = max(e["to"][0] for e in face_elements)
require(abs(face_x - 14.75) < 1e-6, f"yellow face plane moved: X={face_x}")
require(abs((face_x - 8.0) / 16.0 - 0.421875) < 1e-6,
        "model attachment offset must derive from the actual Blockbench face")

placer = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/HighwayOverheadSignPlacer.java")
municipal = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/MunicipalSignPlacer.java")
layout = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/HighwaySignpostLayout.java")
road = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/RoadParcel.java")
highway = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/HighwayParcel.java")
blocks = read("src/main/resources/craftengine/metropolis_signs/configuration/blocks/municipal_signs.yml")

require("placeStreetApproachHalf" in road and "rightHalfCells()" in placer,
        "joining street must own only the driver-right half post")
require("populateHighwayTIntersection" not in highway,
        "do not place a municipal road-name post on the highway T")
require("↑ Continue on " in placer and "approachLabel" in placer,
        "T approach blade must carry a straight-ahead route or safe Continue fallback")
require("placeGeneratedHighwaySign" in placer,
        "generated blades must be placed as CraftEngine blocks, not detached displays")
require("CraftEngineBlocks.getCustomBlockState(block)" in placer
        and "metropolis:highway_sign_block" in placer,
        "existing generated sign blocks must be recognized during repopulation")
require("world.spawn(modelOrigin, ItemDisplay.class)" not in placer
        and "world.spawn(mount" not in placer,
        "highway model must not be an invulnerable detached ItemDisplay")
require("CustomBlockBreakEvent event" in municipal
        and "kind == null" in municipal
        and "event.setDropItems(false)" in municipal,
        "mining the highway block must use the municipal portable-item drop path")
require("spawnHighwayLabelDisplays" in municipal
        and "applyTextDisplayAppearance(display)" in municipal
        and "display.setShadowed(false)" in municipal,
        "highway lettering must reuse the transparent, shadowless municipal text appearance")
require("belongsToBlock" in municipal and "removeLabels(block, assembly)" in municipal,
        "labels must be attached to the breakable block and removed when it is mined")

require("SUPPORT_DEPTH = 1" in layout and "Cell(16, 1" in layout and "Cell(16, 13" in layout,
        "support footings must remain on the road surface")
require("SIGN_ROW = 8" in layout,
        "preserve the tested sign mount row while correcting the model's face offset")
require("for (int row = 10; row <= 14; row++)" in layout,
        "support must have exactly five exposed wall courses")
require("new Cell(15, 1, BlockKind.POLISHED_TUFF)" in layout
        and "new Cell(15, 13, BlockKind.POLISHED_TUFF)" in layout,
        "the separate roof/cap block must follow the five wall courses")
require("for (int row = 10; row <= 15; row++)" not in layout,
        "sixth wall course must not be restored")

for facing, position, rotation in (
    ("facing_north", "position: 0.5,0.5,0.421875", "rotation: 0,90,0"),
    ("facing_east", "position: 0.578125,0.5,0.5", None),
    ("facing_south", "position: 0.5,0.5,0.578125", "rotation: 0,270,0"),
    ("facing_west", "position: 0.421875,0.5,0.5", "rotation: 0,180,0"),
):
    start = blocks.index(f"        {facing}:")
    end = blocks.find("\n        facing_", start + 10)
    section = blocks[start:] if end < 0 else blocks[start:end]
    require(position in section, f"{facing} model origin must put its panel face flush on the holder")
    if rotation:
        require(rotation in section, f"{facing} model rotation is incorrect")
require("type: horizontal_direction" in blocks and "facing=west:" in blocks,
        "the breakable highway sign block needs four-way facing states")

print("PASS R104 highway signpost: exact model, portable CraftEngine block, four-way face offset, shadowless text, five walls and cap.")
