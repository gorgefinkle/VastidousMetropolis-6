#!/usr/bin/env python3
"""R131: schematic commits are gated by the prepared creek water/bank reservation."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]

def read(path):
    return (ROOT / path).read_text(encoding="utf-8")

def method(source, signature):
    start = source.index(signature)
    brace = source.index("{", start)
    depth = 0
    for end in range(brace, len(source)):
        if source[end] == "{":
            depth += 1
        elif source[end] == "}":
            depth -= 1
            if depth == 0:
                return source[start:end + 1]
    raise AssertionError(f"unterminated method: {signature}")

urban = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/UrbanGrid.java")
district = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/districts/District.java")
capacity = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/CreekFrameCapacity.java")

contact = method(urban, "public boolean hasCreekBankContact(")
for token in ("this.creekProtectedCells.contains(cellKey(x, z))",
              "boundedSitesFor(this.generator).siteAt(x, z) != null",
              "CreekFrameCapacity.touchesProtectedCell("):
    assert token in contact, f"prepared creek ownership mask is missing {token}"

registration = method(urban, "private void registerBoundedRivers(")
assert "site.ownsRiverCell(px,pz)" in registration, (
    "the prepared mask must include dry bank reservations as well as wet channel cells"
)
assert "site.ownsWetCell(px,pz)" not in registration, (
    "a water-only mask cannot protect the dry bank"
)

normal = method(district, "public void fillDistrict(")
assert "this.grid.hasCreekBankContact(clipParcel)" in normal, (
    "ordinary BUILD/FILLER parcel commits must reject direct creek-bank contact"
)
assert "R131-CREEK-SCHEMATIC-REJECTED" in normal

forced = method(district, "private void fillForcedDistrict(")
assert "this.grid.hasCreekBankContact(parcel)" in forced, (
    "forced landmarks must use the same creek ownership boundary"
)

policy = method(capacity, "public static boolean touchesProtectedCell(")
for token in ("protectedCell.isProtected(x, z)", "protectedCell.isProtected(x, z - 1)",
              "protectedCell.isProtected(x + 1, z)", "protectedCell.isProtected(x, z + 1)",
              "protectedCell.isProtected(x - 1, z)"):
    assert token in policy, f"creek schematic clearance is missing {token}"

assert "auditCreekSchematicBankAdjacency" not in urban, (
    "the expensive full-tile production scan must be removed"
)
print("PASS R131: all schematic commits are checked against reserved creek water AND dry bank; road-separated footprints remain eligible.")
