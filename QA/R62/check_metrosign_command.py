#!/usr/bin/env python3
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
def read(path: str) -> str:
    return (ROOT / path).read_text(encoding="utf-8")

plugin_yml = read("src/main/resources/plugin.yml")
plugin = read("src/main/java/ch/k42/metropolis/plugin/MetropolisPlugin.java")
placer = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/MunicipalSignPlacer.java")
command = read("src/main/java/ch/k42/metropolis/commands/CommandMetropolisSign.java")

def must(condition: bool, message: str) -> None:
    if not condition:
        raise AssertionError(message)

must("version: R62" in plugin_yml and "metrosign:" in plugin_yml,
     "R62 plugin metadata must declare the metrosign command")
must("/metrosign [road|highway] [player]" in plugin_yml,
     "plugin usage must document sign types and optional target")
must("new CommandMetropolisSign(this)" in plugin and 'getCommand("metrosign")' in plugin
     and "cmd.setTabCompleter(sign)" in plugin,
     "MetropolisPlugin must register the command and tab completion")
must("createPreviewItem(String requestedKind)" in placer
     and 'case "road", "street" -> SignKind.ROAD' in placer
     and 'case "highway" -> SignKind.HIGHWAY' in placer,
     "the item factory must expose road/street and highway sign variants")
must("meta.setItemModel(kind == SignKind.ROAD ? this.roadItemModel : this.highwayItemModel)" in placer
     and "this.ownerKey" in placer and "this.kindKey" in placer,
     "preview items must carry the matching custom model and Metropolis ownership/type tags")
must("target.getInventory().addItem(item)" in command
     and "dropItemNaturally" in command
     and 'hasPermission("metropolis.command")' in command,
     "command must give the item, handle a full inventory, and enforce command permission")
must("getMunicipalSignPlacer()" in command and "target.sendMessage" in command,
     "command must use the initialized sign service and confirm the recipient")
print("PASS R62 metrosign: tagged road/highway item factory, command registration, permissions, tab completion and inventory overflow")
