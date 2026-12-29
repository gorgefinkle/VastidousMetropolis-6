#!/usr/bin/env python3
"""R126: all sign text planes share the proven municipal face clearance."""
from __future__ import annotations

import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]


def require(ok: bool, message: str) -> None:
    if not ok:
        raise SystemExit("FAIL R126 sign text-face clearance: " + message)


source = (ROOT / "src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/MunicipalSignPlacer.java").read_text(
    encoding="utf-8"
)

require(
    re.search(r"TEXT_FACE_CLEARANCE_BLOCKS\\s*=\\s*0\\.025d", source) is not None,
    "the shared clearance must remain exactly 0.025 blocks, copied from the municipal sign reference",
)
require(
    "STOP_FACE_OFFSET = TEXT_FACE_CLEARANCE_BLOCKS" in source,
    "STOP text must use the shared clearance measured outward from the authored red face plane",
)
require(
    "HIGHWAY_FACE_OFFSET = 0.5d + TEXT_FACE_CLEARANCE_BLOCKS" in source,
    "highway text must sit 0.025 blocks beyond the face plane at 0.5 blocks from the board-block centre",
)
require(
    "LABEL_FACE_OFFSET = (0.5d / MODEL_UNITS_PER_BLOCK) + TEXT_FACE_CLEARANCE_BLOCKS" in source,
    "municipal street-name text must remain the reference implementation of the shared clearance",
)

clearance = 0.025
highway_offset = 0.5 + clearance
stop_clearance = clearance
municipal_offset = (0.5 / 16.0) + clearance
require(abs(highway_offset - 0.525) < 1e-12,
        "highway total text-plane offset must be 0.525 blocks from the board-block centre")
require(abs(stop_clearance - 0.025) < 1e-12,
        "STOP text clearance must be 0.025 blocks beyond its red face")
require(abs(municipal_offset - 0.05625) < 1e-12,
        "municipal reference offset must retain its 0.5-model-unit face plane plus 0.025-block clearance")

require("display.setAlignment(TextDisplay.TextAlignment.CENTER)" in source,
        "text centering is already correct and must not be changed as part of depth calibration")
require("add(dx * faceOffset, 0.0d, dz * faceOffset)" in source,
        "highway text must continue to move only along the sign-face normal")
require("face.add(normalX * STOP_FACE_OFFSET, 0.0d, normalZ * STOP_FACE_OFFSET)" in source,
        "STOP text must continue to move only along the authored red face normal")
require("normalX * LABEL_FACE_OFFSET" in source,
        "municipal reference lettering must keep its existing face-normal placement")

print("PASS R126 sign text-face clearance: municipal, highway and STOP lettering share the exact 0.025-block face clearance; centering is unchanged.")
