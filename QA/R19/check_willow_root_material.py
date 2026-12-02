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
assert "b.setType(Material.OAK_WOOD,false)" in root, "directionless roots must paint as OAK_WOOD"
assert "Material.OAK_LOG" not in root, "roots must not carry directional end-grain"
assert "b.setType(Material.OAK_WOOD, false)" in log, "trunk and boughs must paint as OAK_WOOD"
assert "Material.OAK_LOG" not in log, "trunk/boughs must not carry directional end-grain"
assert "willowLog(c,x,y,z,axis)" in willow, "willow callback must route structural wood to OAK_LOG writer"
assert "willowPut(c,x,y,z,Material.OAK_LEAVES)" in willow, "foliage must paint as OAK_LEAVES"
assert "b.setType(mat, false)" in put and "Leaves" in put
assert "writerSite" not in root and "site" not in log and "site" not in put
assert "allowsWillowBlock" not in source, "Mother Willow must not have a per-block ownership veto"
assert "replaceable(b.getType())" in log and "replaceable(b.getType())" in put
assert "existing!=Material.STONE" in root and "existing!=Material.GRASS_BLOCK" in root
print("PASS Mother Willow roots/trunk/boughs use directionless OAK_WOOD; foliage uses persistent OAK_LEAVES")
