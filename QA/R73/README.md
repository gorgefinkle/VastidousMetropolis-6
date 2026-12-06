# R73 PlotWorld geometry and clustering

R73 replaces PlotSquared's 16-block-plot + 16-block-road cadence with a true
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

The immutable `plotworld-topology-v3.bin` records asset chunks and concrete
separator chunks separately. Both classes of cells are marked as PlotSquared
server plots before chunks are generated. Only the remaining cells are
ordinary claimable grass plots. The topology is a fresh-world layout: R73 does
not migrate or rewrite an already-created R72 PlotWorld. Preserve the old
world by moving/renaming its folder while the server is stopped before creating
a fresh R73 workspace; Metropolis itself never deletes it.

## Acceptance checks

- `check_r73_plotworld_clusters.py`: static invariants for cell geometry,
  grouping, separator reservation, generator material, and version metadata.
- `SchematicPlotLayoutProbe`: deterministic exact-footprint and hierarchical
  2D family/context cluster probe.
- `PlotworldTerrainMaskProbe`: topology v3 persistence and asset/separator/
  claimable-cell partition probe.
- Existing independent R65 queue, R68 cutout geometry, R69 cutout border,
  and R71 edit-rule probes remain in the R73 CI job.

A successful CI build does not replace a live Paper 26.2 + PlotSquared 7.6.1
server test. R73 still requires a fresh PlotWorld generation, a server restart
check, actual claim/edit/resize tests, and visual confirmation of chunk gutters
and sign cutout markers.
