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
blockstate = source("src/main/resources/street-sign-pack/assets/minecraft/blockstates/note_block.json")
board_model = source("src/main/resources/street-sign-pack/assets/metropolis/models/block/street_sign_board.json")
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
     "sign assemblies must retain Metropolis ownership metadata")
must("support.getType().isSolid()" in placer
     and "above.isPassable() && above2.isPassable()" in placer
     and "|| !this.customModelsAvailable" not in placer,
     "sign eligibility must retain the original solid-surface and clear-headroom criteria without requiring ResourcePackManager")
must("Material.IRON_CHAIN" in placer and "chain.setAxis(Axis.Y)" in placer,
     "post must use two ordinary vertical iron-chain blocks")
must("Material.NOTE_BLOCK" in placer and "municipal_sign_wing" in placer
     and "onMunicipalSignWingBreak" in placer and "BlockBreakEvent" in placer,
     "each sign wing must be an independently breakable custom block")
must("ItemDisplay" not in placer and "BlockDisplay" not in placer,
     "sign boards and post must not be display-entity proxies")
must("TextDisplay.class" in placer and "for (int face = 0; face < 2; face++)" in placer,
     "each custom board must show lettering on both faces")
must("abbreviateForBoard" in placer and 'case "STREET" -> "ST"' in placer
     and 'case "HIGHWAY", "ROUTE" -> "HWY"' in placer,
     "street affixes must be abbreviated for fixed-size sign lettering")
must('new TextLayout(abbreviateForBoard(value), 3.0f, 0.50f, 0.125f, false)' in placer
     and "float scale = 0.86f" in placer,
     "every board and its lettering must keep fixed dimensions and scale")
must('cityEastWestSuffix", "Boulevard"' in highway_names
     and 'cityNorthSouthSuffix", "Boulevard"' in highway_names,
     "inner highway axes must use boulevard naming")
must("namedStreetSuffixes: [Street, Avenue, Road, Boulevard, Drive, Lane, Way, Court, Highway]" in sign_config,
     "street naming variety must use the requested standard affix pool")
must("municipal_sign_revision" in placer and "revisionSignature" in placer,
     "owned signs must refresh when route names or visual settings change")
must("entity instanceof Display" in placer,
     "foreign display-based signs must block placement without being modified")

must("hasReciprocalPlannedRoadNeighbour(x, z)" in urban_grid
     and "hasReciprocalPlannedRoadNeighbour(nx, nz, deck)" in urban_grid,
     "creek approach selection and bridge pruning must both accept short reciprocal road landings")
must("CreekApproachTopology" in urban_grid and ".hasReciprocalRoadNeighbour" in urban_grid
     and "excludedSides" in creek_topology,
     "bridge-deck cells must be excluded from reciprocal landing validation")

must('"instrument=harp,note=20,powered=false"' in blockstate
     and '"instrument=harp,note=21,powered=false"' in blockstate
     and "metropolis:block/street_sign_board" in blockstate,
     "custom note-block states must render the sign board model in both board orientations")
must('"from": [' in board_model and '"to": [' in board_model
     and "-16" in board_model and "32" in board_model,
     "board model must keep one fixed, wide, shallow block geometry")
must('"assets/minecraft/blockstates/note_block.json"' in rsp
     and '"assets/metropolis/models/block/street_sign_board.json"' in rsp,
     "the custom blockstate and block model must be installed in the contributed pack")

must("registerLocalResourcePack" in rsp and "Metropolis/street-sign-pack" in rsp
     and "reloadResourcePack" in rsp,
     "Metropolis assets must register and trigger a ResourcePackManager merge")
must(".setCustomName(" not in placer and ".customName(" not in placer,
     "municipal sign lettering must never use an entity custom-name/player-nametag path")
must("TextDisplay.class" in placer and "Display.Billboard.FIXED" in placer
     and "setRotation(faceYaw, 0f)" in placer,
     "dynamic lettering must remain fixed to the physical sign faces, not billboard above an entity")
must("ResourcePackManager" in plugin_yml, "ResourcePackManager must be a soft dependency")
must("ResourcePackContribution.install(this);" in plugin,
     "resource-pack contribution must initialize during plugin enable")
must('"min_format": [88, 0]' in pack_meta and '"max_format": [88, 0]' in pack_meta,
     "resource pack must declare the 26.2 format")

print("PASS municipal signage source audit: lifecycle, ownership, voxel lettering, route roles, creek landings and pack registration")
