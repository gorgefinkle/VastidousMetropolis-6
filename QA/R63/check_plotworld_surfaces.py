#!/usr/bin/env python3
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]

def read(path: str) -> str:
    return (ROOT / path).read_text(encoding="utf-8")

pom = read("pom.xml")
plugin_yml = read("src/main/resources/plugin.yml")
plotworld = read("src/main/java/ch/k42/metropolis/commands/PlotSquaredPlotworld.java")
command_source = read("src/main/java/ch/k42/metropolis/commands/CommandMetropolisSign.java")
plugin_source = read("src/main/java/ch/k42/metropolis/plugin/MetropolisPlugin.java")
sign_placer = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/MunicipalSignPlacer.java")

def must(condition: bool, message: str) -> None:
    if not condition:
        raise AssertionError(message)

# Revision identity and retained sign-give command.
must("<version>R63</version>" in pom and "version: R63" in plugin_yml,
     "Maven and plugin metadata must both identify R63")
must("metrosign:" in plugin_yml and "/metrosign [road|highway] [player]" in plugin_yml,
     "the standalone metrosign command must remain available")
must('getCommand("metrosign")' in plugin_source and "new CommandMetropolisSign(this)" in plugin_source,
     "Metropolis must register the sign command")
must("createPreviewItem(String requestedKind)" in sign_placer
     and "target.getInventory().addItem(item)" in command_source,
     "metrosign must give a tagged preview item directly to inventory")

# Correct surface ownership: ordinary and reserved plots are grass, roads are concrete.
must('area.TOP_BLOCK = new BlockBucket("minecraft:grass_block");' in plotworld,
     "all PlotSquared plot interiors must retain grass_block")
must('area.ROAD_BLOCK = new BlockBucket("50%minecraft:green_concrete,50%minecraft:lime_concrete");' in plotworld,
     "the 50/50 green/lime concrete mix must be the road surface")
must('area.TOP_BLOCK = new BlockBucket("50%minecraft:green_concrete,50%minecraft:lime_concrete");' not in plotworld
     and 'area.ROAD_BLOCK = new BlockBucket("minecraft:stone_bricks");' not in plotworld,
     "the concrete mix must not remain on plot floors and stone bricks must not remain as the road surface")

# Runtime integrity checks must enforce the same configuration, not the old reversed mapping.
verify = plotworld[plotworld.index("static void verifyAugmentedChunk"):plotworld.index("static void verifySelectiveSubstrate")]
must("plotFloor == Material.GRASS_BLOCK" in verify
     and "roadFloor == Material.GREEN_CONCRETE || roadFloor == Material.LIME_CONCRETE" in verify,
     "initial PlotSquared generator verification must validate grass plots and concrete roads")
substrate = plotworld[plotworld.index("static void verifySelectiveSubstrate"):plotworld.index("static void verifyOuterBoundaryWrappers")]
must("spawnFloor != Material.GRASS_BLOCK" in substrate
     and "reservedFloor != Material.GRASS_BLOCK" in substrate
     and "roadFloor != Material.GREEN_CONCRETE && roadFloor != Material.LIME_CONCRETE" in substrate,
     "substrate verification must validate grass plot floors, concrete roads and empty undersides")
must("Material.STONE_BRICKS" not in verify + substrate,
     "the old stone-brick road assertion must be removed")

print("PASS R63 surfaces and sign command: grass plot floors, 50/50 green/lime concrete roads, matching verification, retained /metrosign")
