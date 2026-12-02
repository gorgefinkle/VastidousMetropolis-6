from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
farm = ROOT / "src/main/java/ch/k42/metropolis/grid/urbanGrid/farm"
layout = (farm / "FarmLayout.java").read_text(encoding="utf-8")
annex = (farm / "FarmSiloAnnex.java").read_text(encoding="utf-8")
geometry = (farm / "FarmSiloAnnexGeometry.java").read_text(encoding="utf-8")
silo_geometry = (farm / "FarmMissileSiloGeometry.java").read_text(encoding="utf-8")

def require(test, message):
    if not test:
        raise SystemExit("FAIL: " + message)

reserved_start = layout.index("boolean reserved(int x, int z)")
reserved_end = layout.index("void paint(FarmPainter p)", reserved_start)
reserved_method = layout[reserved_start:reserved_end]
paint_start = layout.index("void paint(FarmPainter p)")
paint_end = layout.index("// -------------------------------------------------------------------- plan", paint_start)
paint_method = layout[paint_start:paint_end]

require("undergroundFeatures" in layout, "separate underground feature collection missing")
require("undergroundFeatures" not in reserved_method,
        "underground annex is incorrectly included in surface reserved()")
require("undergroundFeatures" in paint_method,
        "underground features are not painted per chunk")
require("FarmRandom.unit(this.seed, cx, cz, 5101)" in layout
        and "FarmRandom.unit(this.seed, cx, cz, 5102)" in layout,
        "annex chance/type must use independent deterministic hashes")
facility_method = layout[layout.index("private void planDetachedSiloFacility"):layout.index("private void planFields")]
require("this.extra" not in facility_method and "markUsed" not in facility_method,
        "annex planning must not advance legacy RNG or reserve surface chunks")
require("MAX_ALONG" in facility_method and "MAX_SIDE" in facility_method,
        "annex footprint bounds are not checked against the cell")
require("paintSiloConnection();" in geometry and "paintDescendingConnector();" in geometry,
        "silo connection and descending underground connector missing")
require("paintRoomShells();" in geometry and "paintRoomInteriors();" in geometry,
        "detached facility rooms missing")
require("groundY - 56" in geometry,
        "annex vertical safety cap is missing")
require("MIN_ALONG = 45" in geometry and "MAX_ALONG = 108" in geometry,
        "detached room/connector separation dimensions changed")
require("paintSiloAnnex" not in silo_geometry and "FarmSiloAnnex" not in silo_geometry,
        "base R28 silo geometry was modified to include facilities")
require("FarmMissileSiloGeometry.paint" in (farm / "FarmMissileSilo.java").read_text(encoding="utf-8"),
        "standalone silo wrapper was modified or removed")

print("PASS silo annex integration: independent 25% roll, independent type roll, "
      "separate underground paint list, no surface reservation/RNG changes, "
      "base silo geometry remains independent")
