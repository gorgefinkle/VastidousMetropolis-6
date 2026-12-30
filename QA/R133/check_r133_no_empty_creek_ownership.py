#!/usr/bin/env python3
"""R133 source-level checks: no no-op owners, bounded creek carrier ownership, and closed district coverage."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]

def read(path):
    return (ROOT / path).read_text(encoding="utf-8")

def method(source, signature):
    start = source.index(signature)
    brace = source.index("{", start)
    depth = 0
    for end in range(brace, len(source)):
        if source[end] == "{":
            depth += 1
        elif source[end] == "}":
            depth -= 1
            if depth == 0:
                return source[start:end + 1]
    raise AssertionError(f"unterminated method: {signature}")

production = ROOT / "src" / "main" / "java"
references = []
for path in production.rglob("*.java"):
    if "EmptyParcel" in path.read_text(encoding="utf-8"):
        references.append(str(path.relative_to(ROOT)))
assert not references, f"EmptyParcel references remain: {references}"
assert not (production / "ch/k42/metropolis/grid/urbanGrid/parcel/EmptyParcel.java").exists()

urban = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/UrbanGrid.java")
district = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/districts/District.java")
reclaim = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/layout/CreekReclaim.java")
sites = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/river/BoundedRiverSites.java")
block_plans = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/districts/BlockPlans.java")

assert "fillUnclaimedDistrictCells" not in district
assert "assertDistrictFullyOwned" in district
assert "new TerrainFallbackParcel(fallbackBase, this.context, this.grid)" in district
assert "terrainFallbacks.add(new Cartesian2D(base.X,base.Y))" in district
assert "parcels.add(terrainOnly)" not in district
assert "explicit EmptyParcel" not in district

normal = method(district, "public void fillDistrict(")
assert normal.index("this.assertDistrictFullyOwned(\"normal\")") < normal.index("this.assignDistrictMembership()")
forced = method(district, "private void fillForcedDistrict(")
assert "this.clearForcedClip();" in forced
assert "this.assertDistrictFullyOwned(\"forced\")" in forced
assert "fillUnclaimedDistrictCells" not in forced

simulate = method(reclaim, "private static Trial simulate(")
assert "promoteEnclosedTwoByTwoRemainders(kind,available,connected,trial)" in simulate
fallback = method(reclaim, "static void promoteEnclosedTwoByTwoRemainders(")
assert "footprintIsEligible(available,x,z,2,2)" in fallback
assert "road(kind[px][pz])" in fallback
assert "connected[px][pz]" in fallback
assert "kind[bx][bz]=3" in fallback
assert "available[bx][bz]=false" in fallback

site_lookup = method(sites, "public synchronized Site planningSiteAt(")
assert "tiles.get(key(tileX,tileZ))" in site_lookup
assert "for(Site site:prepared)" in site_lookup
assert "site.ownsRiverCell(sx,sz)" in site_lookup
assert "sitesCovering(" not in site_lookup
assert "planningPad=Math.max(0,PluginConfig.getBlockSizeMin()+1)" in sites
assert "public synchronized BoundedRiverSegment preparedCarrierAt(" in sites
assert "this.planningSiteAt(chunkX,chunkZ)" in method(sites, "public synchronized BoundedRiverSegment preparedCarrierAt(")

# The exact existing plan remains authoritative. No invented bridge/road exceptions.
separator = method(urban, "private boolean isCommittedRoadSeparator(")
assert "parcel instanceof RoadParcel || parcel instanceof HighwayParcel" in separator
assert "BridgeParcel" not in separator

place_from_plan = method(urban, "private void placeFromPlan(")
assert "planningSiteAt(x,z)" in place_from_plan
assert "R133-CREEK-PLANNING-OWNER-FAIL" in place_from_plan
assert "naturalShoreInsteadOfCarrier" not in place_from_plan

assign = method(urban, "private void assignCreekNaturalGround(")
assert "isCreekPlanningOnlyDryAt(x,z)" in assign
assert "planningSiteAt(x,z)" in assign
assert "R133-CREEK-PLANNING-OWNER-FAIL" in assign

protected = method(urban, "private boolean isProtectedCreekCell(")
assert "layout.kindAt(x,z)==WorldLayout.ZONE" in protected
assert "water.isCreekPlanningOnlyDryAt(x,z)" in protected

block = method(urban, "private boolean fillBlockWhole(")
assert "boolean[][] covered" in block
assert "R133-BLOCK-COVERAGE-FAIL" in block
assert "new EmptyParcel" not in block
assert "creekOrigin" in block

assert "private void auditNoNullParcelOwners()" in urban
# Only an explicitly tagged creek-origin landmark may use its own axis-correct
# reserved outlet as road frontage. Other landmark/building frontage remains city-road-only.
landmark_plan = method(block_plans, "private static List<Placement> plan(")
assert "ClipboardParcel.hasCreekOrigin(chosenLandmark.clipboard)" in landmark_plan
frontage = method(block_plans, "private static boolean everyCellIsRoad(")
assert "layout.creekOutletRingAxisAt(x,z)==requiredOutletAxis" in frontage
assert "allowCreekOriginOutlet" in frontage

assert "this.auditNoNullParcelOwners();" in urban
assert "R133-TILE-OWNERSHIP-FAIL" in urban
assert 'resolve("r124")' in urban
assert 'resolve("r123")' not in urban

print("PASS R133 source audit: no EmptyParcel; under-minimum 2x2 only promotes inside a complete connected road frame; creek-planning dry cells retain their carrier; tile/district ownership fails closed.")
