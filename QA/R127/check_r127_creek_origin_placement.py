#!/usr/bin/env python3
"""R127 source audit: creek origins must be valid, city-selected and route-fit."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]

def read(path):
    return (ROOT / path).read_text(encoding="utf-8")

def method(source, signature):
    start = source.index(signature)
    brace = source.index("{", start)
    depth = 0
    for i in range(brace, len(source)):
        if source[i] == "{":
            depth += 1
        elif source[i] == "}":
            depth -= 1
            if depth == 0:
                return source[brace + 1:i]
    raise AssertionError("unterminated method: " + signature)

sites = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/river/BoundedRiverSites.java")
city = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/river/CreekCityOriginPolicy.java")
fit = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/river/CreekSitePlacementPolicy.java")
route_fit = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/river/CreekRouteDistrictFitPolicy.java")
urban = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/UrbanGrid.java")
layout = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/layout/WorldLayout.java")
water = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/layout/WaterField.java")
river_config = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/river/RiverConfig.java")
plugin_config = read("src/main/java/ch/k42/metropolis/plugin/PluginConfig.java")
config = read("src/main/resources/config.yml")
pom = read("pom.xml")
plugin = read("src/main/resources/plugin.yml")

derive = method(sites, "private Site deriveCandidate(")
assert "rawProposalBudget" in derive and "fullCheckBudget" in derive
assert derive.index("rules.zoneAllows(") < derive.index("fullChecks++")
assert "for(ClipboardParcel.CreekOrigin origin:origins)" in derive
assert "origins.get(0)" not in derive
assert "getEffectiveCreekMaxTraceChunks()" in derive
assert "getEffectiveCreekMaxTraceChunks()" in river_config
assert "CREEK_MAX_TRACE_LIMIT_CHUNKS = 208" in river_config
assert "parallelHighwayClearanceChunks(river)" in derive
assert "hasParallelDistrictClearance(" in derive
assert "hasMinimumParkHighwayClearance(" in derive
assert "nextInt(100)" not in derive, "chance must not be rolled per host tile"
assert "return bestSite;" in derive

accept = method(sites, "public synchronized Site acceptedSite(")
assert "cityWinnerAndChanceAllows(x,z,choice)" in accept
assert "isSpacingWinner(" in accept, "the hard cross-city berth must remain"
eligibility = method(sites, "private boolean cityWinnerAndChanceAllows(")
assert "isCityWinner(tileX,tileZ,site)" in eligibility
assert "acceptsCity(seed,chanceKey" in eligibility
spacing = method(sites, "private boolean isSpacingWinner(")
assert "cityWinnerAndChanceAllows(otherTileX,otherTileZ,other)" in spacing
assert "cityWinnerAndChanceAllows(otherX,otherZ,other)" in accept

winner = method(sites, "private boolean isCityWinner(")
assert "other.placementQuality" in winner and "other.placementTieRank" in winner
assert "CreekCityOriginPolicy.winnerTileKey(cityKey,ck,qk,rk,tk)" in winner

assert "requiredParallelDistrictClearance" in fit
assert "minimumParkClearanceChunks" in fit
assert "Math.min(parkClearanceChunks, minimumParkClearanceChunks)" in fit
assert "parallelMask" in route_fit
assert "BoundedHighwayAxis.NORTH_SOUTH" in route_fit
assert "BoundedHighwayAxis.EAST_WEST" in route_fit
assert "AdditionalRoadAxis" in route_fit
assert "plannedBoundaryStreetAxisAtIgnoringWater" in layout

rules = method(urban, "public static BoundedRiverSites boundedSitesFor(")
assert "CreekRouteDistrictFitPolicy" in rules and ".minimumParallelClearance(" in rules
assert "layout::plannedBoundaryStreetAxisAtIgnoringWater" in rules
assert "creekRouteHighwayRects" in rules
assert "LandmarkZoneRule.allowsFootprint" in rules
park = method(rules, "public boolean parkAndRingAvailable(")
assert "LandmarkZoneRule.allowsFootprint" not in park, "zoning belongs in the prefilter, not the full-check budget"

interfluve = method(water, "private boolean computeNaturalInterfluve(")
assert interfluve.index("baseZoneKind(x,z)") < interfluve.index("nearestBaseWater(")
assert "if(leftBase[0]!=2&&rightBase[0]!=2) continue;" in interfluve
assert interfluve.index("if(leftBase[0]!=2&&rightBase[0]!=2) continue;") < interfluve.index("current.reservedBankAt(x,z)")
assert "current.protectedDryParkAt(x,z)" in interfluve
assert interfluve.index("current.reservedBankAt(x,z)") < interfluve.index("current.protectedDryParkAt(x,z)")
assert "interfluveOwnerAt(" not in water

assert "creekSiteChancePercent = 45" in river_config
assert "creekSiteAttempts = 36" in river_config
assert "if (creekChance == 20)" in plugin_config
assert "creekChance = 45" in plugin_config
assert "if (creekAttempts == 24)" in plugin_config
assert "creekAttempts = 36" in plugin_config
assert "creekSiteChancePercent: 45" in config
assert "creekSiteAttempts: 36" in config
assert any(f"<version>R{revision}</version>" in pom for revision in (127, 128, 129, 130, 131, 132, 133, 134))
assert any(f"<finalName>Metropolis_R{revision}_DEV</finalName>" in pom for revision in (127, 128, 129, 130, 131, 132, 133, 134))
assert any(f"version: R{revision}" in plugin for revision in (127, 128, 129, 130, 131, 132, 133, 134))

print("R127 creek-origin placement audit: PASS")
