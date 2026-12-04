# R28 — Guaranteed Bloomlands Mother Willow root

R28 is based on R27's cross-parcel canopy dispatch and chunk-pruned geometry. It corrects a root-election failure that could leave an entire Bloomlands province without its Godtree.

## Root-election correction

The R27 dispatcher can encounter a Bloomlands province while processing a neighboring road, farm, or other non-forest chunk. If the limited root candidates all fell outside forest-owned root sites, R27 cached that failed lookup as a permanent negative result. A later callback from the real Bloomlands forest area then reused the cached failure and never attempted the election again.

R28 changes the cache contract:

- Only successful root elections are cached.
- A temporary miss is retried by later chunk callbacks.
- The exact Bloomlands column that discovered the province is tested first, before the fallback candidates.
- The trunk base still must be selected inside Bloomlands and pass the root-site ownership/surface checks.
- The canopy remains free to extend over streets, farms, roads, and neighboring parcels; it is not clipped by a per-block biome/parcel mask.
- Existing natural-material replacement guards remain in place.

## Build and validation

The R28 workflow runs the inherited Godtree geometry, connectivity, cross-parcel slice, and Bloomlands province checks, plus regression assertions that failed root lookups are not permanently cached. It builds Java 25 source for Paper 26.2 and packages one versioned JAR with the full source ZIP and SHA-256 manifest.

CI passing is not a substitute for a live Paper world test. A fresh/unpopulated Bloomlands area is still required to verify the visible tree in-game.
