#!/usr/bin/env python3
"""R131 gate: creek-zone one-chunk fallbacks cannot bypass the four-road wrapper."""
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
capacity = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/CreekFrameCapacity.java")
assign = method(urban, "private void assignCreekNaturalGround(")

# The early creek-zone shoulder path must check all four actual planned road
# sides before it constructs and fills a one-chunk schematic district.
for side in ("north", "south", "west", "east"):
    require = f"this.creekPlannedDryRoad(layout, water, "
    assert require in assign, "creek shoulder path is missing planned-road checks"
for token in (
    "x, z - 1", "x, z + 1", "x - 1, z", "x + 1, z",
    "CreekFrameCapacity.fullyWrapped(north, south, east, west)",
    "if (!wrapped)",
    "new TerrainFallbackParcel(",
    "[R131-CREEK-SLIVER-FILLER-BLOCKED]",
    "owner=CITY_TERRAIN",
):
    assert token in assign, f"early creek shoulder fallback is missing {token}"

blocked = assign.index("if (!wrapped)")
fallback = assign.index("new TerrainFallbackParcel(", blocked)
blocked_return = assign.index("return;", fallback)
district = assign.index("District district = new District();")
district_fill = assign.index("district.fillDistrict();")
assert blocked < fallback < blocked_return < district < district_fill, (
    "an unwrapped city-ring shoulder must become non-schematic terrain before any District is filled"
)
assert "district.setRoadSides(north, south, east, west);" in assign, (
    "the wrapped one-chunk district must carry its actual frontage flags"
)
assert "CITY_DISTRICT_WRAPPED" in assign, "successful one-chunk districts must be explicitly marked wrapped"

assert "return north && south && east && west;" in capacity, (
    "four-sided wrapper policy must reject any missing road side"
)
assert "SchematicType.FILLER" not in assign, "the fallback must not manufacture a filler schematic"


# The finished parcel grid is checked AFTER bridge conversion and dead creek
# road retirement, so a later road mutation cannot silently remove frontage.
audit = method(urban, "private void auditCreekSchematicBankAdjacency(")
for token in (
    "parcel instanceof ClipboardParcel",
    "neighbor instanceof RiverParcel",
    "this.creekCarriers.contains(carrier)",
    "carrier.isRiverOrBank(nx, nz)",
    "[R131-CREEK-SCHEMATIC-BANK-ADJACENCY]",
):
    assert token in audit, f"final creek schematic/bank audit is missing {token}"

pipeline = method(urban, "private void placeFromPlan(")
assert pipeline.index("this.retireCreekRoadBranches();") < pipeline.index(
    "this.auditCreekSchematicBankAdjacency();"
), "final schematic/bank audit must run after creek road retirement"

print("PASS R131: creek shoulder filler can only run inside a complete four-road wrapper; exposed urban shoulders remain city-context terrain.")
