#!/usr/bin/env python3
"""R119 source-level audit for the crash and build defects observed on R118."""
from pathlib import Path
import re

ROOT = Path(__file__).resolve().parents[2]

def read(path: str) -> str:
    return (ROOT / path).read_text(encoding="utf-8")

plugin = read("src/main/java/ch/k42/metropolis/plugin/MetropolisPlugin.java")
policy = read("src/main/java/ch/k42/metropolis/generator/ChunkyBackpressurePolicy.java")
valve = read("src/main/java/ch/k42/metropolis/generator/ChunkyMemoryValve.java")
overflow = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/SchematicOverflowDrain.java")
layout = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/layout/WorldLayout.java")
pom = read("pom.xml")
descriptor = read("src/main/resources/plugin.yml")

# R118 invoked PlacedParcels.of() before the generator's World existed.
assert re.search(r"World world = generator\.getWorld\(\);\s*if \(world == null\) continue;\s*try \{", plugin), \
    "the watchdog must skip generators before world initialization"
assert "PlacedParcels.of(generator).resumePendingPlacementWork(generator);" in plugin
assert "catch (RuntimeException failure)" in plugin
assert "placementRecoveryWarnings" in plugin

# Player entry, world changes and exit trigger an immediate queue-guard sample.
assert "onPlayerJoin(PlayerJoinEvent event)" in plugin
assert "onPlayerQuit(PlayerQuitEvent event)" in plugin
assert "onPlayerChangedWorld(PlayerChangedWorldEvent event)" in plugin
assert "ChunkyMemoryValve.tick();" in plugin
assert "shouldPauseForPlayers" in policy and "canResumeForPlayers" in policy
assert "Bukkit.getOnlinePlayers().size()" in valve
assert "shouldPauseForPlayers" in valve and "canResumeForPlayers" in valve
assert "onlinePlayers > 0" in valve
assert "waiting for all players to leave the server" in valve

# One tile can take 45-50s to plan; the old 100-tick timeout expired too early.
assert "MAX_CONCURRENT_LOADS = 2" in overflow
assert "CHUNK_LOAD_TIMEOUT_TICKS = 1800L" in overflow
assert "CHUNK_LOAD_RETRY_BACKOFF_TICKS = 100L" in overflow
assert overflow.count("CHUNK_LOAD_RETRY_BACKOFF_TICKS);") == 2

# The log's eight doubled road chunks were a contiguous 4x2 street slab.
# The frame-corner source must not fill the concave corner that makes 2x2.
corner = layout.index("private void reserveDryFrameCorners(Domain d)")
corner_end = layout.index("private boolean sameCountrysideSeam", corner)
corner_body = layout[corner:corner_end]
assert "completesWideStreetSquare(streets, lx, lz)" in corner_body
assert "streets[lx][lz]=true;" in corner_body
assert "static boolean completesWideStreetSquare(boolean[][] streets, int x, int z)" in layout

# Unique R119 artifact identity; source and build target stay Java 25.
assert "<version>R119</version>" in pom
assert "<finalName>Metropolis_R119_DEV</finalName>" in pom
assert "<maven.compiler.release>25</maven.compiler.release>" in pom
assert "version: R119" in descriptor

print("R119 population/watchdog/road source audit: PASS")
