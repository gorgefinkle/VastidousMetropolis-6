# R19 — Connected GodTree-form Mother Willow and natural ocean floor

R19 follows R18 after visual testing exposed discontinuous scaled voxels, a square outer crop, and clumpy foliage with a blunt crown.

## Mother Willow
- Retains the original root layout and one-material OAK_LOG treatment for roots, trunk and branches.
- Rasterizes transformed source voxel volumes instead of rounding each voxel center. Adjacent source voxels remain face-connected after scaling.
- Scales roots and the parent bole through one consistent transform so their junctions cannot split.
- Extends chunk discovery to the full 400-block tree envelope. Candidate roots must be in Bloomlands; the complete crown is checked against hard forest ownership boundaries, while it may naturally overhang adjacent wilderness biomes.
- Replaces dithered leaf blobs with overlapping, long-drooping foliage curtains.
- Extends upper leaders and the main bole into forked living scaffold branches instead of blunt terminal pegs.
- Keeps the crown 12 blocks below the world's actual build-height limit.

## Ocean
- Removes SPONGE_GARDEN selection and wet-sponge placement. Sponge is no longer an ocean habitat or seabed material.
- Keeps natural sand, gravel, clay and rock seabed, plus seagrass, kelp, coral reefs and rare hydrothermal vents.

## Validation
- R19 geometry probe requires exactly one face-connected wood component and exactly one connected component for the complete tree.
- Checks world-relative build-height scaling, radial extent versus chunk-discovery reach, major boughs and the dense hanging canopy.
- Checks full Bloomlands and parcel-ownership footprint before placing a landmark.
- Checks zero sponge habitats and absence of sponge materials from the ocean painter.
- Preserves R15 waterway/CreekOrigin, R16 Bloomlands, Java 25 Maven, exact package and embedded-version checks.

Live Paper 26.2 visual review remains required.
