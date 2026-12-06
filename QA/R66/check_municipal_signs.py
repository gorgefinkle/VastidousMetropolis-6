#!/usr/bin/env python3
from pathlib import Path
import re

ROOT = Path(__file__).resolve().parents[2]

def read(path):
    return (ROOT / path).read_text(encoding="utf-8")

pom = read("pom.xml")
plugin_yml = read("src/main/resources/plugin.yml")
plugin = read("src/main/java/ch/k42/metropolis/plugin/MetropolisPlugin.java")
placer = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/MunicipalSignPlacer.java")
axis = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/MunicipalSignAxis.java")
command = read("src/main/java/ch/k42/metropolis/commands/CommandMetropolisSign.java")
pack = read("src/main/java/ch/k42/metropolis/plugin/ResourcePackContribution.java")

assert re.search(r"<version>R66</version>", pom), "Maven revision must be R66"
assert re.search(r"^version: R66$", plugin_yml, re.M), "plugin.yml revision must be R66"
assert "<finalName>Metropolis_R66_DEV</finalName>" in pom, "versioned jar name must be R66"

# Schematic authoring flags remain ordinary signs; only exact text markers convert.
assert "METRO_SIGN_ROAD_V1" in placer and "METRO_SIGN_HIGHWAY_V1" in placer
assert "markerKind(marker)" in placer
assert "readSide(marker.getSide(Side.FRONT), !legacyPhysicalSign)" in placer
assert "markerBlock.setType(Material.AIR, false)" in placer
assert "Material.CRIMSON_WALL_SIGN" not in placer and "Material.WARPED_WALL_SIGN" not in placer
assert "Material.CRIMSON_SIGN" not in placer and "Material.WARPED_SIGN" not in placer

# Direction is snapped to exactly two axes. Head rotation and diagonal model yaw are absent.
assert "MunicipalSignAxis.fromFacing(signFacing(markerBlock.getBlockData()))" in placer
assert "MunicipalSignAxis.fromFacing(event.getPlayer().getFacing())" in placer
assert "MunicipalSignAxis.fromFacing(face)" in placer
assert "axis == MunicipalSignAxis.Axis.X" in placer and "axis == MunicipalSignAxis.Axis.Z" in placer
assert "return axis == Axis.Z ? 90.0f : 0.0f;" in axis
assert "PLAYER_HEAD" not in placer and "PistonHead" not in placer

# The command token is non-rotating and never physically placed. Actual signs have no item/drop.
assert "new ItemStack(PLACEMENT_TOKEN)" in placer and "Material.BARRIER" in placer
assert "event.setCancelled(true)" in placer
assert "event.getHand() != EquipmentSlot.HAND" in placer
assert "consumeOne(event.getPlayer(), event.getHand())" in placer
assert "PrePlayerAttackEntityEvent" in placer and "removeOwnedAssembly(hitbox)" in placer
assert "Interaction.class" in placer and "setInteractionWidth(0.75f)" in placer
assert "setInteractionHeight(BOARD_HEIGHT)" in placer and "setPersistent(true)" in placer
assert "BlockDisplay.class" in placer and "TextDisplay.class" in placer
assert "Material.LIME_CONCRETE" in placer and "Material.YELLOW_CONCRETE" in placer
assert "Material.IRON_BLOCK" in placer
assert "supportXKey" in placer and "onSupportBlockBreak" in placer

# Old R65 placed physical signs and held item stacks migrate by their PDC tags.
assert "LEGACY_OWNER_VALUE" in placer and "legacyKind(marker)" in placer
assert "this.legacyOwnerKey" in placer and "this.legacyKindKey" in placer
assert "kindFromItem(event.getItem())" in placer

# No custom sign resource pack should be registered or delivered.
assert "ResourcePackContribution.retire(this)" in plugin
assert "registerLocalResourcePack" not in pack
assert "reloadResourcePack" in pack and "street-sign-pack-retired" in pack
assert "assets/minecraft/blockstates" not in pack

# Command messaging must describe placement tokens, not sign blocks.
assert "placement token" in command.lower()
assert "X/Z only" in command
print("PASS R66 municipal sign audit: raw-sign marker conversion, legacy migration, survival-unobtainable token, breakable display assemblies and strict X/Z axis orientation")
