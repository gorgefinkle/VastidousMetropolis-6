#!/usr/bin/env python3
"""R105/R106 parcel population, cutout, naming and signage acceptance checks."""
from __future__ import annotations
import json
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]

def read(path: str) -> str:
    return (ROOT / path).read_text(encoding="utf-8")

def require(ok: bool, why: str) -> None:
    if not ok:
        raise SystemExit("FAIL population/signage acceptance: " + why)

pom = read("pom.xml")
plugin = read("src/main/resources/plugin.yml")
generator = read("src/main/java/ch/k42/metropolis/generator/MetropolisGenerator.java")
urban = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/UrbanGrid.java")
road = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/RoadParcel.java")
highway_parcel = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/HighwayParcel.java")
loader = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/clipboard/ClipboardLoaderMkII.java")
clipboard = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/ClipboardParcel.java")
overflow = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/SchematicOverflowDrain.java")
routes = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/CityStreetRouteIndex.java")
layout = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/HighwaySignpostLayout.java")
highway_signs = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/HighwayOverheadSignPlacer.java")
municipal = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/MunicipalSignPlacer.java")
command = read("src/main/java/ch/k42/metropolis/commands/CommandMetropolisSign.java")
sign_yaml = read("src/main/resources/craftengine/metropolis_signs/configuration/blocks/municipal_signs.yml")

version_match = re.search(r"<version>(R\d+)</version>", pom)
require(version_match is not None, "Maven project version is missing")
release_version = version_match.group(1)
require(release_version in {"R105", "R106", "R107", "R108", "R109", "R110", "R111", "R112", "R113", "R114", "R115"}
        and f"<finalName>Metropolis_{release_version}_DEV</finalName>" in pom,
        "Maven project version and JAR name must agree")
require(f"version: {release_version}" in plugin
        and "usage: /metrosign [road|stop|highway] [player]" in plugin,
        "plugin version and highway command usage must agree")

# A failed stage must stay incomplete, get durably queued, and say exactly where it failed.
require("catch (Throwable failure)" in generator
        and "[POPULATION-FAILURE]" in generator
        and "stage=%s" in generator
        and "this.deferred.enqueue(chunk.getX(), chunk.getZ())" in generator
        and "return populationSucceeded;" in generator,
        "normal population exceptions must be reported with stage and retried")
require("failed attempts %d" in generator and "this.failedTotal.get()" in generator,
        "periodic population statistics must expose failed attempts")
require("No parcel owns generated chunk" in urban and "No parcel owns post-population chunk" in urban,
        "a missing UrbanGrid parcel must throw rather than silently count as populated")
require('throw new IllegalStateException("ROAD PAINTER MISSING SCHEMATIC' in road
        and 'throw new IllegalStateException("HIGHWAY PAINTER MISSING SCHEMATIC' in highway_parcel,
        "road and highway schematic absence must be a hard, diagnosable population failure")

# Schematic footprints and every east/south outer boundary must round up.
require("Math.floorDiv(region.getWidth() + 15, 16)" in loader
        and "Math.floorDiv(region.getLength() + 15, 16)" in loader,
        "schematic chunk dimensions must use ceiling division")
require("Math.floorDiv(sizeX + 15, 16)" in clipboard
        and "Math.floorDiv(sizeZ + 15, 16)" in clipboard,
        "cutout/creek outer edges must use the rounded-up footprint")
require("Schematic decay failed for" in clipboard
        and "Schematic slice reached postPopulate without a successful paste" in clipboard,
        "decay or an unpasted slice must not be acknowledged as complete")
require("completedOverflowCallbacks" in clipboard and "afterOverflow(this, chunkX, chunkZ, generator)" in clipboard,
        "overflow completion callbacks must be retry-safe and idempotent")
callback_at = overflow.index("job.building.overflowCompleted")
remove_after_callback = overflow.index("jobs.removeFirst();", callback_at)
require(remove_after_callback > callback_at and "fail(job, failure);" in overflow,
        "overflow jobs must remain queued until their completion callback succeeds")
require("queuePath(MetropolisGenerator generator)" in overflow
        and "void persistQueue()" in overflow
        and "public static synchronized void restore(MetropolisGenerator generator)" in overflow
        and "Files.write(temporary, records, StandardCharsets.UTF_8)" in overflow,
        "overflow jobs must be disk-backed and restored after world startup")
require("registerRestoredOverflow()" in clipboard and "SchematicOverflowDrain.restore(this)" in generator
        and "persistQueueQuietly();" in overflow,
        "restored overflow jobs must rebind to their owning parcel and survive shutdown")

# Fallback identity remains unique internally, but player-facing signs show only
# the configured proper street name (never coordinate/debug suffixes).
require('String id = "fallback:" + (axisX ? "X:" : "Z:") + line;' in routes
        and 'return new Route(id, baseName, axisX ? Axis.X : Axis.Z);' in routes
        and 'String name = baseName + " " + (axisX ? "E/W " : "N/S ")' not in routes,
        "fallback route IDs must retain axis/line identity while displayed names stay clean")

# STOP placement must be driven by authored cutout geometry, not damage scans.
require("populateCutoutStopSign" in clipboard and "CutoutStopSignLayout.touchesRoad" in clipboard,
        "cutout STOP signs must be queued from the authored cutout/road intersection")
require("queueLegacyStopRepair(display)" in municipal and "BranchDamageWatch" not in municipal,
        "chunk-load STOP handling may migrate existing owned labels but must not infer signs from sidewalk damage")
require("STOP_FACE_GEOMETRY.facePlaneOffsetModelUnits()" in municipal
        and "STOP_FACE_GEOMETRY.centerYModelUnits()" in municipal
        and "STOP_FACE_GEOMETRY.tangentOffsetModelUnits()" in municipal
        and "positionMatches" in municipal
        and "stopLabelRenderOrigin(block.getLocation(), trafficDirection)" in municipal,
        "STOP label must be anchored to the packaged model's visible red face and stale world anchors must be repaired")

# Highway T signs use the normal lane-owned municipal intersection flow. Older
# R105 keeps the historical street half-post expectation for its own branch.
require('streetJoins ? "↑ Continue on " + highwayName' in highway_signs
        and "world, chunkX, chunkZ, incomingDirection" in highway_signs,
        "the through blade must use the current highway route, not invent a left-turn destination")
if release_version == "R105":
    require("placeStreetApproachHalf" in road and "rightHalfCells()" in highway_signs
            and "populateHighwayTIntersection" not in highway_parcel,
            "R105 must retain its historical half-post implementation")
elif release_version == "R106":
    require("placeStreetApproachHalf" not in road
            and "populateHighwayTIntersection" in highway_parcel
            and "placeStreetApproachHalf" not in highway_signs
            and "rightHalfCells()" not in highway_signs,
            "R106 highway T signs must be owned by the highway lane, not a street-side half-post")
elif release_version in {"R109", "R110", "R111", "R112", "R113", "R114", "R115"}:
    require("placeStreetApproachHalf" not in road
            and "populateHighwayTIntersection" not in highway_parcel
            and "populateHighwayTIntersection" not in municipal
            and "populateHighwayIntersection" not in highway_parcel
            and "populateHighwayIntersection" not in municipal
            and "highwayTSignPlans" not in municipal
            and "rightHalfCells()" in highway_signs
            and "rightHalfSignLateral()" in highway_signs
            and "joiningStreetApproach" in highway_signs
            and "incomingTrafficDirections" in highway_signs
            and "joiningStreetDestinationLabels" in highway_signs
            and "cleanupLegacyHighwayIntersectionPosts" in highway_parcel
            and "cleanupLegacyHighwayIntersectionPosts" in municipal
            and "boardPrefix" in municipal
            and 'piece.name().startsWith("STREET_")' in read("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/StreetSignCornerPolicy.java"),
            "R109 joined T signs must keep the full through gantry and use a driver-right half gantry for the joining street")
else:
    require("placeStreetApproachHalf" not in road
            and "populateHighwayTIntersection" not in highway_parcel
            and "populateHighwayTIntersection" not in municipal
            and "populateHighwayIntersection" not in highway_parcel
            and "populateHighwayIntersection" not in municipal
            and "highwayTSignPlans" not in municipal
            and "placeStreetApproachHalf" not in highway_signs
            and "rightHalfCells()" not in highway_signs
            and "incomingTrafficDirections" in highway_signs
            and "joiningStreetDestinationLabels" in highway_signs
            and "cleanupLegacyHighwayIntersectionPosts" in highway_parcel
            and "cleanupLegacyHighwayIntersectionPosts" in municipal
            and "boardPrefix" in municipal
            and 'piece.name().startsWith("STREET_")' in read("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/StreetSignCornerPolicy.java"),
            "R108 highway T/X signs must be highway-owned, add the road-facing approach, and migrate only owned old posts")
require("SUPPORT_DEPTH = 1" in layout and "row > 16" in layout
        and "for (int row = 10; row <= 14; row++)" in layout
        and "Cell(15, 1, BlockKind.POLISHED_TUFF)" in layout
        and "Cell(16, 1, BlockKind.DOUBLE_SMOOTH_STONE_SLAB)" in layout,
        "highway signpost must retain its edge position, five wall courses and roof cap")
require("placeGeneratedHighwaySign" in highway_signs
        and "placeGeneratedHighwaySign" in municipal
        and "position: 0.5,0.5,0.421875" in sign_yaml
        and "position: 0.578125,0.5,0.5" in sign_yaml,
        "highway model must be a portable block with per-facing offsets that put the model face flush on the holder")

# Highway blade item is a real CraftEngine block item and survives the /metrosign command path.
require("metropolis:highway_sign_block" in sign_yaml
        and "block: metropolis:highway_sign_block" in sign_yaml
        and "type: block_item" in sign_yaml,
        "highway sign item must place a breakable custom block")
require("HIGHWAY_BLOCK_ID" in municipal and "HIGHWAY_ITEM_ID" in municipal
        and "SignKind.HIGHWAY" in municipal,
        "municipal sign lifecycle must recognize, drop and readiness-check the highway block")
require('first.equals("highway")' in command and '"highway"' in command,
        "/metrosign highway must give the breakable highway sign item")

model = json.loads(read("src/main/resources/craftengine/metropolis_signs/assets/metropolis/models/item/highway_sign.json"))
require(len(model.get("elements", [])) == 30, "retain the exact supplied 30-cuboid highway model")
print(f"PASS {release_version} population, cutout, route naming, highway T, portable highway blocks and model checks.")
