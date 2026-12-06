# R74 PlotWorld geometry and clustering

R74 replaces PlotSquared's 16-block-plot + 16-block-road cadence with a true
16x16-block PlotSquared base cell (`road.width: 0`). This removes the hidden
road chunk from merged asset footprints: a 32-block schematic dimension now
uses exactly two chunks, 48 blocks uses three, and so on.

Metropolis explicitly lays out complete, server-reserved gray-concrete chunks
between distinct schematic footprints. The chunk generator paints every
separator chunk as a full 16x16 gray-concrete pad with a hollow underside; it
no longer paints separate east-road, south-road, or intersection patterns.
Only the raised resin-brick perimeter row is overlaid where a separator
neighbors a server-reserved schematic, with CONFIG cutout markers applied to
that same row.

Packing is hierarchical and two-dimensional. Exact-configuration rotations
and mirrors (or explicitly linked `variantGroup` configs) are first packed as
family micro-clusters. Those families are packed into a single context/type
cluster. Context/type clusters are then packed as indivisible rectangles. The
packer may optimize geometry within a tier, but it cannot break a family or
interleave another context into its cluster. Boats form one cluster, with
SHORE, MID and DEEP depth-tier families ordered within it.

The immutable `plotworld-topology-v4.bin` records asset chunks, water-only boat asset chunks, and concrete
separator chunks separately. Asset and separator cells are marked as PlotSquared
server plots before chunks are generated; water is a substrate role within boat asset cells. OCEAN BUILD boat footprint cells receive water instead of a land substrate. Only
the remaining cells are ordinary claimable grass plots. The topology is a fresh-world layout: R74 does
not migrate or rewrite an already-created R72 PlotWorld. Preserve the old
world by moving/renaming its folder while the server is stopped before creating
a fresh R74 workspace; Metropolis itself never deletes it.

## Acceptance checks

- `check_r73_plotworld_clusters.py`: static invariants for cell geometry,
  grouping, separator and boat-water reservation, generator material, and version metadata.
- `SchematicPlotLayoutProbe`: deterministic exact-footprint and hierarchical
  2D family/context cluster probe.
- `PlotworldTerrainMaskProbe`: topology v4 persistence and asset/separator/water/
  claimable-cell partition probe.
- Existing independent R65 queue, R68 cutout geometry, R69 cutout border,
  and R71 edit-rule probes remain in the R74 CI job.

A successful CI build does not replace a live Paper 26.2 + PlotSquared 7.6.1
server test. R74 still requires a fresh PlotWorld generation, a server restart
check, actual claim/edit/resize tests, and visual confirmation of chunk gutters, boat water, CraftEngine sign loading,
and the two-click cutout endpoint/delete workflow. Right-click selects both cutout endpoints; the complete
span is filled automatically, and right-clicking START/END removes that span. NORTH-only spans
continue using the legacy `cutouts` field; a span on any other edge is saved in the
four directional fields, which the existing ClipboardDAO routes through the LANDMARK
pool where all perimeter roads are guaranteed.

## Vertical bounds and resaving

`/metroplot height lower` and `/metroplot height upper` place or reposition two
small, stationary, labeled Slime entities at the current block Y while the player
stands inside the selected plot. They remain in PlotWorld as editable authoring
metadata. `/metroplot save` reads their Y values as the inclusive lower and upper
bounds of the saved schematic; the entities are excluded from `.schem` export.

Each original catalogue schematic receives its LOWER/UPPER Slime markers
automatically when PlotWorld places and indexes it. The marker entities are
owned and persisted by PlotWorld; they are not written to the original CONFIG,
the exported CONFIG, or the schematic clipboard. For a new player-authored plot,
the first save infers the occupied vertical bounds and creates the two markers
for later edits. `/metroplot height lower` and `/metroplot height upper` move
one marker to the player's current Y inside the selected plot. The same selected
plot may resave its own last filename; its CONFIG metadata is retained and
updated transactionally, while files belonging to other saves are never overwritten.
The last-save filename association is stored only in the PlotWorld marker entities'
PersistentDataContainer, so it survives reselecting the claim without adding
height or marker fields to any schematic CONFIG. If a pre-save claim is expanded,
existing marker entities are moved and rebound to the resized PlotSquared footprint.
Reposition either marker and run `/metroplot save` again to change the schematic's
depth or height. The entity copy flag is disabled on every schematic export.


## Import and authoring source contract

`plugins/Metropolis/import` is the immutable original schematic/CONFIG catalogue.
The importer and PlotWorld index read from that directory directly and never move,
delete, or rewrite its files. Rotated schematics and computed `groundLevelY` live
under `cache/`; authored saves, renamed CONFIG copies, and new CONFIGs are written
under `newimports/`. New claim selections include below-floor build space; save crops
the export to authored solids plus below-floor excavated volume, rather than
exporting the generated land substrate as an asset.

## Boat substrate

Boat BUILD assets in the OCEAN context occupy the same exact 16x16 PlotSquared
chunk cells as all other assets. Their reserved asset cells are filled with water
through the build floor, not generated as grass/dirt/stone claim substrate.


## R74 hotfix

R74 caps the ordinary PlotWorld stone foundation at 32 layers beneath three dirt layers. It corrects the selective-substrate verifier so OCEAN BUILD cells are verified as water, not grass. It also accepts both SPONGE and WET_SPONGE spawner markers and clears Paper's pending/live block-entity records before the ocean painter replaces a column. The v4 topology format remains compatible with completed R73 workspaces; incomplete workspaces from failed population should be set aside before a clean R74 creation.
