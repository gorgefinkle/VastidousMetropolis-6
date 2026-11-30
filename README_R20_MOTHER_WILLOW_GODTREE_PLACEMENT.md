# R20 — Mother Willow placement and GodTree form

R20 separates the two actual issues: Mother Willow sometimes was not selected at all, and the block writer can shear an existing tree where its ownership filter rejects writes. It does not introduce a rule that the whole tree must fit inside a biome-sized circle.

## GodTree structure

The Willow 2-1 / Willow 2-3 reference notes describe a broad old-growth woody skeleton with several heavy leaders and hanging foliage curtains. R20 keeps that form as the target:

- A heavier tapered central bole with the retained original root plate. Roots, trunk, major boughs and branchlets all normalize to OAK_LOG.
- Five heavy primary boughs leave the trunk at different heights and fan outward.
- Four reiterated upper leaders and the main bole continue into forked crown structure.
- Primary, secondary and terminal branch orders split into subordinate limbs; terminal twigs carry connected pendant growth instead of bald pegs.
- Each outer twig carries one or two long hanging strands. Rounded leaf clusters are complete voxel volumes attached along connected twigs, with separated side buds and small twiglets. The geometry does not randomly delete individual leaf voxels or produce a dithered cloud.

## Voxel continuity

The generator rasterizes the full transformed source voxel volume. It does not round enlarged voxel centers into isolated points. The Java geometry probe requires exactly one face-connected wood component and one face-connected whole-tree component. It also checks the five major boughs, branch-fork hierarchy, build-height scaling, canopy count and discovery radius.

## Bloomlands placement

- The canonical 2x2 rare-cell province identity is read from the same warped `WildLayers` field that assigns the actual Bloomlands biome.
- Each province resolves to one deterministic interior anchor. A small fixed fallback lattice chooses a safe root site near that anchor if its exact centre is protected by a road, city, farm or water parcel.
- The random 28% Mother Willow chance gate is removed. The old test that required a 780-block uninterrupted Bloomlands ring is also removed.
- Chunks within the generated tree envelope evaluate the same province anchor and draw only their own tree slice. This elects one root per province when at least one of the deterministic safe root sites is available.
- No new whole-tree biome-footprint check is applied. The actual tree geometry is not rejected merely because parts of its crown cross the province boundary.

## Cutoff status

The tree sink still applies the existing `TreeSite` ownership/protection check per emitted block. That check can produce an abrupt edge if it rejects columns within an otherwise continuous Bloomlands province. The province election does not claim to fix that separate writer-side cutoff. R20 must validate and correct the exact ownership seam without writing through roads, cities, farms, water or protected parcels.

## Verification

- Java 25 province-anchor probe: sampled production Bloomlands points resolve to stable interior anchors, and each anchor resolves back to itself within Bloomlands.
- Java geometry probe: one connected wood scaffold and one connected full tree, five major boughs, primary/secondary/terminal forks, world-relative height and full chunk discovery.
- Static QA: root-only biome eligibility, no 28% chance gate, no 780-block ring test, complete voxel rasterization, no random per-voxel dropout, and GodTree trunk/bough/canopy form.
- Live Paper 26.2 visual review and observation of the writer-side cutoff are still required.
