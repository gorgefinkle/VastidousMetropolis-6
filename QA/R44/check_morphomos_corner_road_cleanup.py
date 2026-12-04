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

world = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/layout/WorldLayout.java")
families = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/layout/MorphomosBoundaryFamily.java")
links = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/layout/RuralBoundaryLinks.java")
regions = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/layout/PlanRegions.java")
urban = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/UrbanGrid.java")

corner_reservation = method_body(world, "private void reserveDryFrameCorners(Domain d)")
assert "d.ruralBoundaryRoads.add(key(x,z))" not in corner_reservation, (
    "Morphomos corner reservations must not bypass the canonical family-aware dissolve decision"
)
assert "ownerContext==null || !ownerContext.isMorphomos()" in corner_reservation
assert "single, family-aware dissolution decision" in corner_reservation

same_seam = method_body(world, "private boolean sameCountrysideSeam(Domain d,int x,int z)")
assert "cornerBoundaryFamilyAt" in same_seam
assert "MorphomosBoundaryFamily.sameFamily" in same_seam
corner_family = method_body(world, "private int cornerBoundaryFamilyAt(Domain d,int x,int z)")
assert "kind==ZONE || kind==NATURAL" in corner_family
assert "MorphomosBoundaryFamily.NATURAL" in corner_family
assert "MorphomosBoundaryFamily.of(d.contexts.get(r))" in corner_family

same_family = method_body(families, "public static boolean sameFamily(int left, int right)")
assert "left != NONE && left == right" in same_family

links_family = method_body(links, "private static int boundaryFamilyAt(WorldLayout.Domain d,int x,int z)")
assert "WorldLayout.ZONE || kind==WorldLayout.NATURAL" in links_family
assert "MorphomosBoundaryFamily.NATURAL" in links_family
opposites = method_body(links, "private static boolean sameFamilyOpposite(WorldLayout.Domain d,int x,int z)")
assert "MorphomosBoundaryFamily.sameFamily" in opposites
assert "sameFamilyOpposite(d,x,z)" in links

dissolve = method_body(regions, "public synchronized boolean dissolvedAt(int x, int z)")
assert "this.layout.ruralBoundaryRoadAt(x,z)" in dissolve
assert "this.ruleDissolves(x, z) || !this.kept(x, z, PASSES)" in dissolve
# The corner fix is upstream in world-layout ownership. Do not bolt a second
# dissolve/cleanup pass onto the generation pipeline.
assert urban.count("this.dissolveMorphomosRoads();") == 1

print("PASS: Morphomos corners use the single family-aware dissolve decision; only mixed-family rural boundaries retain road ownership.")
