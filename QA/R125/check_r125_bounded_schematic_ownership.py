#!/usr/bin/env python3
"""R125 source audit: declared schematic bounds own all persistent work."""
from pathlib import Path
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
file_clip=read("src/main/java/ch/k42/metropolis/grid/urbanGrid/clipboard/FileClipboard.java")
bounds=read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/SchematicParcelBounds.java")
loader=read("src/main/java/ch/k42/metropolis/grid/urbanGrid/clipboard/ClipboardLoaderMkII.java")
pom=read("pom.xml"); plugin=read("src/main/resources/plugin.yml")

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
assert "STOP_FACE_CENTER_X_OFFSET_MODEL_UNITS = 2.0d" in signs
assert "STOP_FACE_CENTER_Y_MODEL_UNITS = 9.15d" in signs
assert "STOP_FACE_TEXT_OUTWARD_OFFSET_MODEL_UNITS" not in signs
face=method(signs,"private static Location stopLabelFace(")
assert "face.add(normalX * boardCentreOffset" in face
assert "textOutwardOffset" not in face
assert "<version>R125</version>" in pom
assert "<finalName>Metropolis_R125_DEV</finalName>" in pom
assert "<maven.compiler.release>25</maven.compiler.release>" in pom
assert "version: R125" in plugin
print("R125 bounded schematic ownership and STOP faceplate audit: 20 checks passed")
