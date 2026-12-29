#!/usr/bin/env python3
"""R130 source gate: no creek-sensitive District may place schematics without a full road wrapper."""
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

urban = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/UrbanGrid.java")
sign_policy = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/HighwayOverheadSignPolicy.java")
sign_placer = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/HighwayOverheadSignPlacer.java")
sign_probe = read("QA/R99/HighwayOverheadSignPolicyProbe.java")

place = method(urban, "private boolean placeCityBlocks(")
assert "(creekSensitivePlanBlock(water, block) || creekOriginPlanBlock(block))" in place
assert "!creekPlanBlockFullyWrapped(layout, water, block)" in place
# Creek-origin landmarks are not exempt from the wrapper test.
precheck_start = place.index("for (WorldLayout.Rect block : blocks)")
precheck_end = place.index("java.util.Map<WorldLayout.Rect,WorldLayout.Rect> adjustedCreekBlocks")
precheck = place[precheck_start:precheck_end]
assert "&& !creekOriginPlanBlock(block)" not in precheck
assert "rejectedCreekBlockCount++" in precheck

# Every repair candidate is either an already-complete plan wrapper, a
# successfully committed replacement ring, or is denied a District.
repair_start = place.index("java.util.Map<WorldLayout.Rect,WorldLayout.Rect> adjustedCreekBlocks")
repair_end = place.index("for (long key:ringReservations)")
repair = place[repair_start:repair_end]
assert "boolean creekSensitive = creekSensitivePlanBlock(water,block) || creekOriginPlanBlock(block);" in repair
assert "if (creekOriginPlanBlock(block)) continue;" in repair
assert "authored creek-origin landmark" in repair
assert "the final district gate below suppresses it" in repair

district_start = place.index("for (WorldLayout.Rect originalBlock : blocks)")
district_end = place.index("// Whatever the plan did not claim", district_start)
districts = place[district_start:district_end]
gate = districts.index("if (creekSensitive && !originalWrapped && !adjusted)")
skip = districts.index("continue;", gate)
claim = districts.index("claimed[(z - exMinZ) * w + (x - exMinX)] = true;", gate)
create = districts.index("IDistrict district = new District();", gate)
assert gate < skip < claim < create, "an unwrapped creek block must be skipped before it is claimed or turned into a District"
assert "DISTRICT_SUPPRESSED_UNWRAPPED" in districts
assert "this.rejectedActiveCreekBlocks.add(originalBlock);" in districts
assert "if (creekSensitive) acceptedActiveCreekBlocks.add(block);" in districts
assert "CREEK BLOCK RETAINED" not in place

# A second guard sits immediately before any District fill / BlockPlans call,
# so no alternate creation path can bypass the accepted-wrapper registry.
fill_start = urban.index("for (IDistrict district : new HashSet<>(this.districtSet))")
fill_end = urban.index("// Creek ownership closure", fill_start)
fill = urban[fill_start:fill_end]
assert "hasAcceptedCreekDistrictWrapper((District) district)" in fill
guard = fill.index("hasAcceptedCreekDistrictWrapper((District) district)")
assert guard < fill.index("district.fillDistrict()")
assert guard < fill.index("this.fillBlockWhole(district)")

final_guard = method(urban, "private boolean hasAcceptedCreekDistrictWrapper(")
assert "creekSensitivePlanBlock(water, plannedBlock) || creekOriginPlanBlock(plannedBlock)" in final_guard
assert "creekSensitivePlanBlock(water, districtFootprint)" in final_guard
assert "!this.creekBands.isEmpty() || !this.boundedSitesOf.isEmpty()" in final_guard
assert "FILL_BLOCKED_MISSING_WORLD_PLAN" in final_guard
assert "acceptedActiveCreekBlocks" in final_guard
assert "return false;" in final_guard
assert "creekOriginPlanBlock(plannedBlock)" in final_guard, "the origin park must pass the same wrapper registry"

sensitivity = method(urban, "private boolean creekSensitivePlanBlock(")
assert "water.isCreek(x,z)" in sensitivity, "creek sensitivity must survive overlapping main-river precedence"
assert "water.zoneKind(x,z) == WaterField.Kind.CREEK" in sensitivity

full_ring = method(urban, "private boolean creekPlanBlockFullyWrapped(")
assert "b.minZ-1" in full_ring and "b.maxZ+1" in full_ring
assert "b.minX-1" in full_ring and "b.maxX+1" in full_ring
assert "creekPlannedDryRoad" in full_ring
planned_road = method(urban, "private boolean creekPlannedDryRoad(")
assert "isDissolvedPlannedStreet(x,z)" in planned_road
assert "outletBridgeAxis == 0" in planned_road, "only an explicitly reserved creek outlet bridge may occupy wet frontage"

# The last-resort ground path must not manufacture district schematics for
# unclaimed city BLOCK cells after the fail-closed gate rejects their owner.
fallback = method(urban, "private void placeGroundFallback(")
assert "plannedKind == WorldLayout.BLOCK" in fallback
assert "PLANNED OWNER MISSING" in fallback
assert "return;" in fallback

label_policy = method(sign_policy, "static int[] labelIndexesForApproach(")
assert "if (streetApproach) return new int[]{1};" in label_policy
assert "case HALF_LEFT -> new int[]{0};" in label_policy
assert "case HALF_RIGHT -> new int[]{1};" in label_policy
assert "HighwayOverheadSignPolicy.labelIndexesForApproach(" in sign_placer
assert '" labelIndexes="' in sign_placer
assert "verifyHighwayRoadTRightArrow();" in sign_probe
assert "must visibly direct traffic right" in sign_probe

print("R130 strict creek district wrapper and highway-road T right-arrow gate: PASS")
