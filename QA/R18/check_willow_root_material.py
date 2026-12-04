from pathlib import Path

source = Path("src/main/java/ch/k42/metropolis/grid/urbanGrid/forest/BiomeEcology.java").read_text()
def method(start, end):
    a = source.index(start)
    b = source.index(end, a)
    return source[a:b]
root = method("private static void willowRoot(", "private static void fungalStem(")
willow = method("private static void willow(Chunk", "    /** Varied limestone/tuff boulders")
assert "b.setType(Material.OAK_LOG,false)" in root, "original roots must paint as OAK_LOG"
assert "Material.OAK_WOOD" not in root, "root material must not diverge from the tree wood"
assert "log(c,site,x,y,z,Material.OAK_LOG,axis)" in willow, "trunk and boughs must paint as OAK_LOG"
assert "Material.OAK_WOOD" not in willow, "trunk/boughs must not diverge from root material"
print("PASS original Mother Willow roots retained; roots, trunk and branches share OAK_LOG")
