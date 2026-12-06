#!/usr/bin/env python3
"""R68 acceptance checks for recoverable PlotWorld cutout marker handling."""

from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
METRO = (ROOT / "src/main/java/ch/k42/metropolis/commands/CommandMetro.java").read_text(encoding="utf-8")
LAYOUT = (ROOT / "src/main/java/ch/k42/metropolis/commands/CutoutMarkerLayout.java").read_text(encoding="utf-8")
POM = (ROOT / "pom.xml").read_text(encoding="utf-8")
PLUGIN = (ROOT / "src/main/resources/plugin.yml").read_text(encoding="utf-8")

def require(condition: bool, message: str) -> None:
    if not condition:
        raise SystemExit("R68 PlotWorld cutout-marker audit failed: " + message)

require("<version>R68</version>" in POM, "Maven revision is not R68")
require("<finalName>Metropolis_R68_DEV</finalName>" in POM, "JAR final name does not match R68")
require("version: R68" in PLUGIN, "plugin.yml revision is not R68")
require("catch (IllegalArgumentException invalidVisualSpan)" in METRO,
        "invalid visual spans are still allowed to abort the plotworld build")
require("reportedCutoutMarkerWarnings.add(warningKey)" in METRO,
        "invalid marker diagnostics are not deduplicated per source span")
require("source CONFIG was not changed" in METRO,
        "the invalid marker path must preserve source CONFIG without implicit repair")
require("entry.originalFileName" in METRO and "entry.configFile.getPath()" in METRO,
        "marker warnings must identify the exact schematic and CONFIG file")
require("edgeLength=" in METRO and "startPoint=" in METRO and "length=" in METRO,
        "marker warnings omit the offending range and edge extent")
require("long lastPoint" in LAYOUT and "schematicWidth=" in LAYOUT and "schematicDepth=" in LAYOUT,
        "cutout bounds diagnostics do not provide overflow-safe, dimension-aware detail")
require("paintCutoutIndicators(currentPlot" in METRO,
        "cutout indicator processing is no longer connected to the plot placement pipeline")

print("R68 PlotWorld cutout-marker audit passed: invalid visual markers are reported and skipped without aborting verified schematic placement.")
