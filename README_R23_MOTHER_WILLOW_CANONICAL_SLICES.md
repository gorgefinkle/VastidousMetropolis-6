# R24 — Mother Willow root-gated placement

R24 removes the redundant per-block ownership veto from Mother Willow's chunk-slice painter.

## Placement rule

The Bloomlands province election and root-site selection are the single parcel/ownership gate. Once a valid root is selected, the landmark paints its complete chunk-local slice without repeating road, farm, water, street, port, or layout-owner checks at every block coordinate.

This avoids carving large missing sections into a tree that was already selected at a safe Bloomlands site.

## Protections retained

The painter still:
- Writes only the currently supplied chunk and valid world-height range.
- Replaces only air or the explicitly supported replaceable plant blocks for leaves and above-ground wood.
- Allows branch wood to replace its own leaf canopy where needed.
- Restricts buried root blocks to the natural soil/stone palette and the 24-block ground-depth band.
- Resolves root location through the root-owning UrbanGrid and obtains terrain heights through the owning chunk/region contexts for consistent slices.

The old `allowsWillowBlock` API, its per-chunk cache, the Ctx writer-mask implementation, and its forwarding wrappers have been removed. Ordinary tree/decoration ownership rules remain unchanged.

## Regression coverage

- Full voxel wood and tree connectivity.
- Representative chunk-slice parity: `growChunk()` output matches the corresponding blocks from the complete voxel plan across spatially separated occupied chunks.
- Canonical root-site resolution through the root-owning grid.
- Owning-grid terrain resolution for every coordinate in every slice.
- One-time root eligibility plus natural-block replacement guards; no per-block Mother Willow ownership veto.
- Bloomlands province election, OAK_LOG / persistent OAK_LEAVES material, painter classification, marine habitat and inherited biome regressions.
- Java 25 Maven build, embedded R24 version verification and exact delivery archive containing one JAR, one full source ZIP and SHA-256 manifest.

## Validation status

CI validates deterministic source and geometry behavior. A live Paper 26.2 world test is still required to confirm the final in-world appearance. The previous R22/R23 split appearance is not considered approved until that test is complete.
