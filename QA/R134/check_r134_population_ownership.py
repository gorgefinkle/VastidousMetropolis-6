#!/usr/bin/env python3
"""Fail-closed source audit for R134 population ownership and creek shore resolution."""
from pathlib import Path
ROOT=Path(__file__).resolve().parents[2]
def source(path): return (ROOT/path).read_text(encoding="utf-8")
def method(text,declaration):
    start=text.find(declaration)
    if start<0: raise AssertionError(f"Missing method: {declaration}")
    brace=text.find("{",start); depth=0
    for i in range(brace,len(text)):
        if text[i]=="{": depth+=1
        elif text[i]=="}":
            depth-=1
            if depth==0: return text[start:i+1]
    raise AssertionError(f"Unclosed method: {declaration}")
d=source("src/main/java/ch/k42/metropolis/grid/urbanGrid/districts/District.java")
b=source("src/main/java/ch/k42/metropolis/grid/urbanGrid/districts/BlockPlans.java")
u=source("src/main/java/ch/k42/metropolis/grid/urbanGrid/UrbanGrid.java")
assert "EmptyParcel" not in d+b+u
assert "private boolean placementPlanningOnly = false;" in d
assert "void setPlacementPlanningOnly(boolean value)" in d
fill=method(d,"public void fillDistrict()")
assert 'if (finalized && !this.placementPlanningOnly)' in fill
assert 'this.assertDistrictFullyOwned("normal")' in fill
assert "this.assignDistrictMembership()" in fill
bp=method(b,"private static List<Placement> plan(")
assert "whole.setPlacementPlanningOnly(true);" in bp
cand=method(d,"private ClipboardParcel placeRandomRec(")
assert "this.diagnosticCreekCandidateRejected++;" in cand
assert "[R132-CREEK-CANDIDATE-REJECTED]" not in cand
fallback=method(d,"private void fillRemainingWithFiller(")
assert "this.diagnosticCreekTerrainFallbackRejected++;" in fallback
sep=method(u,"private boolean isCommittedRoadSeparator(")
assert "WorldLayout.LANE" in sep and "WorldLayout.STREET" in sep
assert "dissolvedAt(x, z)" in sep
assert "parcel instanceof RoadParcel || parcel instanceof HighwayParcel" in sep
assert "BridgeParcel" not in sep
near=method(u,"private ShoreSelection nearestShoreSelection(")
for term in ("water.zoneKind(sx,sz)","sites.planningSiteAt(sx,sz)","sites.siteAt(sx,sz)",
             "WaterField.Kind.OCEAN","WaterField.Kind.RIVER","WaterField.Kind.CREEK"):
    assert term in near, term
place=method(u,"private void placeFromPlan()")
assert "this.nearestShoreSelection(water,x,z)" in place
assert "sites.planningSiteAt(x,z)" in place
assert "[R133-CREEK-PLANNING-OWNER-FAIL]" in place
assert "[R134-CREEK-SHORE-CARRIER-FAIL]" in place
reg=method(u,"private void registerBoundedRivers()")
assert "SHORE_REACH" in reg and "siteProvider.prepareForChunkArea" in reg
assert "siteProvider.sitesCovering(tileX,tileZ)" in reg
assert "nearbySites.values()" in reg
print("R134 population ownership and creek shore source audit passed.")
