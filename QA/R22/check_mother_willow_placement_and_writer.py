from pathlib import Path

bio = Path("src/main/java/ch/k42/metropolis/grid/urbanGrid/forest/BiomeEcology.java").read_text()
forest = Path("src/main/java/ch/k42/metropolis/grid/urbanGrid/forest/ForestGenerator.java").read_text()
geo = Path("src/main/java/ch/k42/metropolis/grid/urbanGrid/forest/MotherWillowGeometry.java").read_text()
layers = Path("src/main/java/ch/k42/metropolis/grid/urbanGrid/wild/WildLayers.java").read_text()
generator = Path("src/main/java/ch/k42/metropolis/generator/MetropolisGenerator.java").read_text()

# The selected trunk base must be a real point in the canonical Bloomlands
# province and pass the one-time root-site parcel check.
assert "return pick(wild,x,z,seed)==WildBiome.BLOOMLANDS;" in bio
assert "static TreeSite willowRootSite(MetropolisGenerator generator, int x, int z)" in forest
assert "wildBiomeOwner(generator, x >> 4, z >> 4)" in forest
assert "ForestGenerator.willowRootSite(generator,x,z)" in bio
assert "rootSite.allows(x,z)" in bio
assert "int[] bloomlandsProvinceCenter(int worldX, int worldZ)" in layers
assert "bloomlandsProvinceCenter(wild,x,z)" in bio
assert "cachedMotherWillowSite(" in bio
assert "MAX_MOTHER_WILLOW_ROOT_CACHE" in bio

# Cross-parcel canopy slices are dispatched from the central chunk populator
# AFTER the target parcel has populated. This path is not forest-only.
post = generator.index("grid.postPopulate(chunk);")
dispatch = generator.index("BiomeEcology.decorateMotherWillowChunk(chunk, MetropolisGenerator.this);")
assert post < dispatch
assert "if (grid instanceof UrbanGrid)" in generator[post:dispatch]
assert "decorateMotherWillowChunk(Chunk chunk,MetropolisGenerator generator)" in bio
assert "willow(chunk,terrainSite,root.x(),root.z(),seed);" in bio
assert "MotherWillowGeometry.horizontalReachFor(rootGround,maxHeight)" in bio

# The geometry proposal itself is not gated by forest/farm/road ownership or
# by the target biome. The base has the Bloomlands test; the canopy has none.
willow_start = bio.index("private static void willow(Chunk")
willow_end = bio.index("/** Varied limestone/tuff boulders", willow_start)
willow = bio[willow_start:willow_end]
assert "willowRoot(c,terrainSite,x,y,z,axis)" in willow
assert "willowLog(c,x,y,z,axis)" in willow
assert "willowPut(c,x,y,z,Material.OAK_LEAVES)" in willow
assert "site.allows(" not in willow
assert "public boolean allows(int x,int z){return true;}" in willow
assert "allowsWillowBlock" not in forest and "allowsWillowBlock" not in bio
assert "if(!sourceCircleIntersects" in geo
assert "horizontalReachFor(int groundY,int buildMaxHeight)" in geo

# Natural surface replacement is retained: foliage uses replaceable blocks,
# logs can replace the tree's own leaves, and buried anchors use natural soil/rock.
for method in ("willowPut", "willowLog", "willowRoot"):
    start = bio.index("private static void " + method + "(")
    following = bio.find("private static void ", start + 20)
    body = bio[start:following if following >= 0 else len(bio)]
    assert "inChunk(c,x,z)" in body and "validVegetationY" in body, method
    assert "allows(" not in body and "allowsWillowBlock" not in body, method
assert "if (!replaceable(b.getType())) return;" in bio
assert "if (!replaceable(b.getType()) && b.getType() != Material.OAK_LEAVES" in bio
assert "existing!=Material.STONE" in bio and "existing!=Material.GRASS_BLOCK" in bio

# The old forest-only tree invocation must not remain in decorate().
# Find the end of this Java method by balancing braces; the central dispatcher
# is intentionally declared earlier in the source file.
decorate_start = bio.index("public static void decorate(Chunk")
decorate_open = bio.index("{", decorate_start)
depth = 0
decorate_end = None
for pos in range(decorate_open, len(bio)):
    if bio[pos] == "{":
        depth += 1
    elif bio[pos] == "}":
        depth -= 1
        if depth == 0:
            decorate_end = pos + 1
            break
assert decorate_end is not None
ordinary = bio[decorate_start:decorate_end]
assert "willow(" not in ordinary
print("PASS Bloomlands-only root election; cross-parcel canopy dispatch after parcel completion; no canopy owner/biome mask; natural replacement guards retained")

# Regression: a failed root lookup can be temporary. A road/farm callback may
# discover a province before its actual Bloomlands forest chunk is considered;
# it must never permanently memoize that miss for the whole province.
cache_start = bio.index("private static MotherWillowRootPosition cachedMotherWillowSite(")
cache_end = bio.index("private static MotherWillowRoot motherWillowSite(", cache_start)
cache = bio[cache_start:cache_end]
assert "if (root == null) return null;" in cache
assert "NO_MOTHER_WILLOW_ROOT" not in bio
assert "int centerX,int centerZ,int preferredX,int preferredZ" in cache
assert "centerX,centerZ,preferredX,preferredZ,seed,maxHeight" in cache
assert "motherWillowRootAt(" in bio
assert "preferredX,preferredZ" in bio
print("PASS temporary root misses are retried; the discovered Bloomlands column is tested first")

# The real biome-generating forest chunk must be able to nominate its own
# exact Bloomlands column, independently of the wider neighbor-slice scan.
assert "ForestGenerator.willowRootSite(generator,bx+8,bz+8)" in bio
assert "localSearch:" in bio
assert "for(int lx=0;lx<16;lx++)for(int lz=0;lz<16;lz++)" in bio
assert "if(pick(wild,x,z,seed)!=WildBiome.BLOOMLANDS)continue;" in bio
assert "center[0],center[1],x,z,seed,maxHeight" in bio
print("PASS a forest-owned Bloomlands chunk elects its Godtree from its own biome columns")

# Production-pick Bloomlands fringe columns must resolve to a nearby canonical
# rare-cell province rather than being silently skipped at the edge.
assert "for(int radius=64;radius<=384;radius+=64)" in bio
assert "int[] direct=(int[])m.invoke(wild,x,z);" in bio
assert "int[] nearby=(int[])m.invoke(" in bio
print("PASS selected Bloomlands fringe columns resolve back to a canonical province")
