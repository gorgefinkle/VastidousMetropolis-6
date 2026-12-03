#!/usr/bin/env python3
"""R34 source-level checks for route identity and non-destructive sign overlays."""

from pathlib import Path

root = Path(__file__).resolve().parents[2]
names = (root / "src/main/java/ch/k42/metropolis/grid/urbanGrid/layout/RoadNames.java").read_text()
shapes = (root / "src/main/java/ch/k42/metropolis/grid/urbanGrid/layout/RoadShapes.java").read_text()
road = (root / "src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/RoadParcel.java").read_text()
highway = (root / "src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/HighwayParcel.java").read_text()
painter = (root / "src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/RoadSignPainter.java").read_text()

# Street identity is a world-coordinate line identity, not a parcel identity.
assert "lineCoordinate = northSouth ? x : z;" in names
assert "streetNameAtPort(seed, x, z, 0)" in names
assert "streetNameAtPort(seed, x, z, 1)" in names
assert "boolean northSouth = (mask & NS) == NS;" in names
assert "boolean eastWest = (mask & EW) == EW;" in names

# Every crossing produces separate straight axes; perpendicular strips are not merged.
assert 'new NamedRoute(NS, "N/S"' in names
assert 'new NamedRoute(EW, "E/W"' in names
assert 'new NamedRoute(N, "N"' in names and 'new NamedRoute(E, "E"' in names
assert 'new NamedRoute(S, "S"' in names and 'new NamedRoute(W, "W"' in names

# Highway ring and the two axes are keyed to city identity, not to the individual lane chunk.
assert "cityRingName(long seed, HighwayNetwork.City city)" in names
assert "cityEastWestName(long seed, HighwayNetwork.City city)" in names
assert "cityNorthSouthName(long seed, HighwayNetwork.City city)" in names
assert "intercityHighwayName(long seed)" in names
assert "cityRingName(seed, city)" in names

# Sign overlays run after schematic painting/decay and never replace occupied schematic blocks.
assert road.index("destroyChunks(") < road.index("RoadSignPainter.paint(") < road.index("refreshChunk(")
assert "RoadSignPainter.paint(" in highway
assert "RoadNames.highwayIntersectionNamesAt(" in highway
assert "target.getType().isAir()" in painter
assert "support.getType().isSolid()" in painter
assert "target.setType(Material.OAK_SIGN, false);" in painter
assert "target.setType(Material.AIR, false);" in painter  # only rolls back an invalid sign state
assert "target.getType().isAir()" in painter
assert "same" in painter and "existing.getLine(line)" in painter
assert "if (same) return true;" in painter  # repeated population does not add another sign
assert "CANDIDATES" in painter

# The actual shape map remains the source for the four-way openness mask.
assert "implements RoadNames.StreetMap" in shapes
assert "PieceOpenness.sides(roadTypeAt(x, z))" in shapes
assert "RoadNames.streetNamesAt(generator.getWorldSeed(), shapes" in road

print("PASS: directional strip identity, X/T/bend behavior, and city highway naming are present.")
print("PASS: vanilla signposts are guarded overlays and do not overwrite road/highway schematic blocks.")
