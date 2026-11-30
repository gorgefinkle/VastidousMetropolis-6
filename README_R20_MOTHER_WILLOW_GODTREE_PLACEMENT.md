# R20 — Mother Willow placement and GodTree form

R20 separates the two actual problems that were previously conflated: candidate selection (the tree sometimes did not appear at all) and block-write clipping (an existing tree could be sheared abruptly within the Bloomlands). It does not introduce a new requirement that the entire tree fit inside a biome-sized circle.

## GodTree structure

The Willow 2-1 / Willow 2-3 reference notes describe a broad old-growth woody skeleton with several heavy leaders and hanging foliage curtains. R20 keeps that form as the target:

- A larger, tapered central bole with the retained original root plate. Roots, trunk, major boughs, and branchlets still normalize to OAK_LOG.
- Five heavy primary boughs leave the trunk at different heights and fan outward.
- Four reiterated upper leaders and the main bole continue into forked crown structure.
- Primary, secondary, and terminal branch orders split into subordinate limbs. Terminal twigs carry connected pendant growth rather than bald pegs.
- Longer downward-curving foliage strands carry rounded, complete leaf clusters and short side sprays. The canopy is made of attached clusters and twigs, not a dithered or randomly perforated voxel cloud.

## Voxel continuity

The generator rasterizes the full transformed source voxel volume. It does not round enlarged voxel centers into isolated points, and it does not randomly delete individual leaf voxels. The Java geometry probe checks that the generated wood scaffold is one face-connected component and that the complete wood-plus-leaf tree is also one face-connected component. It also checks the major bough and branch-fork hierarchy.

## Placement and clipping status

- Candidate eligibility checks that the root coordinate is in Bloomlands; the old requirement for a 780-block uninterrupted Bloomlands ring has been removed.
- The old 28% Mother Willow chance gate has been removed.
- The current deterministic 7×7 candidate-cell election is not yet a proof of exactly one Mother Willow in every province. That province-level guarantee remains a separate acceptance requirement.
- The chunk writer still applies the TreeSite ownership/protection mask to each emitted block. That mask can create a hard cutoff where it denies writes. R20 must diagnose and correct the specific internal Bloomlands cutoff without writing through roads, cities, farms, water, or protected parcels. The geometry change alone is not claimed to fix it.

## Verification

- Java geometry probe: one connected wood component; one connected complete-tree component; five primary boughs; substantial primary, secondary, and terminal forks; ceiling-relative height and full chunk discovery reach.
- Static QA: full-volume voxel coverage, no per-voxel dither, GodTree trunk and bough proportions, and connected pendant canopy.
- Live Paper 26.2 appearance and per-province spawn coverage still require validation.
