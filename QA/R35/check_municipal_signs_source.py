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
item_definition = source("src/main/resources/street-sign-pack/assets/metropolis/items/street_sign_board.json")
board_model = source("src/main/resources/street-sign-pack/assets/metropolis/models/item/street_sign_board.json")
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
     "sign eligibility must retain the original terrain criteria without gating physical signs on the resource pack")
must("Material.IRON_CHAIN" in placer and "chain.setAxis(Axis.Y)" in placer,
     "post must use two ordinary vertical iron-chain blocks")
must("Material.NOTE_BLOCK" not in placer and "org.bukkit.block.data.type.NoteBlock" not in placer
     and '"NOTE_BLOCK".equals(block.getType().name())' in placer,
     "new signs must never place note blocks; only owned legacy note blocks may be recognized for migration")
must("ItemDisplay.class" in placer and "Interaction.class" in placer
     and "setItemModel" in placer and 'new NamespacedKey("metropolis", "street_sign_board")' in placer,
     "each wing must render from a dedicated custom item model, not a visible carrier block")
must("setInteractionWidth(0.75f)" in placer and "setInteractionHeight(1.25f)" in placer
     and "setResponsive(true)" in placer and "expandMunicipalSignHitboxes" in placer
     and "board-hitbox-" in placer,
     "each board must have full-height invisible hitboxes, including migrated R41 entities")
must("display.setVisibleByDefault(false)" in placer
     and "hitbox.setVisibleByDefault(false)" in placer
     and "showToResourcePackReadyPlayers" in placer,
     "display carriers and interaction hitboxes must be invisible until the player loads the merged pack")
must("PlayerResourcePackStatusEvent.Status.SUCCESSFULLY_LOADED" in placer
     and "setNearbySignVisibility(player, true)" in placer
     and "setNearbySignVisibility(player, false)" in placer,
     "sign visuals must be shown only after successful pack load and hidden on decline/failure")
must("PlayerChunkLoadEvent" in placer and "getSentChunks()" in placer,
     "pack-ready visibility must cover existing chunks and chunks sent later")
must("removeLegacyNoteBlockCarriers" in placer and "onMunicipalSignChunkLoad" in placer
     and "board.setType(Material.AIR, false)" in placer,
     "old owned sign carriers must be removed before their chunk is sent to clients")
must("onMunicipalSignWingAttack" in placer and "PrePlayerAttackEntityEvent" in placer
     and "onMunicipalSignWingInteract" in placer and "PlayerInteractEntityEvent" in placer,
     "sign wings must be independently removable by left-click and suppress item/entity interaction")
must("BlockBreakEvent" not in placer and "onMunicipalSignWingBreak" not in placer,
     "sign boards must not depend on breaking a carrier block")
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

must('"model": "metropolis:item/street_sign_board"' in item_definition
     and '"type": "minecraft:model"' in item_definition,
     "the dedicated item definition must resolve the sign display model")
must('"from": [' in board_model and '"to": [' in board_model
     and "-16" in board_model and "32" in board_model,
     "board item model must keep the same fixed, wide, shallow geometry")
assets_start = rsp.index("private static final List<String> ASSETS")
assets_end = rsp.index(");", assets_start)
asset_list = rsp[assets_start:assets_end]
must('"assets/metropolis/items/street_sign_board.json"' in asset_list
     and "BOARD_MODEL_PATH" in asset_list
     and "private static final String BOARD_MODEL_PATH = \"assets/metropolis/models/item/street_sign_board.json\";" in rsp
     and "LEGACY_NOTE_BLOCK_PATH" not in asset_list,
     "only the custom item definition and model may be contributed; no global note-block override")
must(not (ROOT / "src/main/resources/street-sign-pack/assets/minecraft/blockstates/note_block.json").exists(),
     "the obsolete global note-block model override must be deleted from source")
must("LEGACY_NOTE_BLOCK_BLOCKSTATE" in rsp and "removeLegacyNoteBlockOverride" in rsp
     and "existing.equals(compact(LEGACY_NOTE_BLOCK_BLOCKSTATE))" in rsp,
     "installation must remove only the untouched old Metropolis note-block override and preserve customized files")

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


ensure = placer[placer.index("private boolean ensureAssembly("):placer.index("Fingerprint names")]
must(ensure.index("this.placePostBlocks") < ensure.index("this.spawnBoardAndHitboxes"),
     "real iron-chain posts must be created before resource-pack-dependent board displays")
must("physical post was retained" in ensure,
     "a board/model rendering failure must never roll back the physical post")
must("PluginEnableEvent" in rsp and "scheduleRetry(plugin)" in rsp
     and "attemptRegistration(plugin)" in rsp,
     "ResourcePackManager loading after Metropolis must trigger late registration and bounded retry")
must("ResourcePackManager is not enabled yet" in rsp
     and "Registration will be retried when ResourcePackManager enables" in rsp,
     "startup before ResourcePackManager must stage assets rather than permanently withhold signs")
must("event.isNewChunk()" in placer and "generator.getGridProvider().getGrid(chunkX, chunkZ)" in placer
     and "repaired " in placer,
     "already-generated chunks must be repaired on load after the old R44 sign gate")

print("PASS municipal signage source audit: lifecycle, ownership, voxel lettering, route roles, creek landings and pack registration")
