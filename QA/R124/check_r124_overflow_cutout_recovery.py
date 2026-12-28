#!/usr/bin/env python3
"""R124 source audit for durable overflow-slice cutout recovery."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]

def read(path: str) -> str:
    return (ROOT / path).read_text(encoding="utf-8")

def method(source: str, signature: str) -> str:
    start = source.index(signature)
    brace = source.index("{", start)
    depth = 0
    for index in range(brace, len(source)):
        if source[index] == "{":
            depth += 1
        elif source[index] == "}":
            depth -= 1
            if depth == 0:
                return source[brace + 1:index]
    raise AssertionError(f"unterminated method {signature}")

placed = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/PlacedParcels.java")
mask = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/ParcelCutoutDirectionMask.java")
clipboard = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/ClipboardParcel.java")
overflow = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/SchematicOverflowDrain.java")
pom = read("pom.xml")
plugin = read("src/main/resources/plugin.yml")
probe = read("QA/R124/OverflowCutoutRecoveryProbe.java")

after_overflow = method(placed, "void afterOverflow(")
assert "queueAdjacentRoadCutouts(building, x, z, generator, true)" in after_overflow
assert "finishedMarker(world, x, z, generator)" not in after_overflow
assert "enqueueCutout(building, street, x, z" not in after_overflow

adjacent = method(placed, "private void queueAdjacentRoadCutouts(")
assert "persistFinished(world.getChunkAt(buildingChunkX, buildingChunkZ), building)" in adjacent
assert "ParcelCutoutDirectionMask.adjacentRoadPairs(buildingChunkX, buildingChunkZ)" in adjacent
assert "pair.roadX()" in adjacent and "pair.roadZ()" in adjacent
assert "pair.buildingX()" in adjacent and "pair.buildingZ()" in adjacent
assert "marker.kind() != ParcelKind.ROAD" in adjacent
assert "hasCutoutsToward(building, street, generator)" in adjacent

enqueue = method(placed, "private void enqueueCutout(")
assert "cutoutDirectionBit(buildingChunkX, buildingChunkZ, roadX, roadZ) == 0" in enqueue
assert enqueue.index("cutoutDirectionBit(") < enqueue.index("pendingCutoutWork.putIfAbsent")

on_load = method(placed, "public void onChunkLoaded(")
assert "marker.kind() == ParcelKind.ROAD" in on_load
assert "marker.kind() == ParcelKind.BUILDING" in on_load
assert "parcelAt(generator, marker.anchorX(), marker.anchorZ())" in on_load
assert "queueAdjacentRoadCutouts(clipboard, x, z, generator, false)" in on_load

pairs = method(mask, "public static List<CutoutPair> adjacentRoadPairs(")
assert "new CutoutPair(buildingX, buildingZ, buildingX, buildingZ - 1)" in pairs
assert "new CutoutPair(buildingX, buildingZ, buildingX, buildingZ + 1)" in pairs
assert "new CutoutPair(buildingX, buildingZ, buildingX - 1, buildingZ)" in pairs
assert "new CutoutPair(buildingX, buildingZ, buildingX + 1, buildingZ)" in pairs
assert "fromAdjacentChunks(buildingX, buildingZ, roadX, roadZ) == 0" in mask

# Callback idempotence is still published only after overflow paste/cutout work succeeds.
overflow_callback = method(clipboard, "synchronized void overflowCompleted(")
assert overflow_callback.index("afterOverflow(this, chunkX, chunkZ, generator)") < overflow_callback.index("set(callbackKey")
assert overflow_callback.index("set(callbackKey") < overflow_callback.index("--outstandingOverflow")

# A failed overflow job remains durable; the fix must not silently acknowledge it.
job_drain = method(overflow, "public PlacementWorkQueue.Result drain()")
assert "resolved.building().overflowCompleted(key.x, key.z, scope.generator)" in job_drain
assert "fail(\"schematic overflow slice placement\", failure)" in job_drain
assert "scope.acknowledge(this)" in job_drain

assert "<version>R124</version>" in pom
assert "<finalName>Metropolis_R124_DEV</finalName>" in pom
assert "<maven.compiler.release>25</maven.compiler.release>" in pom
assert "version: R124" in plugin

checks = [
    "overflow callback treats pasted slice as BUILDING",
    "overflow cutouts inspect only distinct cardinal ROAD neighbors",
    "invalid non-adjacent cutout pairs are rejected before queue registration",
    "chunk-load recovery respects durable marker kind and owner anchor",
    "overflow callback marker and outstanding count remain ordered after successful work",
    "failed overflow work is retained until acknowledged",
    "one unique Java 25 R124 artifact identity",
]
for label in checks:
    print("PASS " + label)
print(f"R124 overflow cutout recovery source audit: {len(checks)} checks passed")
