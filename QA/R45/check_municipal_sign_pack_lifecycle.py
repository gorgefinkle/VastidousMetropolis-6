#!/usr/bin/env python3
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]

def read(path: str) -> str:
    return (ROOT / path).read_text(encoding="utf-8")

plugin_yml = read("src/main/resources/plugin.yml")
pom = read("pom.xml")
placer = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/MunicipalSignPlacer.java")
contribution = read("src/main/java/ch/k42/metropolis/plugin/ResourcePackContribution.java")
item_definition = json.loads(read("src/main/resources/street-sign-pack/assets/metropolis/items/street_sign_board.json"))
board_model = json.loads(read("src/main/resources/street-sign-pack/assets/metropolis/models/item/street_sign_board.json"))
pack_meta = json.loads(read("src/main/resources/street-sign-pack/pack.mcmeta"))

def must(condition: bool, message: str) -> None:
    if not condition:
        raise AssertionError(message)

expected_version = "0.1.62-R46-Branch-Growth-Cross-District-Reach"
must(f"version: {expected_version}" in plugin_yml and f"<version>{expected_version}</version>" in pom,
     "plugin.yml and Maven versions must identify R45")
must("softdepend: [WorldEdit, LodServerSupport, ResourcePackManager]" in plugin_yml
     and "load: startup" in plugin_yml,
     "Metropolis must retain startup generator loading and ResourcePackManager soft dependency")

must("PluginEnableEvent" in contribution and "PluginDisableEvent" in contribution,
     "late ResourcePackManager enable/disable must be observed")
must("registerLateEnableHook(plugin)" in contribution and "attemptRegistration(plugin)" in contribution
     and "scheduleRetry(plugin)" in contribution,
     "late ResourcePackManager enable must trigger registration and a bounded retry")
must("runTaskLater(plugin" in contribution and "100L" in contribution,
     "late registration must wait for ResourcePackManager's own initial merge to settle before triggering a second reload")
must("registered = true;" in contribution and contribution.index("reload.invoke(null);") < contribution.index("registered = true;"),
     "the contribution is considered available only after merged-pack reload succeeds")
must("sourceRegistered" in contribution,
     "a successful local-source registration must not be duplicated when only reload needs retry")
must("registerLocalResourcePack" in contribution and "reloadResourcePack" in contribution
     and '"Metropolis/street-sign-pack"' in contribution,
     "the actual Metropolis sign item pack must be registered and merged")
must("ResourcePackManager is not enabled yet" in contribution
     and "Registration will be retried when ResourcePackManager enables" in contribution,
     "early startup must stage assets instead of permanently disabling municipal signs")

populate = placer[placer.index("public int populate("):placer.index("private RouteLabel route(")]
must("generator.streetSigns.enabled" in populate
     and "customModelsAvailable" not in populate
     and "isRegistered()" not in populate,
     "sign placement must not be gated on resource-pack registration")
ensure = placer[placer.index("private boolean ensureAssembly("):placer.index("Fingerprint names")]
must(ensure.index("this.placePostBlocks") < ensure.index("this.spawnBoardAndHitboxes"),
     "real chain posts must be placed before board model displays")
must("physical post was retained" in ensure,
     "board rendering failure must not roll back the physical chain post")
must("Material.IRON_CHAIN" in placer and "chain.setAxis(Axis.Y)" in placer,
     "posts must remain real vertical iron-chain world blocks")

must("ItemDisplay.class" in placer and "meta.setItemModel(new NamespacedKey(\"metropolis\", \"street_sign_board\"))" in placer,
     "the Blockbench board geometry must be rendered as the custom item model")
must("TextDisplay.class" in placer and "for (int face = 0; face < 2; face++)" in placer,
     "the sign lettering must still render on both faces")
must("display.setVisibleByDefault(false)" in placer
     and "hitbox.setVisibleByDefault(false)" in placer
     and "PlayerResourcePackStatusEvent.Status.SUCCESSFULLY_LOADED" in placer
     and "showToResourcePackReadyPlayers" in placer,
     "clients must not see paper fallback entities before loading the merged model pack")

chunk_load = placer[placer.index("onMunicipalSignChunkLoad"):placer.index("private void expandMunicipalSignHitboxes")]
must("!event.isNewChunk()" in chunk_load
     and "generator.getGridProvider().getGrid(chunkX, chunkZ)" in chunk_load
     and "this.populate(loaded, urban)" in chunk_load,
     "already-generated chunks must receive missing signs on load without waiting for new terrain")

must(item_definition["model"]["type"] == "minecraft:model"
     and item_definition["model"]["model"] == "metropolis:item/street_sign_board",
     "the item definition must resolve the namespaced sign model")
must(len(board_model["elements"]) == 23,
     "the complete Blockbench 23-cuboid sign board must remain intact")
must(pack_meta["pack"]["min_format"] == [88, 0] and pack_meta["pack"]["max_format"] == [88, 0],
     "the pack must remain declared for Minecraft 26.2 format")

print("PASS R45 municipal signs: late pack registration, post independence, hidden item displays, two-sided lettering and existing-chunk repair")
