#!/usr/bin/env python3
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]

def source(path: str) -> str:
    return (ROOT / path).read_text(encoding="utf-8")

generator = source("src/main/java/ch/k42/metropolis/generator/MetropolisGenerator.java")
placer = source("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/MunicipalSignPlacer.java")
topology = source("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/StreetRouteTopology.java")
street_index = source("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/CityStreetRouteIndex.java")
highway_names = source("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/HighwayRouteNames.java")
urban_grid = source("src/main/java/ch/k42/metropolis/grid/urbanGrid/UrbanGrid.java")
creek_topology = source("src/main/java/ch/k42/metropolis/grid/urbanGrid/layout/CreekApproachTopology.java")
rsp = source("src/main/java/ch/k42/metropolis/plugin/ResourcePackContribution.java")
plugin = source("src/main/java/ch/k42/metropolis/plugin/MetropolisPlugin.java")
plugin_yml = source("src/main/resources/plugin.yml")
pack_meta = source("src/main/resources/street-sign-pack/pack.mcmeta")
sign_config = source("src/main/resources/config.yml")

def must(condition: bool, message: str) -> None:
    if not condition:
        raise AssertionError(message)

paint = generator.index("grid.postPopulate(chunk);")
signs = generator.index("getMunicipalSignPlacer().populate(chunk, urbanGrid);")
willow = generator.index("BiomeEcology.decorateMotherWillowChunk(chunk, MetropolisGenerator.this);")
must(paint < signs < willow, "signs must be placed after chunk post-population and before populate completion")

must("StreetRouteTopology.components(masks)" in street_index,
     "city street names must derive from connected route topology")
must('ordinal(number++) + " Street"' in street_index,
     "X-running city streets must receive ordinal street names")
must("STREET_ROOTS" in street_index and "STREET_SUFFIXES" in street_index,
     "Z-running city streets must receive distinct named-street labels")
must("city:" in street_index, "route IDs must include city identity")

must("CITY_RING" in highway_names and "CITY_EAST_WEST" in highway_names
     and "CITY_NORTH_SOUTH" in highway_names and "INTERCITY_CONNECTOR" in highway_names,
     "highway naming must remain separate from the numbered/named street axes")
must("world:intercity-connector" in highway_names,
     "outer/intercity connectors must share one route identity")

must("municipal_sign_owner" in placer and "municipal_sign_assembly" in placer,
     "assemblies need Metropolis ownership and deterministic assembly metadata")
must("entity.remove()" in placer and "OWNER_VALUE.equals(data.get(this.ownerKey" in placer,
     "cleanup may only remove the exact Metropolis-owned partial assembly")
must('world.getBlockAt(x, baseY, z).setType(Material.SMOOTH_STONE, false)' in placer
     and 'chain.setAxis(Axis.Y)' in placer
     and 'world.getBlockAt(x, baseY + 1, z).setBlockData(chain, false)' in placer
     and 'world.getBlockAt(x, baseY + 2, z).setBlockData(chain, false)' in placer,
     "the post footing and both vertical chain segments must be ordinary placed vanilla blocks")
must("BlockDisplay" not in placer and "spawnGlyphs" not in placer and "glyphRows" not in placer,
     "no proxy block displays or voxel-glyph block geometry may be used for municipal signs")
must("ItemDisplay.class" in placer and "TextDisplay.class" in placer
     and "spawnTextFaces" in placer and "for (int face = 0; face < 2; face++)" in placer,
     "only the sign board uses the custom item model, with readable text entities on both faces")
asset_list = rsp.split("ASSETS = List.of(", 1)[1].split(");", 1)[0]
must('new NamespacedKey(this.plugin, "street_sign_board")' in placer
     and "street_sign_pole" not in asset_list
     and rsp.count("street_sign_pole.json") == 2
     and "Files.deleteIfExists" in rsp,
     "the resource pack contains only a custom sign board and cleans obsolete pole models from upgrades")
must("Material.SMOOTH_STONE" in placer and "Material.IRON_CHAIN" in placer
     and "smooth-stone-chain-post-custom-boards-two-sided-text-v4" in placer,
     "the agreed smooth-stone footing and two-chain post must be preserved")
must("boardHeight: 2.45" in sign_config,
     "the sign blades must be configured above player head height")
must("facingYaw(label.direction)" in placer and "textDisplay.setRotation(faceYaw, 0f)" in placer,
     "the two readable text faces must oppose each other and align with their route direction")
must("maximumPlateLength" in placer and "splitAtBestSpace" in placer,
     "long street names must wrap instead of being clipped")
must("plateHeight" in placer and "plateThickness" in placer and "multilinePlateHeight" in placer,
     "plate geometry must remain adjustable instead of being baked into one model size")
must("municipal_sign_revision" in placer and "revisionSignature" in placer,
     "owned signs must refresh when route names or visual settings change")
must("entity instanceof Display" in placer and "entity instanceof ArmorStand" not in placer,
     "foreign display-based signs must block placement without being modified")

must("hasReciprocalPlannedRoadNeighbour(x, z)" in urban_grid
     and "hasReciprocalPlannedRoadNeighbour(nx, nz, deck)" in urban_grid,
     "creek approach selection and bridge pruning must both accept short reciprocal road landings")
must("CreekApproachTopology" in urban_grid and ".hasReciprocalRoadNeighbour" in urban_grid
     and "excludedSides" in creek_topology,
     "bridge-deck cells must be excluded from reciprocal landing validation")

must("registerLocalResourcePack" in rsp and "Metropolis/street-sign-pack" in rsp,
     "Metropolis assets must register through ResourcePackManager")
must("ResourcePackManager" in plugin_yml, "ResourcePackManager must be a soft dependency")
must("ResourcePackContribution.install(this);" in plugin,
     "resource-pack contribution must initialize during plugin enable")
must('"min_format": [88, 0]' in pack_meta and '"max_format": [88, 0]' in pack_meta,
     "resource pack must declare the 26.2 format")

print("PASS municipal signage source audit: lifecycle, ownership, voxel lettering, route roles, creek landings and pack registration")
