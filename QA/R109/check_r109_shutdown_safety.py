#!/usr/bin/env python3
"""R109 teardown audit: shutdown paths must not pump chunk population."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]


def read(path: str) -> str:
    return (ROOT / path).read_text(encoding="utf-8")


def require(condition: bool, message: str) -> None:
    if not condition:
        raise SystemExit("FAIL R109 shutdown-safety audit: " + message)


landmark = read("src/main/java/ch/k42/metropolis/commands/CommandMetropolisLandmark.java")
snapshot_start = landmark.index("private static List<Site> snapshot(WorldLayout layout)")
snapshot_end = landmark.index("private Map<String, Site> sitesFor", snapshot_start)
snapshot = landmark[snapshot_start:snapshot_end]
require("isChunkGenerated" not in snapshot,
        "landmark plan snapshot must inspect only in-memory solved domains")

collect_start = landmark.index("private List<Site> collect(World world, boolean save, boolean filterGenerated)")
collect_end = landmark.index("public static void saveOnShutdown", collect_start)
collect = landmark[collect_start:collect_end]
require("if (filterGenerated)" in collect and "world.isChunkGenerated" in collect,
        "interactive landmark listing must still filter to generated anchors")

shutdown_start = landmark.index("public static void saveOnShutdown")
shutdown_end = landmark.index("private static long distance2", shutdown_start)
shutdown = landmark[shutdown_start:shutdown_end]
require("command.collect(world, true, false)" in shutdown,
        "shutdown flush must disable generated-status queries")

generator = read("src/main/java/ch/k42/metropolis/generator/MetropolisGenerator.java")
populate_start = generator.index("private boolean populateComplete(World aWorld, Random random, Chunk chunk)")
populate = generator[populate_start:populate_start + 900]
require("if (!MetropolisGenerator.this.plugin.isEnabled()) return false;" in populate,
        "late BlockPopulator callbacks must stop after plugin disable")

urban = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/UrbanGrid.java")
require("if (PluginConfig.isDebugEnabled() && generator.getPlugin().isEnabled())" in urban,
        "debug statistics writer must not be scheduled after plugin disable")
require("if (!this.generator.getPlugin().isEnabled()) return;\n      Bukkit.getScheduler().runTaskAsynchronously" in urban,
        "ASCII map writer must not be scheduled after plugin disable")

print("PASS R109 shutdown-safety audit: no chunk-status task pumping or scheduler registration during disable.")
