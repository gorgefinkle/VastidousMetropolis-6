# R22 — Mother Willow organic GodTree

This candidate advances the Mother Willow geometry and its Bloomlands integration.

## Geometry

- Retains the fourteen-direction root plate.
- Uses one continuously swept, curved bole with irregular longitudinal buttress flutes rather than horizontal rings.
- Carries two broad lower/mid lateral boughs and three substantial co-dominant rising leaders.
- Branches arc outward/upward and split into subordinate structural limbs.
- Downward sprays are foliage only: connected leaf strands with complete, spaced leaf clusters.
- Preserves connected voxel geometry without per-voxel leaf dropout.
- Targets the world build ceiling with twelve blocks of headroom.

The painter maps all root, trunk, and branch wood to OAK_LOG and persistent foliage to OAK_LEAVES.

## Bloomlands placement and write ownership

Province placement is elected deterministically from the canonical Bloomlands province; it does not use a per-cell lottery or require the entire canopy footprint to remain inside Bloomlands. Mother Willow has a separate writer mask so its crown can cross a soft seam between FOREST owners while still respecting roads, lanes, farms, built parcels, ports, and water reservations. Ordinary trees retain their normal ownership checks.

## Verification status

The R22 GitHub Actions workflow is the build gate and uses Temurin Java 25 with Maven. Its job runs the geometry, placement, material, province, painter, marine-habitat, and inherited biome regression checks, then packages exactly one versioned JAR with a separate full source ZIP.

A successful GitHub Actions run validates the CI build and listed automated checks. It does not replace a live Paper 26.2 server test or a block-for-block comparison against the original GodTree Pack schematic.
