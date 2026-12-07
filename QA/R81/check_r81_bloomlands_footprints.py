#!/usr/bin/env python3
"""R81 source contract: Bloomlands trees preflight all blocks before chunk-sliced writes."""
from pathlib import Path
ROOT = Path(__file__).resolve().parents[2]
BLOOM = (ROOT / "src/main/java/ch/k42/metropolis/grid/urbanGrid/forest/BloomUnderstoryGeometry.java").read_text(encoding="utf-8")
COMPANION = (ROOT / "src/main/java/ch/k42/metropolis/grid/urbanGrid/forest/CompanionTreeGeometry.java").read_text(encoding="utf-8")
ECOLOGY = (ROOT / "src/main/java/ch/k42/metropolis/grid/urbanGrid/forest/BiomeEcology.java").read_text(encoding="utf-8")
def require(ok, message):
    if not ok: raise SystemExit("FAIL R81 Bloomlands footprint audit: " + message)
require("boolean flush()" in BLOOM and "if (!valid || voxels.isEmpty()) return false" in BLOOM,
        "understory geometry must validate before any sink writes")
require("!terrain.allows(x,z) || !terrain.allowsY(y)" in BLOOM,
        "understory footprint must reject any non-Bloomlands or out-of-height voxel")
require("boolean flush(Sink target)" in COMPANION and "if (!valid || vox.isEmpty()) return false" in COMPANION,
        "companion geometry must validate before any sink writes")
require("!land.allows(x,z) || !land.allowsY(y)" in COMPANION,
        "companion footprint must reject any non-Bloomlands or out-of-height voxel")
require("site.bloomlands(wild,x,z,worldSeed)" in ECOLOGY,
        "companion tree footprint must use the canonical Bloomlands picker per voxel")
require("site.bloomlands(wild, x, z, worldSeed)" in ECOLOGY,
        "understory tree footprint must use the canonical Bloomlands picker per voxel")
print("PASS R81 Bloomlands footprint audit: complete structure accepted or rejected before any chunk slice is written.")
