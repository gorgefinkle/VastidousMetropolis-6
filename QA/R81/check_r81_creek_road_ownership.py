#!/usr/bin/env python3
"""R81 regression checks: creek bridges may not manufacture countryside roads."""
from pathlib import Path
ROOT = Path(__file__).resolve().parents[2]
URBAN = (ROOT / "src/main/java/ch/k42/metropolis/grid/urbanGrid/UrbanGrid.java").read_text(encoding="utf-8")

def require(ok, message):
    if not ok:
        raise SystemExit("FAIL R81 creek road ownership audit: " + message)

start = URBAN.index("private java.util.List<int[]> creekApproachPath(")
end = URBAN.index("private boolean hasReciprocalPlannedRoadNeighbour", start)
path = URBAN[start:end]
require("if (!(parcel instanceof RoadParcel || parcel instanceof HighwayParcel)) return null;" in path,
        "creek approach must start on an existing road/highway exactly at the bank")
require("isDissolvedPlannedStreet(x, z)" in path,
        "a Morphomos-dissolved planned street cannot be resurrected for a creek bridge")
require("roadLeadsSomewhere" in path and "hasReciprocalPlannedRoadNeighbour" in path,
        "both bridge landings must be connected public-road topology")
for forbidden in ("creekDryApproachCell(", "new RoadParcel", "MorphomosParcel", "RiverParcel"):
    require(forbidden not in path, "approach search still crosses natural terrain: " + forbidden)
require("Dry creek-bank parcels remain natural terrain" in URBAN,
        "dry creek-bank cells inside a crossing span must not become RoadParcels")
require("morphomosDissolveCandidates.add(cellKey(point[0], point[1]))" not in URBAN,
        "accepted roads must not later be reclaimed as rejected Morphomos candidates")
print("PASS R81 creek road ownership: bridge approaches require existing connected roads; no natural-land paving.")
