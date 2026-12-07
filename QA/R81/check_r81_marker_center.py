#!/usr/bin/env python3
"""R81 checks that POS marker block visuals are centred on their positional block."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SERVICE = (ROOT / "src/main/java/ch/k42/metropolis/commands/PlotworldSelectionMarkerService.java").read_text(encoding="utf-8")

def require(ok: bool, message: str) -> None:
    if not ok:
        raise SystemExit("FAIL R81 marker-centering audit: " + message)

require("new Location(world, position.x, position.y, position.z)" in SERVICE,
        "BlockDisplay must be spawned at the selected block's lower-corner origin")
require("new Location(world,\n                position.x + 0.5d, position.y + 0.5d, position.z + 0.5d)" in SERVICE,
        "Interaction hitbox must remain centred in the selected block")
require("final float displayScale = 0.36f" in SERVICE
        and "final float displayInset = (1.0f - displayScale) * 0.5f" in SERVICE,
        "the display's inset must exactly centre the scaled unit block")
require("new Vector3f(displayInset, displayInset, displayInset)" in SERVICE
        and "new Vector3f(displayScale, displayScale, displayScale)" in SERVICE,
        "all three axes must use the same centred inset and scale")
require("marker.visual.teleport(new Location(world, x, y, z))" in SERVICE,
        "moving a marker must re-anchor the display at the selected block origin")
require("visual.teleport(visualOrigin)" in SERVICE,
        "existing marker entities must be corrected when resolved after upgrade")
require("marker.interaction.teleport(hitboxCenter)" in SERVICE,
        "the clickable interaction must remain at the positional block centre")
print("PASS R81 marker-centering audit: visible block centred; interaction hitbox centred; legacy markers re-anchored.")
