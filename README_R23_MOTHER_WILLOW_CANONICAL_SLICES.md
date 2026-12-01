# R23 — Mother Willow canonical root and chunk-slice placement

R23 corrects a chunk-local ownership defect in the R22 Mother Willow dispatcher.

## Root cause addressed

Mother Willow is emitted as independent chunk-local slices. R22 re-elected the tree root using each target chunk's local `Ctx`. When a crown crossed a 64-chunk UrbanGrid tile boundary, that target-local grid could not resolve the root's owner region. It could therefore reject the root and skip the target chunk's slice even though the destination chunk itself was valid forest.

R23 resolves the root candidate through the UrbanGrid tile that owns the root coordinate. The geometry now resolves terrain height through the UrbanGrid tile and forest owner for each world coordinate, with per-chunk and per-owner context caches. Thus every slice sees the same owning-grid height profile instead of inheriting the target chunk's local terrain context. Each destination chunk still uses its own writer mask, preserving hard protections for roads, lanes, farms, city parcels, ports and water.

## Regression coverage

- Full voxel wood and tree connectivity.
- Representative chunk-slice parity: `growChunk()` output must exactly match the corresponding blocks from the complete voxel plan across spatially separated occupied chunks.
- Canonical root-site resolution through the owning grid.
- Per-coordinate owning-grid terrain resolution reused consistently across target slices, including planned natural and creek-forest cells.
- Willow-only soft forest-seam writer mask and hard-owner protections.
- Bloomlands province election, OAK_LOG / persistent OAK_LEAVES material, painter classification, marine habitat and inherited biome regressions.
- Java 25 Maven build, embedded version verification and exact delivery archive containing one JAR, one full source ZIP and SHA-256 manifest.

## Validation status

CI validates deterministic source/geometry behavior. A live Paper 26.2 world test is still required to confirm that every intended chunk slice is actually invoked and committed by the production chunk-generation lifecycle. R23 is not considered visually approved until that test is complete.
