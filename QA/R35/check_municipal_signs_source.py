#!/usr/bin/env python3
"""Retained R35 route/topology regression plus R48 visible renderer checks."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]

def source(path: str) -> str:
    return (ROOT / path).read_text(encoding="utf-8")

generator = source("src/main/java/ch/k42/metropolis/generator/MetropolisGenerator.java")
placer = source("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/MunicipalSignPlacer.java")
street_index = source("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/CityStreetRouteIndex.java")
highway_names = source("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/HighwayRouteNames.java")
urban_grid = source("src/main/java/ch/k42/metropolis/grid/urbanGrid/UrbanGrid.java")
creek_topology = source("src/main/java/ch/k42/metropolis/grid/urbanGrid/layout/CreekApproachTopology.java")
plugin_yml = source("src/main/resources/plugin.yml")
sign_config = source("src/main/resources/config.yml")

def must(condition: bool, message: str) -> None:
    if not condition:
        raise AssertionError(message)

# Route naming and eligibility.
must("StreetRouteTopology.components(masks)" in street_index,
     "city street names must derive from connected route topology")
must('ordinal(number++) + " Street"' in street_index,
     "X-running city streets must receive ordinal street names")
must("STREET_ROOTS" in street_index and "STREET_SUFFIXES" in street_index
     and '"city:"' in street_index,
     "Z-running streets must have distinct route IDs and named labels")
must("CITY_RING" in highway_names and "CITY_EAST_WEST" in highway_names
     and "CITY_NORTH_SOUTH" in highway_names and "INTERCITY_CONNECTOR" in highway_names,
     "highway route classes and naming must remain separate from city streets")
must("world:intercity-connector" in highway_names,
     "outer/intercity connectors must share one route identity")

# Placement runs after the road has completed its final paste/decay/sidewalk pass.
paint = generator.index("grid.postPopulate(chunk);")
signs = generator.index("getMunicipalSignPlacer().populate(chunk, urbanGrid);")
willow = generator.index("BiomeEcology.decorateMotherWillowChunk(chunk, MetropolisGenerator.this);")
must(paint < signs < willow, "signs must be placed after roads finish and before the chunk lifecycle completes")
must("generator.streetSigns.enabled" in placer
     and "RoadType piece = shapes.roadTypeAt(chunkX, chunkZ)" in placer
     and 'piece.name().startsWith("HIGHWAY_")' in placer
     and 'piece.name().startsWith("STREET_")' in placer,
     "sign placement must respect the configured switch and only target road-network cells")
must("support.getType().isSolid()" in placer
     and "above.isPassable() && above2.isPassable()" in placer,
     "sign surfaces must be located on real, clear road/sidewalk ground")

# R48 renderer: no item model or pack-readiness gate.
for forbidden in ("ResourcePackContribution", "PlayerResourcePackStatusEvent", "PlayerChunkLoadEvent",
                  "showToResourcePackReadyPlayers", "ItemDisplay", "setItemModel",
                  "setVisibleByDefault(false)"):
    must(forbidden not in placer, f"old pack-gated sign renderer remains: {forbidden}")
must("display.setVisibleByDefault(true)" in placer
     and "hitbox.setVisibleByDefault(true)" in placer,
     "every client must receive the board, post, lettering and hitboxes without pack status")
must("Material.STONE_SLAB" in placer and "Material.IRON_BLOCK" in placer
     and "Material.LIME_CONCRETE" in placer and "BlockDisplay.class" in placer,
     "the sign needs a visible base/mast, lime board and iron frame")
must("TextDisplay.class" in placer and "for (int face = 0; face < 2; face++)" in placer
     and "textDisplay.setRotation(faceYaw, 0f)" in placer,
     "road lettering must render on both faces of each board")
must('new TextLayout(abbreviateForBoard(value), 3.0f, 0.50f, 0.125f, false)' in placer
     and 'case "STREET" -> "ST"' in placer
     and 'case "HIGHWAY", "ROUTE" -> "HWY"' in placer,
     "each board must retain fixed dimensions and readable road suffix abbreviations")
must("municipal_sign_owner" in placer and "municipal_sign_assembly" in placer
     and "municipal_sign_revision" in placer,
     "all new parts must retain stable Metropolis ownership and revision metadata")
must("entity instanceof Display" in placer,
     "foreign display-based signs must block placement without being modified")
must("onMunicipalSignWingAttack" in placer and "PrePlayerAttackEntityEvent" in placer
     and "onMunicipalSignWingInteract" in placer and "PlayerInteractEntityEvent" in placer,
     "sign boards must remain manually removable without a world-block carrier")
must("removeLegacyNoteBlockCarriers" in placer
     and '"NOTE_BLOCK".equals(board.getType().name())' in placer,
     "only exact recorded pre-R41 carriers may be removed during migration")
must("postSpaceClear" in placer and "Material.IRON_CHAIN" in placer,
     "R45 posts must be safely upgraded without treating the old thin chain as the new signpost")

# Existing chunks are repaired; route and creek ownership systems remain unchanged.
must("event.isNewChunk()" in placer and "generator.getGridProvider().getGrid(chunkX, chunkZ)" in placer
     and "this.populate(loaded, urban)" in placer,
     "already-generated chunks must be repaired when loaded")
must("hasReciprocalPlannedRoadNeighbour(x, z)" in urban_grid
     and "hasReciprocalPlannedRoadNeighbour(nx, nz, deck)" in urban_grid,
     "creek approach selection and bridge pruning must preserve reciprocal road landings")
must("CreekApproachTopology" in urban_grid and ".hasReciprocalRoadNeighbour" in urban_grid
     and "excludedSides" in creek_topology,
     "bridge-deck cells must remain excluded from reciprocal landing validation")
must('cityEastWestSuffix", "Boulevard"' in highway_names
     and 'cityNorthSouthSuffix", "Boulevard"' in highway_names,
     "inner highway axes must retain boulevard naming")
must("namedStreetSuffixes: [Street, Avenue, Road, Boulevard, Drive, Lane, Way, Court, Highway]" in sign_config,
     "street suffix variation must retain the configured standard pool")
must("load: startup" in plugin_yml, "the plugin must retain startup generator loading")

print("PASS municipal signage source audit: route topology, road placement, vanilla visible display geometry, two-sided lettering, migration and repair")
