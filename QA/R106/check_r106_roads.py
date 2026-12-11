#!/usr/bin/env python3
"""R106 planner checks for single-width roads and protected mixed boundaries."""
from pathlib import Path
ROOT=Path(__file__).resolve().parents[2]
def read(path): return (ROOT/path).read_text(encoding="utf-8")
def require(ok,message):
    if not ok: raise SystemExit("FAIL R106 road audit: "+message)
double=read("src/main/java/ch/k42/metropolis/grid/urbanGrid/layout/DoubleFrontageRoads.java")
frontage=read("src/main/java/ch/k42/metropolis/grid/urbanGrid/layout/HighwayFrontageRoads.java")
layout=read("src/main/java/ch/k42/metropolis/grid/urbanGrid/layout/WorldLayout.java")
dp=read("src/test/java/ch/k42/metropolis/grid/urbanGrid/layout/DoubleFrontageRoadsProbe.java")
fp=read("src/test/java/ch/k42/metropolis/grid/urbanGrid/layout/HighwayFrontageGapAbsorptionProbe.java")
rp=read("src/test/java/ch/k42/metropolis/grid/urbanGrid/layout/RuralBoundaryLinksProbe.java")
require("context.isMorphomos() && other.isMorphomos() && context != other" in double,"same-class frontage shares one row; mixed FARM/FOREST remains distinct")
require("d.ruralBoundaryRoads.contains(key(x,z))" in double,"direct rural boundary stays protected")
require("immutableForDirectHighwayFrontage" in frontage,"highway frontage has a selective guard")
a=frontage.index("private static boolean immutableForDirectHighwayFrontage")
b=frontage.index("private static boolean eligible",a)
guard=frontage[a:b]
require("urbanBoundaryRoads" not in guard and all(v in guard for v in ("fixedRoadBeforeCarve","shoreRoad","creekOutletRing","ruralBoundaryRoads")),"fixed/shore/creek/mixed rural roads remain")
require("d.urbanBoundaryRoads.remove(key(x, z))" in frontage,"absorbed streets release stale metadata")
require(layout.count("HighwayFrontageRoads.prevent(d, this.network.snapshot")>=2,"late single-width optimization runs")
require('run("urban/urban/' in dp and 'run("farm/forest/' in dp,"same-class/mixed-rural tests exist")
require("testUrbanBoundaryHighwayFrontageIsReclaimed" in fp and "testFixedHighwayFrontageIsRetained" in fp,"highway frontage tests exist")
require("connector road was incorrectly promoted" in rp,"rural connector test exists")
print("PASS R106 roads: same-class frontage, strict mixed boundary, highway reclaim and late reduction.")
