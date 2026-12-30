#!/usr/bin/env python3
"""R132 source-level regression guard for district ownership and creek clearance."""
from pathlib import Path
ROOT = Path(__file__).resolve().parents[2]

def read(path):
    return (ROOT / path).read_text(encoding="utf-8")

def method(source, signature):
    start = source.index(signature)
    brace = source.index("{", start)
    depth = 0
    for end in range(brace, len(source)):
        if source[end] == "{": depth += 1
        elif source[end] == "}":
            depth -= 1
            if depth == 0: return source[start:end + 1]
    raise AssertionError(f"unterminated method: {signature}")

urban = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/UrbanGrid.java")
district = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/districts/District.java")
sites = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/river/BoundedRiverSites.java")
capacity = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/CreekFrameCapacity.java")
handoff = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/river/BoundedRiverDryHandoff.java")

place = method(urban, "private boolean placeCityBlocks(")
assert "[R132-DISTRICT-RETAINED]" in place
assert "DISTRICT_SUPPRESSED_UNWRAPPED" not in place
assert "this.rejectedActiveCreekBlocks.add(originalBlock)" in place
assert "this.districtSet.add(district)" in place
assert "if (creekSensitive && !originalWrapped && !adjusted)" in place
assert "continue;" not in place[place.index("[R132-DISTRICT-RETAINED]"):place.index("WorldLayout.Rect block=")]
assert "hasAcceptedCreekDistrictWrapper" not in urban
assert "Final safety gate: no creek-sensitive District" not in urban

sliver = method(urban, "private void assignCreekNaturalGround(")
assert "district.fillDistrict()" not in sliver
assert "new District()" not in sliver
assert "this.placeCreekAt(x, z)" in sliver
assert "TerrainFallbackParcel" in sliver
assert "[METROPOLIS-CREEK-SLIVER-RING-TERRAIN]" in sliver
# FARM-preferred ZONE shoulders must remain Morphomos FARM, not become thin
# terrain-fallback strips alongside the creek.
assert "ringContext != ContextType.FARM" in sliver
assert "ringContext == ContextType.FARM" in sliver
assert "ContextType.FARM, this, this.creekNaturalFarmGround" in sliver

# Resolved creek banks must remain owned by their original carrier. The
# ownership state changes from DRY_CANDIDATE to VEGETATED_BANK at resolution;
# dropping that final state is what made WaterField fall through to ZONE.
site_lookup = method(sites, "public boolean ownsRiverCell(")
assert "isCreekOwnedCell(ownership.at(x,z))" in site_lookup
owner_policy = method(sites, "static boolean isCreekOwnedCell(")
for token in ("Owner.WATER", "Owner.PARK_BRIDGE", "Owner.DRY_CANDIDATE", "Owner.VEGETATED_BANK"):
    assert token in owner_policy
reserved = method(sites, "public synchronized boolean reservedBankAt(")
assert "s.ownsRiverCell(x,z)" in reserved
carrier = method(sites, "public synchronized BoundedRiverSegment preparedCarrierAt(")
assert "site.ownsRiverCell(chunkX,chunkZ)" in carrier
install = method(urban, "private static void installCreeks(")
assert "return sites.reservedBankAt(x,z)" in install
assert "return sites.preparedCarrierAt(x,z)" in install

register = method(urban, "private void registerBoundedRivers(")
assert "isProtectedBoundedOwner(this.resolvedBoundedOwner(site,px,pz))" in register
assert "site.ownsRiverCell(px,pz)" not in register
resolved = method(urban, "private BoundedRiverOwnershipPlan.Owner resolvedBoundedOwner(")
for token in ("BoundedRiverDryHandoff.resolveCell", "layout.kindAt(x,z)", "dissolvedAt"):
    assert token in resolved

clearance = method(urban, "public boolean hasCreekBankContact(")
assert "hasUnseparatedProtectedContact" in clearance
assert "this::isProtectedCreekCell" in clearance
assert "this::isCommittedRoadSeparator" in clearance
protected = method(urban, "private boolean isProtectedBoundedOwner(")
for token in ("Owner.WATER", "Owner.RECEIVING_WATER", "Owner.PARK_BRIDGE", "Owner.VEGETATED_BANK"):
    assert token in protected

block = method(urban, "private boolean fillBlockWhole(")
assert "this.hasCreekBankContact(p)" in block
assert "new EmptyParcel" in block
assert "blockPlacements" in block

candidate = method(district, "private ClipboardParcel placeRandomRec(")
assert candidate.index("this.grid.hasCreekBankContact(p)") < candidate.index("boolean hardBlockApplies")
assert "clips.remove(chosenIndex)" in candidate
normal = method(district, "public void fillDistrict(")
assert "fillUnclaimedDistrictCells()" in normal
assert "[R131-CREEK-SCHEMATIC-REJECTED]" not in normal
assert "[DISTRICT-FOOTPRINT-REJECTED]" in normal
assert normal.index("[DISTRICT-FOOTPRINT-REJECTED]") < normal.index("this.host.fillParcels")
fits = method(district, "private boolean fitsDistrict(")
for token in ("this.base != null", "this.size != null", "p.getChunkX() >= this.base.X",
              "p.getChunkZ() >= this.base.Y", "this.base.X + this.size.X",
              "this.base.Y + this.size.Y"):
    assert token in fits
forced = method(district, "private void fillForcedDistrict(")
assert "fillUnclaimedDistrictCells()" in forced
assert "[R131-CREEK-SCHEMATIC-REJECTED]" not in forced
assert "if (!fitsDistrict(parcel))" in forced
assert forced.index("if (!fitsDistrict(parcel))") < forced.index("this.host.fillParcels")
extra_cut = method(district, "private boolean checkExtraCut(")
assert "if (!fitsDistrict(whole))" in extra_cut
assert extra_cut.index("if (!fitsDistrict(whole))") < extra_cut.index("this.host.fillParcels")
owners = method(district, "private void fillUnclaimedDistrictCells(")
assert "new EmptyParcel" in owners and "this.host.getParcel(x,z) == null" in owners

populate = method(urban, "public void populate(Chunk chunk)")
assert "No parcel owns generated chunk" in populate
policy = method(capacity, "public static boolean hasUnseparatedProtectedContact(")
assert "protectedCell.isProtected(midX,midZ)" in policy
assert "protectedCell.isProtected(bankX,bankZ)" in policy
assert "roadCell.isRoad(midX,midZ)" in policy
assert "for (int x = baseX; x < baseX + sizeX; x++)" in policy
assert "root.X" not in policy and "root.Y" not in policy
terminal = method(district, "private void fillRemainingWithFiller(")
assert "this.grid.hasCreekBankContact(terrainOnly)" in terminal
fast = method(district, "private void fastPartition(")
assert "this.grid.hasCreekBankContact(parcel)" in fast
forced = method(district, "private void fillForcedDistrict(")
assert "this.grid.hasCreekBankContact(parcel)" in forced
assert "WorldLayouts.forSeed(this.generator.getWorldSeed())" in method(urban, "private boolean isProtectedCreekCell(")
resolved_owner = method(urban, "private BoundedRiverOwnershipPlan.Owner resolvedBoundedOwner(")
assert "if (layout == null) return original;" in resolved_owner
assert "this.prepareBoundedOwnershipPlan(layout)" in method(urban, "private boolean placeCityBlocks(")
planned_use = method(handoff, "public static DryUse plannedUse(")
assert "kind == WorldLayout.BLOCK" in planned_use
assert "kind == WorldLayout.ZONE" not in planned_use
assert "kind == WorldLayout.STREET || kind == WorldLayout.LANE" in planned_use
print("PASS R132: creek banks in non-district ZONE cells remain river-owned; ZONE fallback is terrain-only; district commits stay in their owning rectangles.")
