#!/usr/bin/env python3
"""R81 checks that the exact user-provided R57 minimal silo overlay is active."""
from pathlib import Path
import zipfile
ROOT = Path(__file__).resolve().parents[2]
LAYOUT = (ROOT / "src/main/java/ch/k42/metropolis/grid/urbanGrid/farm/FarmLayout.java").read_text(encoding="utf-8")
PAINTER = (ROOT / "src/main/java/ch/k42/metropolis/grid/urbanGrid/farm/FarmPainter.java").read_text(encoding="utf-8")
POM = (ROOT / "pom.xml").read_text(encoding="utf-8")
OVERLAY = ROOT / "src/main/resources/metropolis/r57-minimal-silo-sources.zip"
EXPECTED = {
    "ch/k42/metropolis/grid/urbanGrid/farm/FarmMissileSilo.java",
    "ch/k42/metropolis/grid/urbanGrid/farm/FarmMissileSiloGeometry.java",
    "ch/k42/metropolis/grid/urbanGrid/farm/MissileSiloCanvas.java",
    "ch/k42/metropolis/grid/urbanGrid/farm/MissileSiloProps.java",
    "ch/k42/metropolis/grid/urbanGrid/farm/MissileSiloShaft.java",
    "ch/k42/metropolis/grid/urbanGrid/farm/MissileSiloTunnels.java",
    "ch/k42/metropolis/grid/urbanGrid/farm/MissileSiloRooms.java",
    "ch/k42/metropolis/grid/urbanGrid/farm/MissileSiloFacility.java",
    "ch/k42/metropolis/grid/urbanGrid/farm/MissileSiloSurface.java",
}
def require(ok, message):
    if not ok: raise SystemExit("FAIL R81 R57 minimal silo audit: " + message)
require("this.planMissileSilo(gy, used);" in LAYOUT, "FarmLayout must invoke the minimal R57 silo planner")
require("this.extra.nextInt(100) >= 4" in LAYOUT and "final int surfaceFootprint = 6" in LAYOUT,
        "R57 planner must preserve its 4% roll and 6x6 chunk surface reservation")
require("new FarmMissileSilo(cx, cz, gy[a][c], this.seed," in LAYOUT,
        "planner must use the requested R57 minimal silo feature")
require("FARM_DEEP" in PAINTER and "deepPaneScan" in PAINTER,
        "FarmPainter must persist and reconnect underground pane/bar seams")
require("maven-antrun-plugin" in POM and "build-helper-maven-plugin" in POM,
        "the source archive must be unpacked and added to the Java compile path")
require(OVERLAY.is_file(), "R57 minimal silo source archive missing")
with zipfile.ZipFile(OVERLAY) as archive:
    names = {name for name in archive.namelist() if name.endswith(".java")}
    sources = {name: archive.read(name).decode("utf-8") for name in names}
require(names == EXPECTED, "archive must contain the exact nine new R57 classes and no legacy silo replacement")

farm_silo = sources["ch/k42/metropolis/grid/urbanGrid/farm/FarmMissileSilo.java"]
geometry = sources["ch/k42/metropolis/grid/urbanGrid/farm/FarmMissileSiloGeometry.java"]
require("FarmMissileSiloGeometry.HALF_FOOTPRINT" in farm_silo,
        "farm parcel must use the silo geometry's declared footprint")
require("return x >= this.cx - 48 && x <= this.cx + 47" in farm_silo,
        "silo must reserve its complete six-by-six-chunk surface plot")
require("painter.deepPaneScan = Math.max" in farm_silo,
        "deep underground panes and bars must be included in seam connection scans")
require("FarmMissileSiloGeometry.paint(" in farm_silo,
        "farm feature must invoke the deterministic chunk-clipped silo painter")
for marker in (
    "HALF_FOOTPRINT = 46",
    "SHAFT_DEPTH = 46",
    "PANE_SCAN_DEPTH = 52",
    "CONTROL_FLOOR = -31",
    "enum Variant { DECOMMISSIONED, LABORATORY, SHELTER }",
    "if (h - 50 < minY) return",
    "facility.paint()",
    "shaft.paint()",
    "surface.structures()",
):
    require(marker in geometry, "current underground silo geometry missing: " + marker)
require(names == EXPECTED, "archive must contain the exact nine new R57 classes and no legacy silo replacement")
for marker in (
    "SHAFT_RADIUS = 20",
    "SHAFT_DEPTH = 82",
    "super(cx - 22, cz - 22, cx + 22, cz + 22)",
    "Eight substantial foundation piers transfer launch-table loads to bedrock.",
    "this.block(p, dx, baseY, dz",
    "for (int y = baseY + 1; y <= baseY + 3; y++)",
    "clampLevels = {baseY + 10, baseY + 25, baseY + 39}",
    "this.paintHoldDownGantry(p, bottom, baseY)",
):
    require(marker in source, "R57 underground missile silo geometry missing: " + marker)
print("PASS R81 R57 minimal silo audit: exact nine-class overlay, 4% placement, 6x6 reserve and deep pane support.")
