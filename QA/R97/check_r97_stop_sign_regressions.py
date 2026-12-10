#!/usr/bin/env python3
"""R97 STOP sign runtime regressions: textures, physical post, four-way model and cutout seams."""
from __future__ import annotations

import json
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]

def read(path: str) -> str:
    return (ROOT / path).read_text(encoding="utf-8")

def must(condition: bool, message: str) -> None:
    if not condition:
        raise SystemExit("FAIL R97 STOP regression: " + message)

contribution = read("src/main/java/ch/k42/metropolis/plugin/CraftEngineContribution.java")
placer = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/MunicipalSignPlacer.java")
clipboard = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/ClipboardParcel.java")
layout = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/CutoutStopSignLayout.java")
yaml = read("src/main/resources/craftengine/metropolis_signs/configuration/blocks/municipal_signs.yml")
pom = read("pom.xml")
plugin = read("src/main/resources/plugin.yml")

must("<version>R97</version>" in pom and "<finalName>Metropolis_R97_DEV</finalName>" in pom,
     "R97 Maven version and JAR name must match")
must("version: R97" in plugin, "plugin.yml must identify R97")

for path in (
    "resourcepack/assets/metropolis/textures/block/stop_sign_iron_bars.png",
    "resourcepack/assets/metropolis/textures/block/stop_sign_red_concrete_powder.png",
):
    must('"' + path + '"' in contribution, path + " must be copied into CraftEngine resources")

model = json.loads(read(
    "src/main/resources/craftengine/metropolis_signs/assets/metropolis/models/item/stop_sign.json"
))
must(len(model.get("elements", [])) == 38, "the exact 38-element Blockbench model must remain intact")
must(model.get("textures", {}).get("frame") == "metropolis:block/stop_sign_iron_bars"
     and model.get("textures", {}).get("face") == "metropolis:block/stop_sign_red_concrete_powder",
     "the model must reference both extracted original textures")

must("int surfaceY = StreetParcel.ROAD_SURFACE_Y;" in placer
     and "int postY = surfaceY + 1;" in placer
     and "int signY = postY + 1;" in placer
     and "ensureVanillaIronBarPost(postBlock)" in placer,
     "every STOP board must have its own physical iron-bar post beneath it")
must("isSignBlockOfKind(postBlock, SignKind.STOP)" in placer
     and "removeLabels(postBlock, assembly)" in placer,
     "the old R96 board and label must be migrated when the same anchor is revisited")

must("face.add(normalX * boardCentreOffset, 0.0d, normalZ * boardCentreOffset);" in placer,
     "the STOP TextDisplay must follow the four-way board-centre offset")
for direction, yaw in (("N", "0.0f"), ("E", "90.0f"), ("S", "180.0f"), ("W", "-90.0f")):
    must("case PieceOpenness." + direction + " -> " + yaw in placer,
         "outward text yaw for traffic direction " + direction + " must be preserved")

must("type: horizontal_direction" in yaml, "STOP block must have a four-way model facing property")
for facing, rotation in (
    ("north", "rotation: 0,90,0"),
    ("east", None),
    ("south", "rotation: 0,270,0"),
    ("west", "rotation: 0,180,0"),
):
    start = yaml.index("        facing_" + facing + ":")
    end = yaml.find("        facing_", start + 1)
    section = yaml[start:] if end < 0 else yaml[start:end]
    if rotation is None:
        must("entity_renderer:" in section and "rotation:" not in section,
             "east model must preserve the source +X orientation")
    else:
        must(rotation in section, facing + " model must rotate the offset post behind the board")
must("Property<Direction> facingProperty" in placer and "stopModelFacing(trafficDirection)" in placer,
     "the block placer must set the four-way model state")

must("addCutoutsByWorldSide(cutoutsByWorldSide" in clipboard
     and "CutoutStopSignLayout.mergeContiguous(spans)" in clipboard,
     "same-side cutout entries must merge before the STOP anchor is selected")
must("CutoutStopSignLayout.touchesRoad(side, span" in clipboard,
     "only road chunks intersecting an opening may enqueue its sign")
must("Math.addExact(span.max(), 1)" in layout and "Math.subtractExact(span.min(), 1)" in layout,
     "sign anchor must be one block outside the full opening")
must("record Span(int min, int max)" in layout,
     "continuous openings must use their absolute block interval")

must("road.getChunkX(), road.getChunkZ()" in clipboard
     and "road.isPostPopulationFinished()" in clipboard,
     "request owner must be the actual adjacent road parcel")
must("request.roadChunkX() != completedChunk.getX()" in placer
     and "request.roadChunkZ() != completedChunk.getZ()" in placer,
     "road completion must match the owner parcel rather than the sign-anchor chunk")
must("anchorChunkX" in placer
     and "request.world().isChunkLoaded(anchorChunkX, anchorChunkZ)" in placer,
     "after owner completion, only anchor chunk availability should remain")
must("if (isSignBlockOfKind(signBlock, SignKind.STOP))" in placer,
     "successful sign placements must drain the retained request")

must("queueLegacyStopRepair(display)" in placer
     and "pendingLegacyStopRepairs = new ConcurrentHashMap<>()" in placer,
     "saved STOP TextDisplays must be queued for R96-to-R97 migration when their chunk loads")
must("trafficDirectionFromStopFaceYaw(display.getLocation().getYaw())" in placer
     and "processPendingLegacyStopRepairs()" in placer,
     "saved STOP migration must recover the original outward road-facing text direction and wait for CraftEngine readiness")
must("request.recordedY()" in placer
     and "StreetParcel.ROAD_SURFACE_Y + 2" in placer
     and "post.getType() == Material.IRON_BARS" in placer,
     "a migrated saved STOP must end with an iron-bar post and a raised custom board")

print("PASS R97 STOP regressions: texture-copy paths, exact model geometry, physical post, four-way model and road-facing text, merged cutouts and owner-road queue.")
