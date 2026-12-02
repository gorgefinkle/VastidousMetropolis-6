#!/usr/bin/env python3
"""Regression checks: port candidate selection runs after every road-removal stage."""

from pathlib import Path

root = Path(__file__).resolve().parents[2]
urban = (root / "src/main/java/ch/k42/metropolis/grid/urbanGrid/UrbanGrid.java").read_text()
planner = (root / "src/main/java/ch/k42/metropolis/grid/urbanGrid/ocean/OceanPortPlanner.java").read_text()

# The main Morphomos dissolution must complete before district fill and all
# subsequent road cleanup. Port planning is deliberately later than BOTH
# creek bridge conversion and dead-branch retirement.
dissolve = urban.index("this.dissolveMorphomosRoads();")
district_fill = urban.index("for (IDistrict district : new HashSet<>(this.districtSet))")
bridge_conversion = urban.index("this.convertRoadsToBridges();")
creek_retirement = urban.index("this.retireCreekRoadBranches();")
port_selection = urban.index("OceanPortPlanner.place(this, this.generator, this.root.X, this.root.Y);")

assert dissolve < district_fill < bridge_conversion < creek_retirement < port_selection
assert urban.count("OceanPortPlanner.place(") == 1

# Candidate discovery and commitment must both happen inside the one delayed
# planner call; candidate selection reads only the finalized parcel grid.
scan = planner.index("for (int z = tileZ + 4;")
first_commit = planner.index("OceanPortReclaim.commit(grid, annex);")
assert scan < first_commit
assert "if (p instanceof RoadParcel)" in planner
assert "return ((RoadParcel) p).resolveRoadType() == null ? -1 : d;" in planner

# Port planning must not repair or rewrite road infrastructure.
assert "setParcel(" not in planner
assert "new RoadParcel(" not in planner

print("PASS: port candidates and reservations run after Morphomos dissolution, bridge conversion, and creek road retirement.")
print("PASS: port planner only reads finalized roads; it does not rewrite street/highway infrastructure.")
