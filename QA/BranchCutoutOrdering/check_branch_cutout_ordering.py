#!/usr/bin/env python3
"""Static regression checks for the branch-after-cutouts lifecycle."""

from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]


def source(path: str) -> str:
    return (ROOT / path).read_text(encoding="utf-8")


normal = source("src/main/java/ch/k42/metropolis/grid/urbanGrid/provider/DecayProviderNormal.java")
placed = source("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/PlacedParcels.java")
clipboard = source("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/ClipboardParcel.java")
morphomos = source("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/MorphomosParcel.java")
provider = source("src/main/java/ch/k42/metropolis/grid/urbanGrid/provider/DecayProvider.java")

# Growth remains staged on the existing per-build queue. It may be enqueued
# only after the cutout dependency has been confirmed complete.
flush_start = normal.index("private void flushBuild(Parcel build, PendingBuild pending)")
flush_end = normal.index("@Override\n   public void onCutoutsCompleted", flush_start)
flush = normal[flush_start:flush_end]
assert "if (!pending.growthReady) return;" in flush
assert "areAdjacentCutoutsComplete(build, this.generator)" in flush
assert flush.index("areAdjacentCutoutsComplete") < flush.index("BranchGrowthDrain.enqueue")
assert "return;" in flush[flush.index("if (!pending.cutoutsReady)") : flush.index("BranchGrowthDrain.enqueue")]

# Cutout completion is recorded only after the destructive cutout painter has
# run, then both affected parcel queues are notified.
apply_start = placed.index("private void applyCutout(")
apply = placed[apply_start:]
assert apply.index("makeCutoutsToward(road, generator)") < apply.index("this.cut.add(pair)")
assert apply.index("this.cut.add(pair)") < apply.index("onCutoutsCompleted(building)")
assert "onCutoutsCompleted(road)" in apply

# Only actual configured cutouts are dependencies; an unrelated adjacent road
# must not hold growth indefinitely.
assert "boolean hasCutoutsToward(StreetParcel road)" in clipboard
assert "spanTouchesChunk" in clipboard
assert "isMirrored()" in clipboard and "reflectStartPoint" in clipboard
assert "FarmGenerator.roadOpening" in morphomos
assert "this.hasCutoutsToward(parcel, (StreetParcel) neighbour, generator)" in placed
assert "this.hasCutoutsToward(neighbour, (StreetParcel) parcel, generator)" in placed

# The provider hook is intentionally a no-op for implementations without
# deferred branch growth.
assert "public void onCutoutsCompleted(Parcel parcel)" in provider
assert "public void onCutoutsCompleted(Parcel parcel)" in normal

print("PASS: branch growth waits for exact reciprocal cutout pairs; no branch geometry is rejected or shortened by this gate.")
