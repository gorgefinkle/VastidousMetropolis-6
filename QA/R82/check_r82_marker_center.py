#!/usr/bin/env python3
"""R82 POS marker entity and visual are both centred in their positional block."""
from pathlib import Path
ROOT=Path(__file__).resolve().parents[2]
S=(ROOT/"src/main/java/ch/k42/metropolis/commands/PlotworldSelectionMarkerService.java").read_text(encoding="utf-8")
def require(ok,msg):
    if not ok: raise SystemExit("FAIL R82 marker-centering audit: "+msg)
require("world.spawn(hitboxCenter, BlockDisplay.class)" in S,"BlockDisplay must be spawned at block centre")
require("world.spawn(hitboxCenter, Interaction.class)" in S,"Interaction must be spawned at block centre")
require("new Vector3f(-displayScale / 2f,\n                -displayScale / 2f, -displayScale / 2f)" in S,"visual cube transform must be centred around entity origin")
require("marker.visual.teleport(hitboxCenter)" in S,"moving marker must keep visual at block centre")
require("marker.interaction.teleport(hitboxCenter)" in S,"moving marker must keep interaction at block centre")
require("visual.teleport(visualCenter)" in S,"legacy visual entity must be migrated to block centre")
print("PASS R82 marker-centering audit: entity origins and visible cube are centred in the positional block.")
