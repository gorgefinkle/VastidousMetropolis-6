#!/usr/bin/env python3
"""R96: one-to-one acceptance audit for the updated STOP Blockbench model."""
from __future__ import annotations

import base64
import hashlib
import json
import struct
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]

def read(path: str) -> bytes:
    return (ROOT / path).read_bytes()

def require(condition: bool, message: str) -> None:
    if not condition:
        raise SystemExit("FAIL R96 STOP model: " + message)

source_bytes = read("QA/R96/stop_sign_source.bbmodel")
source_blob = hashlib.sha1(
    b"blob " + str(len(source_bytes)).encode("ascii") + b"\0" + source_bytes
).hexdigest()
require(source_blob == "a0542ded61e2c7082e920918b6379f714520728c",
        "the checked-in source must be byte-for-byte the newly supplied main-branch model")
source = json.loads(source_bytes)
item = json.loads(read(
    "src/main/resources/craftengine/metropolis_signs/assets/metropolis/models/item/stop_sign.json"
))
require(source.get("name") == "stop sign", "source model identity changed")
require(source.get("java_block_version") == "1.21.11", "source Blockbench target changed")
require(len(source.get("elements", [])) == 38, "all 38 source elements must be retained")
require(len(item.get("elements", [])) == len(source["elements"]),
        "the item model must retain every source element in source order")

texture_targets = {
    "iron_bars.png": "src/main/resources/craftengine/metropolis_signs/assets/metropolis/textures/block/stop_sign_iron_bars.png",
    "red_concrete_powder.png": "src/main/resources/craftengine/metropolis_signs/assets/metropolis/textures/block/stop_sign_red_concrete_powder.png",
}
texture_key_by_index = {0: "#frame", 1: "#face"}
expected_textures = {
    "face": "metropolis:block/stop_sign_red_concrete_powder",
    "frame": "metropolis:block/stop_sign_iron_bars",
    "particle": "metropolis:block/stop_sign_red_concrete_powder",
}
require(item.get("textures") == expected_textures,
        "the model must use the source textures, without substituting vanilla variants")

texture_names = {texture.get("name") for texture in source.get("textures", [])}
require(texture_names == set(texture_targets), "source texture inventory changed")
texture_sha256 = {}
for texture in source["textures"]:
    name = texture["name"]
    uri = texture.get("source", "")
    require(uri.startswith("data:image/png;base64,"),
            f"{name} must remain embedded in the source Blockbench file")
    original_png = base64.b64decode(uri.split(",", 1)[1], validate=True)
    emitted_png = read(texture_targets[name])
    require(original_png == emitted_png,
            f"{name} must be extracted byte-for-byte, not resized or recompressed")
    require(emitted_png.startswith(b"\x89PNG\r\n\x1a\n"),
            f"{name} is not a PNG")
    width, height = struct.unpack(">II", emitted_png[16:24])
    require((width, height) == (128, 128),
            f"{name} resolution changed; expected original 128x128")
    texture_sha256[name] = hashlib.sha256(emitted_png).hexdigest()

source_elements = source["elements"]
rendered_elements = item["elements"]
face_count = 0
zero_thickness_count = 0
for index, (original, emitted) in enumerate(zip(source_elements, rendered_elements)):
    require(emitted.get("from") == original.get("from"),
            f"element {index} 'from' coordinates changed")
    require(emitted.get("to") == original.get("to"),
            f"element {index} 'to' coordinates changed")
    if "shade" in original:
        require(emitted.get("shade") == original["shade"],
                f"element {index} shading flag changed")
    require(set(emitted.get("faces", {})) == set(original.get("faces", {})),
            f"element {index} face inventory changed")
    if any(original["from"][axis] == original["to"][axis] for axis in range(3)):
        zero_thickness_count += 1
    for side, original_face in original["faces"].items():
        face_count += 1
        emitted_face = emitted["faces"][side]
        require(emitted_face.get("uv") == original_face.get("uv"),
                f"element {index}/{side} UV coordinates changed")
        expected_texture = texture_key_by_index.get(original_face.get("texture"))
        require(expected_texture is not None,
                f"element {index}/{side} references an unexpected source texture")
        require(emitted_face.get("texture") == expected_texture,
                f"element {index}/{side} mapped to the wrong source texture")
        if "rotation" in original_face:
            require(emitted_face.get("rotation") == original_face["rotation"],
                    f"element {index}/{side} face rotation changed")
        else:
            require("rotation" not in emitted_face,
                    f"element {index}/{side} gained an invented face rotation")

require(face_count == 228, "all 228 source faces must remain")
require(zero_thickness_count == 12,
        "the 12 authored thin-plane elements must be retained, not thickened or dropped")
require(source.get("resolution") == {"width": 16, "height": 16},
        "source UV coordinate basis changed")
require(item.get("ambientocclusion") is False and item.get("gui_light") == "front",
        "item display lighting contract changed")

placer = read(
    "src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/MunicipalSignPlacer.java"
).decode("utf-8")
geometry_source = read(
    "src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/StopSignFaceGeometry.java"
).decode("utf-8")
require("StopSignFaceGeometry.load" in placer
        and "STOP_FACE_GEOMETRY.facePlaneOffsetModelUnits()" in placer
        and "STOP_FACE_GEOMETRY.centerYModelUnits()" in placer
        and "STOP_FACE_GEOMETRY.tangentOffsetModelUnits()" in placer,
        "STOP text overlay must read the packaged model's actual red face plane and centre")
require('"eastfaceindicator".equalsIgnoreCase' in geometry_source
        and '!"#face".equals(east.get("texture").getAsString())' in geometry_source
        and "maxY - minY" in geometry_source,
        "STOP face selection must prefer the authored eastfaceindicator or largest red east-facing face")

# Independently derive the expected text anchor from the exact source asset.
red_east = []
for element in source_elements:
    east = element.get("faces", {}).get("east", {})
    if element.get("color") != 3 or east.get("texture") != 1:
        continue
    width_y = element["to"][1] - element["from"][1]
    width_z = element["to"][2] - element["from"][2]
    if width_y > 0 and width_z > 0:
        red_east.append((width_y * width_z, element))
require(bool(red_east), "source model must retain a red east-facing STOP panel")
_, panel = max(red_east, key=lambda value: value[0])
face_plane_offset = panel["to"][0] - 8.0
face_centre_y = (panel["from"][1] + panel["to"][1]) / 2
face_tangent_offset = (panel["from"][2] + panel["to"][2]) / 2 - 8.0
require(abs(face_plane_offset - 2.5) < 1e-9,
        "current model east-facing red face must sit at model X=10.5 relative to the model centre X=8")
require(abs(face_centre_y - 9.15) < 1e-9,
        "current model red face must retain its authored Y centre")
require(abs(face_tangent_offset) < 1e-9,
        "current model red face must remain centred on the post's Z axis")

group_counts = {}
for element in source_elements:
    color = str(element.get("color"))
    group_counts[color] = group_counts.get(color, 0) + 1
require(group_counts == {"9": 29, "3": 9},
        "expected 29 iron elements and 9 red elements")

print("PASS R96 exact STOP model: 38/38 elements, 228/228 face UVs, original 128x128 textures, 12 authored thin planes, and source-derived text-overlay centre.")
print("Texture SHA-256: " + json.dumps(texture_sha256, sort_keys=True))
