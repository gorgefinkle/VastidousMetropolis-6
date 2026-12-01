from pathlib import Path

source = Path("src/main/java/ch/k42/metropolis/grid/urbanGrid/forest/BiomeEcology.java").read_text()
def method(start, end):
    a = source.index(start)
    b = source.index(end, a)
    return source[a:b]
root = method("private static void willowRoot(", "private static void fungalStem(")
willow = method("private static void willow(Chunk", "    /** Varied limestone/tuff boulders")
log = method("private static void willowLog(", "    /** Buried Willow anchors")
put = method("private static void willowPut(", "    /** Mother Willow wood")
assert "b.setType(Material.OAK_LOG,false)" in root, "original roots must paint as OAK_LOG"
assert "Material.OAK_WOOD" not in root, "root material must not diverge from the tree wood"
assert "b.setType(Material.OAK_LOG, false)" in log, "trunk and boughs must paint as OAK_LOG"
assert "Material.OAK_WOOD" not in log, "trunk/boughs must not diverge from root material"
assert "willowLog(c,writerSite,x,y,z,axis)" in willow, "willow callback must route structural wood to OAK_LOG writer"
assert "willowPut(c,writerSite,x,y,z,Material.OAK_LEAVES)" in willow, "foliage must paint as OAK_LEAVES"
assert "b.setType(mat, false)" in put and "Leaves" in put
assert "writerSite.allowsWillowBlock(x,z)" in root and "site.allowsWillowBlock(x,z)" in log and "site.allowsWillowBlock(x,z)" in put
print("PASS original Mother Willow roots retained; all roots/trunk/branches use OAK_LOG and foliage uses persistent OAK_LEAVES")
