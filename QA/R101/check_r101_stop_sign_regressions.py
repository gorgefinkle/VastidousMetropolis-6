#!/usr/bin/env python3
"""R101 STOP sign runtime regressions: textures, physical post, four-way model and cutout seams."""
from __future__ import annotations

import json
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]

def read(path: str) -> str:
    return (ROOT / path).read_text(encoding="utf-8")

def must(condition: bool, message: str) -> None:
    if not condition:
        raise SystemExit("FAIL R101 STOP regression: " + message)

contribution = read("src/main/java/ch/k42/metropolis/plugin/CraftEngineContribution.java")
placer = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/MunicipalSignPlacer.java")
clipboard = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/ClipboardParcel.java")
layout = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/CutoutStopSignLayout.java")
yaml = read("src/main/resources/craftengine/metropolis_signs/configuration/blocks/municipal_signs.yml")
pom = read("pom.xml")
plugin = read("src/main/resources/plugin.yml")
wall_policy = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/HighwayRiverWallPolicy.java")
overhead_policy = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/HighwayOverheadSignPolicy.java")
overhead_placer = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/HighwayOverheadSignPlacer.java")
highway_parcel = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/HighwayParcel.java")
river_parcel = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/RiverParcel.java")

must("<version>R101</version>" in pom and "<finalName>Metropolis_R101_DEV</finalName>" in pom,
     "R101 Maven version and JAR name must match")
must("version: R101" in plugin, "plugin.yml must identify R101")

for path in (
    "resourcepack/assets/metropolis/textures/block/stop_sign_iron_bars.png",
    "resourcepack/assets/metropolis/textures/block/stop_sign_red_concrete_powder.png",
):
    must('"' + path + '"' in contribution, path + " must be copied into CraftEngine resources")

model = json.loads(read(
    "src/main/resources/craftengine/metropolis_signs/assets/metropolis/models/item/stop_sign.json"
))
must(len(model.get("elements", [])) == 38, "the exact 38-element Blockbench model must remain intact")
must(model.get("textures", {}).get("frame") == "metropolis:block/stop_sign_iron_bars"
     and model.get("textures", {}).get("face") == "metropolis:block/stop_sign_red_concrete_powder",
     "the model must reference both extracted original textures")

must("int baseY = StreetParcel.ROAD_SURFACE_Y + 1;" in placer
     and "int postY = baseY + 1;" in placer
     and "int signY = postY + 1;" in placer
     and "Block support = world.getBlockAt(worldX, baseY, worldZ);" in placer
     and "ensureVanillaIronBarPost(postBlock)" in placer,
     "the complete STOP assembly must be one block higher, with a smooth-stone double-slab footing and iron-bar post")
must("isSignBlockOfKind(postBlock, SignKind.STOP)" in placer
     and "removeLabels(postBlock, assembly)" in placer,
     "the old R96 board and label must be migrated when the same anchor is revisited")

must("face.add(normalX * boardCentreOffset, 0.0d, normalZ * boardCentreOffset);" in placer,
     "the STOP TextDisplay must follow the four-way board-centre offset")
for direction, yaw in (("N", "0.0f"), ("E", "90.0f"), ("S", "180.0f"), ("W", "-90.0f")):
    must("case PieceOpenness." + direction + " -> " + yaw in placer,
         "outward text yaw for traffic direction " + direction + " must be preserved")

must("type: horizontal_direction" in yaml, "STOP block must have a four-way model facing property")
for facing, rotation in (
    ("north", "rotation: 0,90,0"),
    ("east", None),
    ("south", "rotation: 0,270,0"),
    ("west", "rotation: 0,180,0"),
):
    start = yaml.index("        facing_" + facing + ":")
    end = yaml.find("        facing_", start + 1)
    section = yaml[start:] if end < 0 else yaml[start:end]
    if rotation is None:
        must("entity_renderer:" in section and "rotation:" not in section,
             "east model must preserve the source +X orientation")
    else:
        must(rotation in section, facing + " model must rotate the offset post behind the board")
must("Property<Direction> facingProperty" in placer and "stopModelFacing(trafficDirection)" in placer,
     "the block placer must set the four-way model state")

must("addCutoutsByWorldSide(cutoutsByWorldSide" in clipboard
     and "CutoutStopSignLayout.mergeContiguous(spans)" in clipboard,
     "same-side cutout entries must merge before the STOP anchor is selected")
must("CutoutStopSignLayout.touchesRoad(side, span" in clipboard,
     "only road chunks intersecting an opening may enqueue its sign")
must("CUTOUT_STOP_ROADWARD_OFFSET = 3" in layout
     and "Math.subtractExact(baseZ, CUTOUT_STOP_ROADWARD_OFFSET)" in layout
     and "Math.subtractExact(baseX, CUTOUT_STOP_ROADWARD_OFFSET)" in layout
     and "CUTOUT_STOP_ROADWARD_OFFSET" in layout,
     "cutout STOP anchors must be placed three blocks out from every schematic edge, two blocks farther into the street than R98")
must("record Span(int min, int max)" in layout,
     "continuous openings must use their absolute block interval")
must("case EAST -> new Anchor(Math.addExact(baseX, Math.addExact(sizeX - 1," in layout
     and "CUTOUT_STOP_ROADWARD_OFFSET)), Math.addExact(span.max(), 1)" in layout
     and "case SOUTH -> new Anchor(Math.subtractExact(span.min(), 1)," in layout
     and "Math.addExact(sizeZ - 1, CUTOUT_STOP_ROADWARD_OFFSET)" in layout,
     "east and south cutout STOP anchors must move roadward by the same two-block delta as north and west")

must("road.getChunkX(), road.getChunkZ()" in clipboard
     and "road.isPostPopulationFinished()" in clipboard,
     "request owner must be the actual adjacent road parcel")
must("request.roadChunkX() != completedChunk.getX()" in placer
     and "request.roadChunkZ() != completedChunk.getZ()" in placer,
     "road completion must match the owner parcel rather than the sign-anchor chunk")
must("anchorChunkX" in placer
     and "request.world().isChunkLoaded(anchorChunkX, anchorChunkZ)" in placer,
     "after owner completion, only anchor chunk availability should remain")
must("if (isSignBlockOfKind(signBlock, SignKind.STOP))" in placer,
     "successful sign placements must drain the retained request")

must("queueLegacyStopRepair(display)" in placer
     and "pendingLegacyStopRepairs = new ConcurrentHashMap<>()" in placer,
     "saved STOP TextDisplays must be queued for R96-to-R101 migration when their chunk loads")
must("trafficDirectionFromStopFaceYaw(display.getLocation().getYaw())" in placer
     and "processPendingLegacyStopRepairs()" in placer,
     "saved STOP migration must recover the original outward road-facing text direction and wait for CraftEngine readiness")

must("if (y != surfaceY + 1 && y != surfaceY + 2 && y != surfaceY + 3) return;" in placer,
     "R96, R99 and current STOP display heights must all be accepted by repair migration")
must("removeLabelsForBlock(recordedBoard, request.assembly());" in placer,
     "migration must remove the previous label at its saved board coordinate before raising the assembly")
must("int signY = StreetParcel.ROAD_SURFACE_Y + 3;" in placer,
     "cutout STOP retry/verification must inspect the new board height")

must("request.recordedY()" in placer
     and "StreetParcel.ROAD_SURFACE_Y + 2" in placer
     and "StreetParcel.ROAD_SURFACE_Y + 3" in placer
     and "post.getType() == Material.IRON_BARS" in placer,
     "a migrated saved STOP must end with its post at +2 and raised board at +3")

print("PASS R101 STOP regressions: texture-copy paths, exact model geometry, physical post, four-way model and road-facing text, merged cutouts and owner-road queue.")

must("private static final int STOP_TEXT_LINE_WIDTH = 4096;" in placer,
     "STOP label line width must keep the legend on one line")
must('display.setLineWidth(STOP_TEXT_LINE_WIDTH)' in placer,
     "already-generated STOP displays must be normalized to the no-wrap line width on chunk load")
must("stopTextFacingDirection(int trafficDirection, boolean cutoutStop)" in placer
     and "cutoutStop ? PieceOpenness.opposite(trafficDirection) : trafficDirection" in placer,
     "cutout STOP text must use its own opposite-cardinal yaw while other STOP labels retain their current yaw")
must("request.assembly(), true" in placer
     and "request.assembly(), request.cutoutStop()" in placer
     and 'assembly.contains(":auto-cutout-stop:")' in placer,
     "new and saved cutout STOP signs must keep the cutout-specific text orientation")
must("storedLineWidth >= STOP_TEXT_LINE_WIDTH" in placer
     and "trafficDirection = PieceOpenness.opposite(trafficDirection)" in placer,
     "saved R101 cutout labels must not have their recovered road direction inverted again")
must("ensureSmoothStoneDoubleSlab(support);" in placer
     and 'ensureSolidSignSupport(support, "STOP")' not in placer,
     "all generated STOP signs must stand on a smooth-stone double slab")
must("ensureSmoothStoneDoubleSlab(world.getBlockAt(worldX, baseY - 1, worldZ));" in placer,
     "street-name posts must continue to use smooth-stone double-slab footings")

must("float expectedYaw = stopFaceYaw(stopTextFacingDirection(trafficDirection, cutoutStop));" in placer,
     "saved STOP label repair must compare against the cutout-specific text yaw")
must("private static final double STOP_FACE_OFFSET = 0.04125d;" in placer,
     "STOP text offset must account for the half-thickness of the modelled panel and a small face clearance")
must("face.add(normalX * STOP_FACE_OFFSET, 0.0d, normalZ * STOP_FACE_OFFSET);" in placer,
     "STOP text must sit just outside the visible (+X) board face, away from the support post")
must("Integer.valueOf(STOP_TEXT_LINE_WIDTH).equals(owned.get(0).getPersistentDataContainer().get(" in placer,
     "saved STOP label repair must rebuild labels whose persisted width still permits wrapping")
must("Integer storedLineWidth = data.get(this.labelLineWidthKey, PersistentDataType.INTEGER);" in placer
     and "storedLineWidth >= STOP_TEXT_LINE_WIDTH" in placer,
     "legacy migration must distinguish the old uncorrected cutout yaw from the R101 corrected yaw")
must("display.setLineWidth(STOP_TEXT_LINE_WIDTH);" in placer,
     "chunk-load normalization must immediately widen already-existing STOP labels before repair")
must("CUTOUT_STOP_ROADWARD_OFFSET = 3" in layout,
     "cutout STOP markers must remain two blocks farther into the street than R98")
must("MIN_TERRAIN_DROP_BLOCKS = 4" in wall_policy
     and "MIN_CONSECUTIVE_DROP_COLUMNS = 3" in wall_policy,
     "dry highway walls require a four-block drop across three adjacent edge columns")
must("inspectHighwayWallEdge(world, alongIsZ, alongBase, wallPos)" in river_parcel
     and "if (!edge.required()) return;" in river_parcel,
     "wall construction must be gated by the adjacent non-highway edge")
must("edge.wallAtColumn(i)" in river_parcel
     and "edge.groundY(i) + 1" in river_parcel,
     "dry cliff walls must occupy only qualifying columns and start at local ground")
must("HeightMap.OCEAN_FLOOR" in river_parcel
     and "HeightMap.MOTION_BLOCKING_NO_LEAVES" in river_parcel,
     "edge sampling must separate terrain from visible water surface")
must("edge.wallAtColumn(Math.floorMod(along, 16))" in river_parcel,
     "wall caps must follow actual eligible edge columns instead of highway adjacency")

must("if (!world.isChunkLoaded(Math.floorDiv(x, 16), Math.floorDiv(z, 16))) return;" in river_parcel,
     "wall writes must not synchronously load an unready neighbouring chunk")
must("HighwayNetwork.Shape.X" in overhead_policy
     and 'name.startsWith("HIGHWAY_T_")' in overhead_policy
     and "shape == HighwayNetwork.Shape.X" in overhead_policy,
     "overhead sign policy includes incoming T/Tin lanes and the separate four-way crossing path")
must("populateHighwayTIntersection" in highway_parcel
     and "populateHighwayTIntersection" in read("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/MunicipalSignPlacer.java")
     and "highwayTSignPlans" in read("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/MunicipalSignPlacer.java"),
     "the normal incoming-road name sign is placed by the same T chunk as the highway sign")
must("HighwayOverheadSignPlacer.placeIfJunction" in highway_parcel,
     "highway parcels invoke overhead placement after schematic paste")
print("PASS R101 STOP, highway wall and overhead sign regressions.\\n")
