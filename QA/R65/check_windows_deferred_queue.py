#!/usr/bin/env python3
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]

def read(path: str) -> str:
    return (ROOT / path).read_text(encoding="utf-8")

queue = read("src/main/java/ch/k42/metropolis/generator/DiskDeferredChunkQueue.java")
generator = read("src/main/java/ch/k42/metropolis/generator/MetropolisGenerator.java")
probe = read("QA/R65/DeferredQueueWindowsCompatibilityProbe.java")
metro = read("src/main/java/ch/k42/metropolis/commands/CommandMetro.java")
plugin_yml = read("src/main/resources/plugin.yml")

# Windows: only an AccessDeniedException caused by opening a directory for
# fsync is best-effort. File marker and non-Windows failures remain fatal.
assert "forceDirectory(path, System.getProperty(\"os.name\", \"\"), directory ->" in queue
assert "forceFile(record);" in queue and "file.force(true);" in queue
assert "if (isWindowsDirectoryForceUnsupported(path, osName))" in queue
assert "catch (AccessDeniedException" not in queue, "do not suppress real file access errors broadly"
assert "Files.isDirectory(path)" in queue
assert "this.deferred.complete()" in generator
assert "Deferred populate of chunk [%d,%d] failed; job retained on disk" in generator
assert "Windows 11" in probe and '"Linux"' in probe
assert "regularFile" in probe and "queue.complete()" in probe
assert "throw new AccessDeniedException(path.toString())" in probe
assert "windowsSyncCalled" in probe and "must not attempt FileChannel directory fsync" in probe

# Command contract: bare /metro plotworld returns to an existing completed
# workspace; creation is always an explicit second token.
assert 'if (args.length == 1)' in metro
assert 'teleportToPlotworld(sender, Bukkit.getWorld(PLOTWORLD_NAME), true)' in metro
assert 'boolean create = "create".equalsIgnoreCase(args[1])' in metro
assert 'startPlotworld(sender, forceTeleport)' in metro
assert "PlotWorld has not been created and completed yet. Run /metro plotworld create first." in metro
assert "COMPLETE_MARKER" in metro
assert "usage: /metro plotworld | /metro plotworld create [-f]" in plugin_yml

# All schematic placements now get destination read-back verification.
assert "private String firstSliceMismatch(ChunkSlice slice)" in metro
assert "snapshot.getBlockData(" in metro
assert "getChunkSnapshot(false, false, false)" in metro
assert "BukkitAdapter.adapt(currentClipboard.getBlock(sourcePosition))" in metro
assert "expected.equals(actual)" in metro
assert "currentPlot.verifiedSlices++" in metro
assert "currentPlot.verifiedSlices != currentSlices.size()" in metro
assert "retrying once" in metro
assert "still differs from its source after retry" in metro

# Completed workspaces retain their PlotSquared area config and can be loaded
# from the existing folder only when completion marker and topology are present.
plotsquared = read("src/main/java/ch/k42/metropolis/commands/PlotSquaredPlotworld.java")
assert "Preserving the completed PlotWorld PlotSquared area configuration" in plotsquared
assert "hasCompletedWorkspaceMarker(workspaceFolder)" in plotsquared
assert "Bukkit.createWorld(new WorldCreator(PLOTWORLD_NAME)" in metro
assert "new File(plugin.getDataFolder(), PlotworldTerrainMask.FILE_NAME)" in metro

print("PASS R65 audit: Windows deferred queue acknowledgement, strict file error handling, /metro plotworld teleport vs explicit create, persisted workspace loading, and per-atom destination read-back verification")
