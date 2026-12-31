#!/usr/bin/env python3
"""R127 source audit: declared schematic bounds own all persistent work."""
from pathlib import Path
import json
ROOT=Path(__file__).resolve().parents[2]
def read(p): return (ROOT/p).read_text(encoding="utf-8")
def method(s, signature):
    start=s.index(signature); brace=s.index("{",start); depth=0
    for i in range(brace,len(s)):
        if s[i]=="{": depth+=1
        elif s[i]=="}":
            depth-=1
            if depth==0:return s[brace+1:i]
    raise AssertionError("unterminated "+signature)

clipboard=read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/ClipboardParcel.java")
overflow=read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/SchematicOverflowDrain.java")
placed=read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/PlacedParcels.java")
signs=read("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/MunicipalSignPlacer.java")
sign_geometry=read("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/SignFaceGeometry.java")
highway_signs=read("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/HighwayOverheadSignPlacer.java")
highway_policy=read("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/HighwayOverheadSignPolicy.java")
highway_parcel=read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/HighwayParcel.java")
sign_config=read("src/main/resources/craftengine/metropolis_signs/configuration/blocks/municipal_signs.yml")
highway_model=json.loads(read("src/main/resources/craftengine/metropolis_signs/assets/metropolis/models/item/highway_sign.json"))
stop_source=json.loads(read("QA/R96/stop_sign_source.bbmodel"))
file_clip=read("src/main/java/ch/k42/metropolis/grid/urbanGrid/clipboard/FileClipboard.java")
bounds=read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/SchematicParcelBounds.java")
loader=read("src/main/java/ch/k42/metropolis/grid/urbanGrid/clipboard/ClipboardLoaderMkII.java")
pom=read("pom.xml"); plugin=read("src/main/resources/plugin.yml")
valve=read("src/main/java/ch/k42/metropolis/generator/ChunkyMemoryValve.java")
policy=read("src/main/java/ch/k42/metropolis/generator/ChunkyBackpressurePolicy.java")

slice_index=method(clipboard,"private int sliceIndex(")
assert "chunkX < this.chunkX" in slice_index and "chunkX >= this.chunkX + this.chunkSizeX" in slice_index
assert "chunkZ < this.chunkZ" in slice_index and "chunkZ >= this.chunkZ + this.chunkSizeZ" in slice_index
populate=method(clipboard,"public void populate(")
assert "int i = sliceIndex(chunk.getX(), chunk.getZ())" in populate
assert "SchematicOverflowDrain.register" not in populate
assert "overflowRegistered" not in clipboard and "outstandingOverflow" not in clipboard
assert "overflowCompleted(" not in clipboard and "overflowCallbackKey(" not in clipboard
report=method(clipboard,"private synchronized void reportSliceFinished(")
assert "finishedSlices.cardinality() >= this.chunkSizeX * this.chunkSizeZ" in report
assert "outstandingOverflow" not in report
assert "register(ClipboardParcel building" in overflow
assert "return 0;" in method(overflow,"public static synchronized int register(")
assert "PlacementWorkQueue" not in overflow and "persist" not in overflow.lower()
assert "afterOverflow(" not in placed
enqueue=method(placed,"private void enqueueCutout(")
assert "cutoutDirectionBit(buildingChunkX, buildingChunkZ, roadX, roadZ)" in enqueue
assert "if (direction == 0) return" in enqueue
port=method(placed,"private void ensurePortWork(")
cut=method(placed,"private void ensureCutoutWork(")
assert "new HashSet<>()" in port and "new HashSet<>()" in cut
assert "Set.of(" not in port and "Set.of(" not in cut
paste=method(file_clip,"private void place(")
assert "final int firstX = chunkX == null ? 0 : Math.max(0, (chunkX - base.X) * 16)" in paste
assert "final int lastX = chunkX == null ? width : Math.min(width, firstX + 16)" in paste
assert "final int firstZ = chunkZ == null ? 0 : Math.max(0, (chunkZ - base.Y) * 16)" in paste
assert "final int lastZ = chunkZ == null ? length : Math.min(length, firstZ + 16)" in paste
build_loader=method(loader,"private List<Clipboard> loadBuilds(")
cache_loader=method(loader,"private Clipboard loadFromCache(")
assert "loadFromCache(" in build_loader
assert "new FileClipboard(" in cache_loader
assert "SchematicParcelBounds.clip(" in method(clipboard,"private synchronized void collectInteriorCandidates(")
assert "Math.min(this.chunkSizeX" in method(clipboard,"private void collectLoadedFootprintInteriors(")
export=method(clipboard,"private synchronized void exportCompletedBuild(")
assert "SchematicParcelBounds.clip(" in export
assert "candidates.removeIf(candidate -> !declared.contains(candidate.x(), candidate.z())" in export
assert "parcelChunksX" in bounds and "parcelChunksZ" in bounds
assert "Math.min(parcelMaxX, schematicMaxX)" in bounds
assert "Math.min(parcelMaxZ, schematicMaxZ)" in bounds
assert "STOP_MODEL_FACE_FROM_ITEM_ORIGIN = 2.5d / 16.0d" in sign_geometry
assert "STOP_FACE_CENTER_Y_MODEL_UNITS = 9.15d" in sign_geometry
assert "TEXT_CLEARANCE_BLOCKS = 0.025d" in sign_geometry
assert "HIGHWAY_MODEL_FACE_FROM_ITEM_ORIGIN = 6.75d / 16.0d" in sign_geometry
assert "HIGHWAY_RENDERER_INSET_FROM_BLOCK_EDGE = 1.25d / 16.0d" in sign_geometry
assert "HIGHWAY_FACE_FROM_BLOCK_CENTER =" in sign_geometry
assert "SignFaceGeometry.highwayTextFace(block.getLocation(), dx, dz)" in signs
# Derive the highway text plane from both the exact model and CraftEngine's
# per-facing item-renderer translation; model-local geometry alone is wrong.
panel=next(e for e in highway_model["elements"]
           if e.get("from")==[13.75,3,-12] and e.get("to")==[14.75,13.25,28])
renderer_translation=0.578125-0.5
model_face_offset=(panel["to"][0]-8.0)/16.0
derived_highway_face=renderer_translation+model_face_offset+0.025
assert abs(derived_highway_face-0.525)<1e-9
assert "position: 0.578125,0.5,0.5" in sign_config
# STOP's source face plane is 2.5 model units from the shaft centre.
shaft=next(e for e in stop_source["elements"]
           if e["from"]==[7,0,7] and e["to"]==[9,16,9])
stop_panel=next(e for e in stop_source["elements"]
                if e.get("color")==3 and e["from"]==[9.5,5,6])
shaft_centre=(shaft["from"][0]+shaft["to"][0])/2.0
stop_face_plane=stop_panel["to"][0]
derived_stop_face=(stop_face_plane-shaft_centre)/16.0+0.025
assert abs(derived_stop_face-0.18125)<1e-9
assert abs((stop_panel["from"][0]+stop_panel["to"][0])/2.0-shaft_centre-2.0)<1e-9
stop_model_facing=method(signs,"private static Direction stopModelFacing(")
assert "PieceOpenness.N -> Direction.SOUTH" in stop_model_facing
assert "PieceOpenness.E -> Direction.WEST" in stop_model_facing
assert "PieceOpenness.S -> Direction.NORTH" in stop_model_facing
assert "PieceOpenness.W -> Direction.EAST" in stop_model_facing
highway_post=method(highway_parcel,"public void postPopulate(")
assert "HighwayOverheadSignPlacer.placeIfJunction(" in highway_post
highway_place=method(highway_signs,"public static int placeIfJunction(")
assert "HighwayOverheadSignPolicy.facingDirection(incomingDirection)" in highway_place
assert "placeGeneratedHighwaySign(" in highway_place
assert "&& streetJoins" in method(highway_policy,"static boolean isCandidate(")
# Chunky must follow only the shared ACTIVE queue; WAITING is diagnostic only.
check=method(valve,"static synchronized void check(")
assert "ChunkyBackpressurePolicy.activeQueueSize(" in check
assert "ChunkyBackpressurePolicy.waitingQueueSize(" in check
assert "ChunkyBackpressurePolicy.shouldPauseForPlayers(" in check
assert "usage, activeQueue, onlinePlayers" in check
resume_call=check[check.index("ChunkyBackpressurePolicy.canResumeForPlayers("):]
resume_call=resume_call[:resume_call.index(");")+2]
assert "activeQueue, usage, remaining" in resume_call and "waitingQueue" not in resume_call
assert "QUEUE_PAUSE = 1024" in policy and "QUEUE_RESUME = 0" in policy
assert "HARD_PAUSE = 0.92" in policy and "RESUME_HEAP = 0.80" in policy
assert "MIN_FREE_RESUME_BYTES = 512L * 1024L * 1024L" in policy
assert "MIN_QUEUE_STABLE_SAMPLES = 10" in policy



assert "STOP_FACE_TEXT_OUTWARD_OFFSET_MODEL_UNITS" not in signs
face=method(signs,"private static Location stopLabelFace(")
assert "SignFaceGeometry.stopTextFace(blockLocation, -dx, -dz)" in face
assert "textOutwardOffset" not in face
assert any(f"<version>R{revision}</version>" in pom for revision in (127, 128, 129, 130, 131, 132, 133, 134))
assert any(f"<finalName>Metropolis_R{revision}_DEV</finalName>" in pom for revision in (127, 128, 129, 130, 131, 132, 133, 134))
assert "<maven.compiler.release>25</maven.compiler.release>" in pom
assert any(f"version: R{revision}" in plugin for revision in (127, 128, 129, 130, 131, 132, 133, 134))
print("R127 bounded schematic ownership and STOP faceplate audit: 20 checks passed")
