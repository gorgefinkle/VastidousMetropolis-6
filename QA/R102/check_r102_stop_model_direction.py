#!/usr/bin/env python3
"""Verify STOP model direction using CraftEngine's actual Euler-to-quaternion order."""
from __future__ import annotations

import math
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]


def read(path: str) -> str:
    return (ROOT / path).read_text(encoding="utf-8")


def require(ok: bool, message: str) -> None:
    if not ok:
        raise SystemExit("FAIL STOP model orientation: " + message)


def rotate_local_x(rotation: tuple[float, float, float]) -> tuple[float, float, float]:
    # CraftEngine ConfigValue.getAsQuaternion() calls
    # QuaternionUtils.toQuaternionf(radians(value[2]), radians(value[1]), radians(value[0])).
    roll, pitch, yaw = map(math.radians, rotation)
    cy, sy = math.cos(yaw / 2), math.sin(yaw / 2)
    cp, sp = math.cos(pitch / 2), math.sin(pitch / 2)
    cr, sr = math.cos(roll / 2), math.sin(roll / 2)
    w = cy * cp * cr + sy * sp * sr
    qx = cy * cp * sr - sy * sp * cr
    qy = sy * cp * sr + cy * sp * cr
    qz = sy * cp * cr - cy * sp * sr

    # q * (1,0,0) * conjugate(q), with no dependency on a graphics library.
    vx = w * w + qx * qx - qy * qy - qz * qz
    vy = 2 * (qx * qy + w * qz)
    vz = 2 * (qx * qz - w * qy)
    return vx, vy, vz


yaml = read("src/main/resources/craftengine/metropolis_signs/configuration/blocks/municipal_signs.yml")
placer = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/MunicipalSignPlacer.java")

sections = {}
for facing in ("north", "east", "south", "west"):
    start = yaml.index("        facing_" + facing + ":")
    end = yaml.find("        facing_", start + len("        facing_"))
    section = yaml[start:] if end < 0 else yaml[start:end]
    match = re.search(r"^\s*rotation:\s*([0-9.+-]+),([0-9.+-]+),([0-9.+-]+)\s*$", section, re.MULTILINE)
    rotation = (0.0, 0.0, 0.0) if match is None else tuple(map(float, match.groups()))
    sections[facing] = rotation

expected = {
    "north": (0.0, 0.0, -1.0),
    "east": (1.0, 0.0, 0.0),
    "south": (0.0, 0.0, 1.0),
    "west": (-1.0, 0.0, 0.0),
}
for facing, wanted in expected.items():
    actual = rotate_local_x(sections[facing])
    require(all(abs(a - b) < 1e-5 for a, b in zip(actual, wanted)),
            f"facing_{facing} rotates model local +X to {actual}, expected {wanted}")

for traffic, model_facing in (("N", "SOUTH"), ("E", "WEST"), ("S", "NORTH"), ("W", "EAST")):
    require(f"case PieceOpenness.{traffic} -> Direction.{model_facing}" in placer,
            f"traffic {traffic} must put the STOP board face toward the opposing road direction")

require("stopLabelFace(blockLocation, trafficDirection)" in placer
        and "stopLabelRenderOrigin(block.getLocation(), trafficDirection)" in placer
        and "positionMatches" in placer
        and "hasTransparentShadowlessAppearance(label)" in placer,
        "STOP label repair must verify its actual world position and appearance, not only yaw and line width")
require("cutoutStop ? PieceOpenness.opposite(trafficDirection) : trafficDirection" in placer,
        "cutout and highway-approach STOP text paths must retain their respective correct yaw rules")

print("PASS STOP model orientation: all four CraftEngine appearances, traffic mapping and stale-label position repair.")
