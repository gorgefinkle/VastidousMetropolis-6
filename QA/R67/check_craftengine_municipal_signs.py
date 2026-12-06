#!/usr/bin/env python3
"""Static acceptance checks for R67 CraftEngine municipal signage."""

from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
POM = (ROOT / "pom.xml").read_text(encoding="utf-8")
PLUGIN = (ROOT / "src/main/resources/plugin.yml").read_text(encoding="utf-8")
MAIN = (ROOT / "src/main/java/ch/k42/metropolis/plugin/MetropolisPlugin.java").read_text(encoding="utf-8")
PLACER = (ROOT / "src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/MunicipalSignPlacer.java").read_text(encoding="utf-8")
COMMAND = (ROOT / "src/main/java/ch/k42/metropolis/commands/CommandMetropolisSign.java").read_text(encoding="utf-8")
CONTRIBUTION = (ROOT / "src/main/java/ch/k42/metropolis/plugin/CraftEngineContribution.java").read_text(encoding="utf-8")
PACK = ROOT / "src/main/resources/craftengine/metropolis_signs"
PACK_YML = (PACK / "pack.yml").read_text(encoding="utf-8")
SIGNS = (PACK / "configuration/blocks/municipal_signs.yml").read_text(encoding="utf-8")

def require(condition: bool, message: str) -> None:
    if not condition:
        raise SystemExit("R67 municipal-sign audit failed: " + message)

require("<craftengine.version>26.11</craftengine.version>" in POM, "CraftEngine version is not pinned to 26.11")
require("<artifactId>craft-engine-core</artifactId>" in POM, "CraftEngine core API dependency is missing")
require("<artifactId>craft-engine-bukkit</artifactId>" in POM, "CraftEngine Bukkit API dependency is missing")
require("<scope>provided</scope>" in POM[POM.index("<artifactId>craft-engine-core</artifactId>"):], "CraftEngine API must not be shaded")
require("depend: [CraftEngine, PlotSquared, WorldEdit]" in PLUGIN, "CraftEngine is not a hard runtime dependency")
require("version: R67" in PLUGIN or "version: R68" in PLUGIN or "version: R69" in PLUGIN, "plugin.yml must retain the R67/R68 CraftEngine sign integration")
require("CraftEngineContribution.install(this);" in MAIN, "CraftEngine pack installation is not wired at enable")
require("ResourcePackContribution.install(this);" not in MAIN, "legacy resource-pack installation is still active")
require("CraftEngineBlocks.place(" in PLACER, "schematic markers are not converted to CraftEngine blocks")
require("CraftEngineItems.byId(" in PLACER, "player item creation is not backed by CraftEngine")
require("CustomBlockBreakEvent" in PLACER and "CustomBlockPlaceEvent" in PLACER, "CraftEngine placement/mining event hooks missing")
require("METRO_SIGN_ROAD_V1" in PLACER and "METRO_SIGN_HIGHWAY_V1" in PLACER, "schematic build flags missing")
require("getProperty(\"axis\")" in PLACER and "Direction.Axis.X" in PLACER and "Direction.Axis.Z" in PLACER, "converted blocks do not store a directional axis state")
require("block_display" in SIGNS and "transparent: true" in SIGNS, "CraftEngine display renderer or transparent carrier missing")
require("type: axis" in SIGNS and "axis=x:" in SIGNS and "axis=z:" in SIGNS, "X/Z-only directional states missing")
require("minecraft:lime_concrete" in SIGNS and "minecraft:yellow_concrete" in SIGNS, "road/highway render materials missing")
require("minecraft:iron_block" in SIGNS, "sign frame material missing")
require("default:loot_table/basic" in SIGNS and "item: metropolis:road_sign" in SIGNS and "item: metropolis:highway_sign" in SIGNS, "custom blocks are not dropping their bound CraftEngine items")
require('.resolve("resources").resolve("metropolis_signs")' in CONTRIBUTION, "CraftEngine pack is not installed into its resources directory")
require('"ce reload all"' in CONTRIBUTION, "CraftEngine resource pack reload is not requested")
require("createPreviewItem(kind, target)" in COMMAND, "/metrosign is not giving a CraftEngine block item")
require("PLACEMENT_TOKEN" not in PLACER and "Material.BARRIER" not in PLACER, "legacy barrier placement token remains")
require("CRIMSON_WALL_SIGN" not in PLACER and "WARPED_WALL_SIGN" not in PLACER, "vanilla sign materials remain as player-facing carriers")
require("assets/metropolis/models" not in "\n".join(p.as_posix() for p in ROOT.rglob("*.json")), "legacy global item model overrides remain in the source tree")

print("R67 CraftEngine municipal-sign source audit passed.")
