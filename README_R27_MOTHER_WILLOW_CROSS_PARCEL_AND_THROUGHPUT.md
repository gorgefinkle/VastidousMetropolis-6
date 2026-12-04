# R27 — Mother Willow cross-parcel canopy and generation throughput

R27 addresses two problems observed in the first Paper 26.2 R26 world test: the canopy was missing where it crossed from Bloomlands forest into neighboring farm/road parcels, and repeated per-chunk reconstruction of a large tree was too expensive during synchronous population.

## Placement ownership

- The **trunk base must still be selected inside the canonical Bloomlands province** and pass the one-time root-site ownership check.
- After that root is selected, canopy ownership is not restricted to Bloomlands, forest, or any one parcel. The canopy can naturally cross roads, farms, and neighboring parcel types.
- Each target chunk receives its own bounded tree slice from the central Metropolis chunk populator **after that chunk's parcel has populated**. This avoids depending on the forest-only population callback to draw a slice over a farm or road.
- Canopy wood and leaves still use the existing natural-replacement rules. They may occupy replaceable air above roads and farm plots; they do not replace their stone, buildings, crops, water, or other protected blocks.
- No per-voxel biome or parcel ownership mask is reintroduced.

## Performance changes

- The root's result (including no-root results) is memoized by world, seed, province anchor and build height.
- A height-scaled conservative canopy radius is calculated from the accepted root's terrain height. Chunks beyond that actual envelope return before geometry generation.
- Source branch, leader and foliage work is pruned against the inverse-scaled 16x16 destination slice.
- The main bole checks its full narrow path envelope before running the expensive per-height centreline solver, and clips its cross-sections to the destination slice.
- The surface-height resolver is memoized once per target chunk column.

A local deterministic 41x41 slice benchmark on the R27 geometry measured 1,929,878 emitted block writes across 393 touched chunks in 2.5 seconds total. This is a geometry-slice microbenchmark, not a live Paper server crash test.

## Preserved behavior

- R25 canonical root/terrain context handling and root-only eligibility.
- R25 Bloomlands-only 64-block ocean/river/creek setback; no other biome is changed.
- Natural material replacement guards, persistent leaf states, and chunk-local writes.
- R26 broad foliage-dominant canopy and 12-block build-height clearance.

## R27 validation

CI additionally checks:
- the Bloomlands-only root gate and cross-parcel central dispatch order;
- no canopy biome/parcel mask in the writer;
- connected wood and foliage geometry and representative slice parity;
- all chunks in a 41x41 area, with a bounded total geometry-slice generation budget;
- the height-scaled reach contains the full deterministic tree;
- inherited Bloomlands, material, marine and packaging regressions;
- Java 25 Paper 26.2 Maven build and exact one-JAR-plus-full-source delivery.

A live Paper 26.2 world test is still required to confirm the farm/road-side silhouette and server stability under real chunk generation.
