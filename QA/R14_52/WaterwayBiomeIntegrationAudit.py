from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]

def source(path):
    return (ROOT / path).read_text(encoding="utf-8")

wild_enum = source("src/main/java/ch/k42/metropolis/grid/urbanGrid/wild/WildBiome.java")
painter = source("src/main/java/ch/k42/metropolis/grid/urbanGrid/wild/WaterwayBiomePainter.java")
names = source("src/main/java/ch/k42/metropolis/grid/urbanGrid/wild/BiomeNames.java")
features = source("src/main/java/ch/k42/metropolis/grid/urbanGrid/wild/WildernessFeatures.java")
river = source("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/RiverParcel.java")
ocean = source("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/OceanParcel.java")
lake = source("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/LakeParcel.java")
bridge = source("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/BridgeParcel.java")
shore = source("src/main/java/ch/k42/metropolis/grid/urbanGrid/forest/ForestGenerator.java")

# WildBiome ordinals are a persisted land-habitat contract. Aquatic identities
# must not be appended to this enum or shift its existing entries.
expected_land_order = [
    'FOREST("forest"', 'MOUNTAINS("mountains"', 'DESERT("desert"',
    'MESA("mesa"', 'DRY_FOREST("dryForest"', 'RAINFOREST("rainforest"',
    'PRAIRIE("prairie"', 'WETLANDS("wetlands"', 'OLD_GROWTH("oldGrowth"',
    'DECIDUOUS("deciduous"', 'COASTAL_DUNES("coastalDunes"',
    'VOLCANIC_BARRENS("karstlands"', 'BLOOMLANDS("bloomlands"',
]
positions = [wild_enum.index(token) for token in expected_land_order]
assert positions == sorted(positions), "WildBiome ordinal order changed"
assert "RIVER(" not in wild_enum and "OCEAN(" not in wild_enum
assert "CREEK(" not in wild_enum and "STREAM(" not in wild_enum and "LAKE(" not in wild_enum
assert "public static final WildBiome[] ALL = values();" in wild_enum

# One shared painter consumes the canonical per-column hydrology decision,
# checks that the water was actually carved, and writes native Bukkit biomes.
assert "sample.hasWaterSurface()" in painter
assert "sample.waterY()" in painter and "Material.WATER" in painter
assert "world.setBiome(sample.blockX(), sample.blockZ(), biome)" in painter
for feature in ("OCEAN", "RIVER", "CREEK", "LAKE", "STREAM"):
    assert "case " + feature + ":" in painter, "Missing aquatic feature: " + feature
assert "OceanDepthTier.getTier(sample.depth())" in painter
assert "BiomeNames.deepOcean()" in painter and "BiomeNames.ocean()" in painter
assert 'resolve(Biome.OCEAN, "OCEAN")' in names
assert 'resolve(ocean(), "DEEP_OCEAN")' in names

# The ocean's hydrology identity must use the exact merged coast/river field
# that OceanParcel carves, not the ocean-only coastline.
ocean_sample = features[features.index("HydrologySample oceanCandidate=null;"):]
ocean_sample = ocean_sample[:ocean_sample.index("HydrologySample riverCandidate=null;")]
assert "sample.distanceInside" in ocean_sample
assert "sample.columnDepth" in ocean_sample
assert "ocean.oceanDistanceInsideShoreBlock(px,pz)" not in ocean_sample

# Exact open-water geometry outranks chunk-level bank ownership, so a creek
# or stream crossing a river/ocean-zone chunk is not hidden by the larger zone.
sample_method = features[features.index("public HydrologySample sampleAt("):]
sample_method = sample_method[:sample_method.index("@Override\n   public boolean lakeOrBankAt")]
open_returns = [
    sample_method.index("if(oceanCandidate.openWater())return oceanCandidate;"),
    sample_method.index("if(open)return riverCandidate;"),
    sample_method.index("if(open)return creekCandidate;"),
    sample_method.index("if(open)return lakeCandidate;"),
    sample_method.index("if(open)return streamCandidate;"),
]
bank_fallback = sample_method.index("// If this is only a bank column")
assert open_returns == sorted(open_returns)
assert open_returns[-1] < bank_fallback

# All water owners invoke the same painter after carving; no independent
# river/ocean biome stamping is left behind.
assert river.index("carveColumnWithCreeks(world,columnRiver,this.grid,rand,x,z)") < river.index(
    "WaterwayBiomePainter.paintOpenWaterColumn(world,sample)")
assert "WaterwayBiomePainter.paintOpenWaterColumn(world,sample)" in lake
assert lake.index("paintWaterColumn(world,x,z,minY,maxY,waterY,sample.depth(),lake)") < lake.index(
    "WaterwayBiomePainter.paintOpenWaterColumn(world,sample)")
assert "WaterwayBiomePainter.paintOpenWaterColumn(world, waterField, x, z)" in ocean
assert "WaterwayBiomePainter.paintOpenWaterColumn(world, waterField, baseX + lx, baseZ + lz)" in bridge
assert bridge.index("OceanParcel.carveColumn(world, ocean, this.grid, rand, baseX + lx, baseZ + lz)") < bridge.index(
    "WaterwayBiomePainter.paintOpenWaterColumn(world, waterField, baseX + lx, baseZ + lz)")
assert bridge.index("RiverParcel.carveColumnWithCreeks(world, river, this.grid, rand, baseX + lx, baseZ + lz)") < bridge.index(
    "WaterwayBiomePainter.paintOpenWaterColumn(world, waterField, baseX + lx, baseZ + lz)")
assert "world.setBiome" not in river and "world.setBiome" not in ocean

# Shore painting remains a land-only responsibility; open water is not
# recolored by the shoreline/forest pass.
assert "if (oceanShore && grid.getOceanProvider().sample(x, z).distanceInside > 0.0)" in shore
assert "open water is exclusively the ocean painter's property" in shore

print("WaterwayBiomeIntegrationAudit PASS: canonical hydrology drives river, creek, stream, lake and ocean biome painting; land ordinals preserved.")
