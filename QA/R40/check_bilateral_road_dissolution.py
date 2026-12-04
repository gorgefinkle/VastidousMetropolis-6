from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]

def read(path):
    p = ROOT / path
    if not p.is_file():
        raise AssertionError(f"missing source: {path}")
    return p.read_text(encoding="utf-8")

def method_body(source, signature):
    start = source.index(signature)
    brace = source.index("{", start)
    depth = 0
    for i in range(brace, len(source)):
        if source[i] == "{":
            depth += 1
        elif source[i] == "}":
            depth -= 1
            if depth == 0:
                return source[brace:i + 1]
    raise AssertionError(f"unterminated method: {signature}")

urban = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/UrbanGrid.java")
capacity = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/CreekFrameCapacity.java")
ownership = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/CreekRoadOwnership.java")
shapes = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/layout/RoadShapes.java")
regions = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/layout/PlanRegions.java")

assert "plannedKind == WorldLayout.STREET && survivingPlannedStreet" in capacity
assert "plannedKind == WorldLayout.LANE" in capacity
assert "plannedKind == WorldLayout.BLOCK && belongsToOriginalBlock" in capacity
assert "preservesCreekOwnedBlock" in ownership
assert "plannedKind == WorldLayout.STREET" not in method_body(
    ownership, "public static boolean preservesCreekOwnedBlock")
assert "|| plannedKind == WorldLayout.STREET" not in method_body(
    ownership, "public static boolean protectsFromPrune")

handoff = method_body(urban, "private void dissolveMorphomosRoads()")
assert "CreekRoadOwnership.preservesCreekOwnedBlock" in handoff
assert "this.isAcceptedCreekLocalRoad(x, z)" in handoff

accepted = method_body(urban, "public boolean isAcceptedCreekLocalRoad(int x, int z)")
assert "this.isDissolvedPlannedStreet(x,z)" in accepted
dissolved = method_body(urban, "private boolean isDissolvedPlannedStreet(int x, int z)")
assert "planned.kindAt(x,z) != WorldLayout.STREET" in dissolved
assert "shapes.isRoadStreet(x,z)" in dissolved

setter = method_body(urban, "public void setParcel(int chunkX, int chunkZ, Parcel parcel)")
assert "this.isAcceptedCreekLocalRoad(chunkX,chunkZ)" in setter
assert "creekPerimeterCells.contains(cellKey(chunkX,chunkZ))" not in setter

prune = method_body(urban, "private void retireCreekRoadBranches()")
assert "survivingPlannedStreet" in prune
assert "this.isDissolvedPlannedStreet(cx,cz)" in prune
assert "CreekRoadOwnership.protectsFromPrune" in prune
assert "committed != null && committed.isCityRoadCell(cx,cz)" not in prune

assert "CreekFrameCapacity.allows(planned,other==block,survivingPlannedStreet)" in urban

road_neighbour = method_body(urban, "private boolean creekRoadNeighbor(int x, int z)")
assert "this.isDissolvedPlannedStreet(x,z)" in road_neighbour

approach = method_body(urban, "private java.util.List<int[]> creekApproachPath(CreekBand band, int along, int across)")
assert "this.isDissolvedPlannedStreet(x,z)" in approach
assert "this.isDissolvedPlannedStreet(nx,nz)" in approach

reciprocal = method_body(urban, "private boolean hasReciprocalPlannedRoadNeighbour(int x, int z, Set<Long> excluded)")
assert "this.isDissolvedPlannedStreet(x,z)" in reciprocal
assert "this.isDissolvedPlannedStreet(nx,nz)" in reciprocal

reachability = method_body(urban, "private boolean roadLeadsSomewhere(int x, int z, Set<Long> deck)")
assert "this.isDissolvedPlannedStreet(x,z)" in reachability
assert "this.isDissolvedPlannedStreet(nx,nz)" in reachability

# Current and neighboring road types both use the same immutable dissolution map.
assert "this.layout.kindAt(x, z) == WorldLayout.STREET && !this.regions.dissolvedAt(x, z)" in shapes
joins = method_body(shapes, "private boolean joins(int x, int z, int dir)")
assert "!this.regions.dissolvedAt(nx, nz)" in joins

decision = method_body(regions, "private boolean decide(int x, int z)")
assert "for (int dx = -1; dx <= 1; dx++)" in decision
assert "for (int dz = -1; dz <= 1; dz++)" in decision
assert "return MorphomosBoundaryFamily.shouldDissolve" in decision

print("PASS: creek handoffs cannot resurrect dissolved streets; creek routing and reciprocal joins consult the same bilateral plan.")
