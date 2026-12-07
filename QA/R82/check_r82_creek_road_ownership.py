#!/usr/bin/env python3
"""R82 creek bridge landings are existing streets only; no artificial shore roads."""
from pathlib import Path
ROOT=Path(__file__).resolve().parents[2]
U=(ROOT/"src/main/java/ch/k42/metropolis/grid/urbanGrid/UrbanGrid.java").read_text(encoding="utf-8")
def require(ok,msg):
    if not ok: raise SystemExit("FAIL R82 creek ownership audit: "+msg)
a=U.index("private java.util.List<int[]> creekApproachPath(")
b=U.index("private boolean hasReciprocalPlannedRoadNeighbour(",a)
path=U[a:b]
require("parcel instanceof RoadParcel" in path,"landing must be an existing RoadParcel")
require("parcel instanceof HighwayParcel" not in path,"highways are not bridge landing cells")
require("isDissolvedPlannedStreet(x, z)" in path,"Morphomos-dissolved roads may not be resurrected")
require("creekRoadCells.contains(key)" in path and "creekPerimeterCells.contains(key)" in path,
        "creek-owned route/perimeter roads may not be re-used as independent bridge approaches")
require("hasAdjacentHighway(x, z)" in path,"highway-adjacent landings must be rejected to avoid parallel/doubled roads")
require("this.setParcel(point[0], point[1]" not in U,"crossing must not convert null/Morphomos/River cells into RoadParcels")
require("No dry terrain is reserved, rewritten or newly painted for this bridge." in U,
        "bridge transaction must retain existing dry-bank terrain")
print("PASS R82 creek ownership audit: existing ordinary-road landings only; no artificial shore routes or doubled highway approaches.")
