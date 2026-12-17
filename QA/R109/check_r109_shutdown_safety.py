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
require("command.saveKnown(world)" in shutdown
        and "command.collect(" not in shutdown,
        "shutdown flush must persist only the already-filtered known index, never rescan planned landmarks")
known_start = landmark.index("private void saveKnown(World world)")
known_end = landmark.index("public static void saveOnShutdown", known_start)
known = landmark[known_start:known_end]
require("Map<String, Site> entries = sitesFor(world)" in known
        and "save(world, entries)" in known
        and "snapshot(" not in known
        and "isChunkGenerated" not in known,
        "shutdown persistence must not index ungenerated planned landmarks or query chunk status")

generator = read("src/main/java/ch/k42/metropolis/generator/MetropolisGenerator.java")
populate_start = generator.index("private boolean populateComplete(World aWorld, Random random, Chunk chunk)")
populate = generator[populate_start:populate_start + 900]
require("if (MetropolisGenerator.this.isShuttingDown() || !MetropolisGenerator.this.plugin.isEnabled()) return false;" in populate,
        "late BlockPopulator callbacks must stop as soon as generator shutdown begins")

require("private final AtomicBoolean shuttingDown = new AtomicBoolean();" in generator
        and "public void beginShutdown()" in generator
        and "public boolean isShuttingDown()" in generator,
        "generator must expose an explicit, thread-safe shutdown state")

schedule_start = generator.index("private void scheduleDrain(long delayTicks)")
finish_start = generator.index("private void finishDeferredLoad", schedule_start)
schedule = generator[schedule_start:finish_start]
require("MetropolisGenerator.this.isShuttingDown()" in schedule
        and "!MetropolisGenerator.this.plugin.isEnabled()" in schedule,
        "deferred queue submission and callbacks must stop once shutdown begins")
finish = generator[finish_start:finish_start + 900]
require("MetropolisGenerator.this.isShuttingDown()" in finish
        and "this.deferred.retry(System.nanoTime())" in finish,
        "late async deferred-load completion must return its job to the durable queue during shutdown")

plugin = read("src/main/java/ch/k42/metropolis/plugin/MetropolisPlugin.java")
disable_start = plugin.index("public void onDisable()")
disable_end = plugin.index("private void loadJsonConfigs", disable_start)
disable = plugin[disable_start:disable_end]
require("for (MetropolisGenerator generator : this.generators)" in disable
        and "generator.beginShutdown();" in disable
        and disable.index("generator.beginShutdown();") < disable.index("CommandMetropolisLandmark.saveOnShutdown(this)"),
        "every generator must publish shutdown before landmark persistence and teardown")

urban = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/UrbanGrid.java")
helper_start = urban.index("private void scheduleDebugAsync(Runnable task)")
helper_end = urban.index("public void notifyParcelPopulated", helper_start)
helper = urban[helper_start:helper_end]
require("owner.isShuttingDown() || !owner.getPlugin().isEnabled()" in helper
        and "catch (IllegalPluginAccessException rejectedDuringDisable)" in helper
        and "if (!owner.isShuttingDown() && owner.getPlugin().isEnabled())" in helper
        and "throw rejectedDuringDisable;" in helper,
        "debug scheduler helper must absorb only the expected race during disable")

stats_start = urban.index("if (PluginConfig.isDebugEnabled())")
ascii_start = urban.index("private void dumpAsciiMap()")
ascii_end = urban.index("public Set<ClipboardParcel> getNeighbours", ascii_start)
require("this.scheduleDebugAsync(new Runnable()" in urban[stats_start:helper_start],
        "statistics writer must use the guarded debug scheduling helper")
require("this.scheduleDebugAsync(new Runnable()" in urban[ascii_start:ascii_end],
        "ASCII writer must use the guarded debug scheduling helper")
require(urban.count("Bukkit.getScheduler().runTaskAsynchronously(owner.getPlugin(), task)") == 1,
        "only the shared helper may directly register Metropolis debug async tasks")

print("PASS R109 shutdown-safety audit: no chunk-status task pumping or scheduler registration during disable.")
