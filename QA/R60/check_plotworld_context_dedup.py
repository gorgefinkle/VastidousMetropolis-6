#!/usr/bin/env python3
"""Static regression guard for PlotWorld's one-schematic/one-entry rule."""
from pathlib import Path
import re

ROOT = Path(__file__).resolve().parents[2]
provider = (ROOT / "src/main/java/ch/k42/metropolis/grid/urbanGrid/clipboard/ClipboardProviderDB.java").read_text()
command = (ROOT / "src/main/java/ch/k42/metropolis/commands/CommandMetro.java").read_text()
priority = (ROOT / "src/main/java/ch/k42/metropolis/commands/PlotworldContextPriority.java").read_text()
policy = (ROOT / "src/main/java/ch/k42/metropolis/commands/PlotworldCatalogPolicy.java").read_text()
layout = (ROOT / "src/main/java/ch/k42/metropolis/commands/SchematicPlotLayout.java").read_text()

checks = {
    "source alias table retains multiple config candidates": "Map<String, List<ConfigBinding>> configByName" in provider,
    "alias registration no longer throws on multiple config owners": "Two original JSON configs claim the same schematic key" not in provider,
    "source resolution gathers candidate configs": "resolveSourceConfigs(schematic, configByName)" in provider,
    "exactly one selected config per physical source and catalogue": "choosePreferredConfig(catalogue.getValue(), catalogue.getKey())" in provider,
    "selected BUILD contexts are resolved by shared priority helper": "PlotworldContextPriority.preferred(" in provider and "safeContexts(binding.config)" in provider,
    "HIGHRISE outranks MIDRISE": "case HIGHRISE -> 0;" in priority and "case MIDRISE -> 1;" in priority,
    "MIDRISE outranks INDUSTRIAL": "case MIDRISE -> 1;" in priority and "case INDUSTRIAL -> 2;" in priority,
    "INDUSTRIAL outranks LOWRISE": "case INDUSTRIAL -> 2;" in priority and "case LOWRISE -> 3;" in priority,
    "LOWRISE outranks RESIDENTIAL": "case LOWRISE -> 3;" in priority and "case RESIDENTIAL, DENSERESIDENTIAL -> 4;" in priority,
    "dense residential collapses into one residential label": "return ContextType.RESIDENTIAL;" in priority,
    "layout uses the same context order": "PlotworldContextPriority.rank(request.context)" in layout,
    "OCEAN boats sort outside the zoning BUILD family": "request.schematicType == SchematicType.BUILD && request.context == ContextType.OCEAN) return 4;" in layout,
    "labels display the selected catalogue context": "return entry.context == null ? \"UNDEFINED\" : entry.context.name();" in command,
    "layout rejects duplicate per-catalogue stable keys": "if (!keys.add(request.stableKey))" in layout,
    "non-BUILD schematic types retain independent catalogues": "if (type != SchematicType.BUILD) return \"TYPE:\" + type.name();" in policy,
    "OCEAN BUILD schematics remain in the boat catalogue": "contexts.contains(ContextType.OCEAN)) return BOAT;" in policy,
    "same physical source can be distinct across catalogues": "source.stableKey()" in command and "catalogue=" in (ROOT / "src/main/java/ch/k42/metropolis/grid/urbanGrid/clipboard/SchematicSource.java").read_text(),
    "layout uses logical catalogue identity": "String key = entry.stableKey;" in command,
    "duplicate source files are rejected before world creation": "The same original schematic was selected more than once" in command,
}
failed = [name for name, passed in checks.items() if not passed]
for name, passed in checks.items():
    print(f"{'PASS' if passed else 'FAIL'}: {name}")
if failed:
    raise SystemExit(f"{len(failed)} PlotWorld source-selection audit check(s) failed")
print(f"PASS: all {len(checks)} PlotWorld source-selection audit checks")
