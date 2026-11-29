# R15 — remove biome-driven wilderness lakes and outlet waterways

This release removes the separate wilderness lake feature and the narrow tributary streams that were generated as outlets from those lakes.

The active wilderness feature-cell planner no longer searches terrain for lake basins or routes outlet channels. The separate CreekOrigin schematic-driven river invocation system remains intact; it is not part of this biome-water removal. The hydrology owner returns no lake or stream masks/carriers, the parcel planner has no lake/stream dispatch, and only the lake and outlet-stream aquatic-biome cases are removed. The `/lake` command is retired.

## Explicitly preserved: CreekOrigin river invocations

CreekOrigin schematic river invocations are a separate generation feature, not part of the biome-driven wilderness lake/outlet-waterway implementation being removed. They remain enabled.

`BoundedRiverSites` still discovers schematics containing `CreekOrigin`, derives their intended river invocation, and constructs `BoundedRiverSegment` carriers. `UrbanGrid.registerCreeks()` / `registerBoundedRivers()` still accept those carriers, and `placeCreekAt()` still paints them through `RiverParcel`. The creek convergence preflight is retained.

The existing aquatic-biome mapping for oceans, main rivers and CreekOrigin creek water remains unchanged.

## QA

Run:

```bash
python3 QA/R15/no_lakes_waterways_source_audit.py
mvn --batch-mode --no-transfer-progress clean package
```

The source audit checks that lakes and wilderness outlet streams cannot enter active generation while independently checking the CreekOrigin schematic-to-`BoundedRiverSegment` path.


Build delivery note: the Java 25 workflow must pass both source audit and Maven package before installing the R15 test artifact. Do not install an artifact until the Java 25 package job succeeds and the embedded plugin version is verified.
