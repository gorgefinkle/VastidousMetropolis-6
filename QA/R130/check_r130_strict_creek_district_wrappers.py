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
sign_layout = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/HighwaySignpostLayout.java")
sign_municipal = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/MunicipalSignPlacer.java")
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
repair_end = place.index("for(long key:ringReservations)")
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

# Pure-T approach chunks are already the chunks immediately outside the
# 2x2 core. Their supports and sign boards must occupy the edge facing the
# core, not the far edge of that same chunk.
edge_map = method(sign_layout, "public static LocalPosition mapAtIntersectionEdge(")
for token in (
    "case NORTH -> new LocalPosition(lateral, SUPPORT_DEPTH)",
    "case EAST -> new LocalPosition(15 - SUPPORT_DEPTH, lateral)",
    "case SOUTH -> new LocalPosition(15 - lateral, 15 - SUPPORT_DEPTH)",
    "case WEST -> new LocalPosition(SUPPORT_DEPTH, 15 - lateral)",
):
    assert token in edge_map, "intersection-facing edge mapping missing: " + token
assert "mapAtIntersectionEdge(incoming, cell.lateral())" in method(
    sign_placer, "static void placeSupportCells(")
assert "mapAtIntersectionEdge(incomingDirection, laterals[later])" in sign_placer
assert "boolean intersectionFacingPlacement = bendCell || pureTApproach != null || approach.streetApproach();" in sign_placer

# A joined municipal approach owns its own adjacent street chunk; it cannot
# be placed in the highway lane chunk that discovered the join.
approach_record = sign_policy[sign_policy.index("record Approach("):sign_policy.index("/**", sign_policy.index("record Approach("))]
assert "anchorOffsetX" in approach_record and "anchorOffsetZ" in approach_record
assert "DX[side], DZ[side]" in method(sign_policy, "static List<Approach> tCoreApproaches(")
assert "DX[side], DZ[side]" in method(sign_policy, "static List<Approach> approachesForChunk(")
assert "DX[side], DZ[side]" in method(sign_policy, "static List<Approach> bendApproaches(")
assert "chunkX + approach.anchorOffsetX()" in sign_placer
assert "chunkZ + approach.anchorOffsetZ()" in sign_placer
assert "removePreviousDisplays(approachChunk, assembly)" in sign_placer
assert "(approachChunkX << 4) + local.x()" in sign_placer
assert "(approachChunkZ << 4) + local.z()" in sign_placer
assert "placeGeneratedHighwaySign(" in sign_placer and "intersectionFacingPlacement);" in sign_placer
assert "ownerChunk=(" in sign_placer and "anchorOffset=(" in sign_placer

# Road chunks can still be written after the highway chunk discovers the join.
# The shared queue must therefore wait for the mount owner chunk's durable
# ChunkPopulationFlags completion before writing any signpost support blocks.
highway_sign_work = method(sign_municipal, "private PlacementWorkQueue.Result drainHighwaySign(")
assert "ChunkPopulationFlags.isComplete(" in highway_sign_work
assert "HighwayOverheadSignPlacer.placeSupportCells(" in highway_sign_work
assert highway_sign_work.index("placeSupportCells(") < highway_sign_work.index("processPendingHighwaySign(key)")
assert "intersectionFacingPlacement()" in highway_sign_work
assert "boolean intersectionFacingPlacement" in sign_municipal
assert "placeSupportCells(world, approachChunkX" not in sign_placer, "support painting must not run before the owner chunk finishes"
assert "if (mount.getType() != Material.SMOOTH_QUARTZ" not in sign_placer, "mount validation happens after queued support placement"
ensure_sign_work = method(sign_municipal, "private void ensurePendingPlacementWork(")
assert "case HIGHWAY_SIGN ->" in ensure_sign_work
assert "ChunkPopulationFlags.isComplete(" in ensure_sign_work
assert "if (ownerComplete) ready.add(mountKey);" in ensure_sign_work
assert "road.anchorOffsetX() == dx[side]" in sign_probe
assert "mapAtIntersectionEdge(" in sign_probe

# A pure bend has two traffic directions, not a single lane selected by a
# per-arm entering/exiting guess. BEND_OUTER owns both approach posts and
# anchors each one in its own adjacent road chunk. BEND_STRAIGHT owns no
# through post; it can only add a genuine joining-street approach.
bend_policy = method(sign_policy, "static List<Approach> bendApproaches(")
outer_branch = bend_policy[bend_policy.index("if (role == HighwayNetwork.BEND_OUTER)"):bend_policy.index("} else if (role == HighwayNetwork.BEND_STRAIGHT)")]
assert "addApproach(result, (a + 2) & 3, false, SignStyle.FULL, DX[a], DZ[a]);" in outer_branch
assert "addApproach(result, (b + 2) & 3, false, SignStyle.FULL, DX[b], DZ[b]);" in outer_branch
straight_branch = bend_policy[bend_policy.index("} else if (role == HighwayNetwork.BEND_STRAIGHT)"):]
assert "addApproach(result, laneDirection" not in straight_branch
assert "if ((streetJoinMask & (1 << side)) != 0)" in straight_branch
assert "verifyBendEntryLaneOrientations();" in sign_probe
assert "pure two-way highway corner must always own exactly two approach posts" in sign_probe
assert "actual generated 2x2 bend must own both directional highway posts" in sign_probe
assert "outer bend must own two through approaches plus its two actual outward street approaches" in sign_probe
assert "static SignStyle mainHighwayApproachStyle(int incomingDirection, int streetJoinMask)" in sign_policy
assert "mainHighwayApproachStyle(incomingDirection, approachStreetJoinMask)" in sign_placer
assert "approachStreetJoinMask" in sign_placer
assert "a street joined on driver's right must preserve the right highway half" in sign_probe
assert "a street joined on driver's left must preserve the left highway half" in sign_probe

print("R130 strict creek district wrapper and highway-road T right-arrow gate: PASS")
