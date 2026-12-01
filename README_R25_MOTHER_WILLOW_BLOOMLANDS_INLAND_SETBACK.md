# R25 — Mother Willow root-gated placement and Bloomlands inland setback

R25 combines two world-generation corrections requested after the R22 in-game tree test.

## Mother Willow placement

The Bloomlands root site is the one ownership/parcel eligibility decision. Once a root is selected, every chunk paints its portion of the landmark without a second per-block road, farm, street, water, port, or parcel ownership veto. That redundant veto could reject voxels inside a tree already selected at a valid natural landmark site.

Protections retained:
- Each chunk writes only its own 16×16 horizontal slice and valid build-height range.
- Above-ground leaves and logs replace only air and the explicitly supported replaceable vegetation; structural wood can replace the tree's own leaf canopy where the geometry overlaps it.
- Buried root blocks are restricted to the natural soil/stone palette and the root depth band.
- Root ownership is resolved through the grid that owns the candidate; terrain heights are resolved per world coordinate through the owning grid/forest context so chunk slices share the same terrain profile.
- Ordinary tree and decoration ownership rules are unchanged.

## Bloomlands shoreline setback

Bloomlands is the only low-relief biome currently registered for this rule. Its production biome weights are moved to the FOREST fallback within 64 blocks of an ocean, river, or creek edge. This means the same inland-shifted field is used by:
- Terrain relief, so Bloomlands' lowland/crevasse relief does not run right up to a higher water surface
- The production biome picker and biome coloring
- Ecology/decor selection and Mother Willow root-site checks

The 64-block (four-chunk) setback is measured from the signed water-edge distance already used by the terrain/shore system. It does not alter water levels, shoreline painting, or the ocean/river bank geometry. The helper accepts a biome, fallback and clearance so another low biome can use the same policy later, but no other biome is currently registered.

## Regression coverage

- Full voxel wood/tree connectivity.
- Representative chunk-slice parity against the complete voxel plan.
- Root-only eligibility and absence of Mother Willow per-block ownership vetoes.
- Natural block replacement and buried-root material guards.
- Canonical root ownership and owning-grid terrain lookup.
- Bloomlands-only 64-block water setback using production ocean/river/creek edge distance, with a bounded per-column cache and weak generator reference.
- Bloomlands province election, OAK_LOG / persistent OAK_LEAVES material, painter classification, marine habitat and inherited biome regressions.
- Java 25 Maven build, embedded R25 version verification and exact delivery archive containing one JAR, one full source ZIP and SHA-256 manifest.

## Validation status

The workflow checks deterministic geometry, source rules and package structure. A live Paper 26.2 world test is still needed to confirm the final in-game tree silhouette and Bloomlands shoreline appearance. Neither is considered visually approved by source/CI tests alone.
