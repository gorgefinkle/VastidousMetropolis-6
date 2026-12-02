#!/usr/bin/env python3
"""Source-level guardrails for the abandoned silo replacement."""

from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
GEOMETRY = (ROOT / "src/main/java/ch/k42/metropolis/grid/urbanGrid/farm/FarmMissileSiloGeometry.java").read_text(encoding="utf-8")
LAYOUT = (ROOT / "src/main/java/ch/k42/metropolis/grid/urbanGrid/farm/FarmLayout.java").read_text(encoding="utf-8")
FEATURE = (ROOT / "src/main/java/ch/k42/metropolis/grid/urbanGrid/farm/FarmMissileSilo.java").read_text(encoding="utf-8")

# The obsolete rocket/military compound is removed, not layered under a new skin.
for forbidden in (
    "paintRocket(", "paintHoldDownGantry(", "paintPerimeterFence(",
    "paintSurfaceApronAndGrating(", "paintConcealedSurfaceAccess(",
    "paintEightGalleryLevels(", "paintControlCentre(",
):
    assert forbidden not in GEOMETRY, f"rejected legacy silo method remains: {forbidden}"

# Monumental segmented closure and four independently deterministic states.
assert "paintMonumentalHatch()" in GEOMETRY
assert "hatchPanelOpen" in GEOMETRY
assert "hatchStateFor" in GEOMETRY
assert "case 1: return sector == 0" in GEOMETRY
assert "case 2: return sector == 0 || sector == 2 || sector == 4 || sector == 6" in GEOMETRY
assert "case 3: return sector == 1 || sector == 2 || sector == 5" in GEOMETRY

# Surface remains passive: there is no road painter, vehicle gate, fence, or apron.
assert "paintRoad" not in GEOMETRY
assert "paintPerimeterFence" not in GEOMETRY
assert "paintSurfaceApron" not in GEOMETRY
assert "FENCE_GATE" not in GEOMETRY
assert "GRAVEL" not in GEOMETRY
assert "GRASS_PATH" not in GEOMETRY

# A facility is a separate underground structure with a roofed connector,
# an outer blast door, a second security leaf, and the required lived-in rooms.
for required in (
    "paintConnectingPassage()", "paintFacilityShell()", "paintFacilityPartitions()",
    "paintFacilityDoors()", "paintFacilityFurniture()", "paintCentralRoom()",
    "paintDirectorsRoom()", "paintMessHall()", "paintLivingQuarters()",
    "paintLaboratory()", "paintShelterClinic()", "paintFloodedWing()",
):
    assert required in GEOMETRY, f"missing silo facility component: {required}"

assert "LABORATORY" in GEOMETRY and "FALLOUT_SHELTER" in GEOMETRY
assert "FLOODED" in GEOMETRY and "NONE" in GEOMETRY

# Preserve the original rare 6x6 surface reservation. The optional facility
# roll uses the independent 'extra' stream; field layout still uses 'r'.
silo_start = LAYOUT.index("private void planMissileSilo(")
silo_end = LAYOUT.index("private void planFields(", silo_start)
silo_plan = LAYOUT[silo_start:silo_end]
assert "final int footprint = 6;" in silo_plan
assert "this.rectFree(gy, used, a, a + footprint - 1, c, c + footprint - 1)" in silo_plan
assert "this.markUsed(used, a, a + footprint - 1, c, c + footprint - 1)" in silo_plan
assert "int facilityRoll = this.extra.nextInt(100);" in silo_plan
assert "int variant = facilityRoll < 27 ? 0" in silo_plan
assert "facilityRoll < 69 ? 2 : 3" in silo_plan
assert "this.planFields(r, gy, used);" in LAYOUT
assert "new FarmMissileSilo(cx, cz, gy[a][c], this.seed, variant)" in silo_plan
assert "HALF_FOOTPRINT = 46" in GEOMETRY
assert "HALF_FOOTPRINT = FarmMissileSiloGeometry.HALF_FOOTPRINT" in FEATURE

print("PASS: rejected silo geometry removed; road-free hatch, optional detached facility and original surface reservation retained.")
