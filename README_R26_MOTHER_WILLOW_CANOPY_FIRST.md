# R26 — Mother Willow canopy-first redesign

R26 replaces the R25 wood-heavy GodTree form with a classic mature weeping-willow silhouette: a comparatively slender, tapering bole supports a much broader, rounded canopy whose visual mass is carried by foliage.

## Geometry changes

- Main bole radius reduced from roughly 40 source blocks at the base to roughly 17, then tapered quickly to about 1.35 near the top. The root plate is reduced proportionally.
- The bole meanders upward into the canopy envelope and leaves twelve blocks of build-height clearance.
- Seven lighter radial crown arms create a wide, irregular umbrella frame. Three thinner leaders lift and round the upper crown without becoming trunk-sized forks.
- Major limbs rise and sweep outward at shallower angles. The branch hierarchy divides into shorter subordinate arms.
- Dense weeping foliage now attaches at several branch orders and along the length of the crown scaffold. Each pendant contains a connected leaf spine with close-set, variable clusters and occasional side sprays.
- The design deliberately targets a foliage-dominant mass while retaining a single connected wooden skeleton and connected chunk-local geometry.
- Horizontal reach remains bounded by the existing 416-block decoration allowance.

## Preserved behavior

- R25 canonical root/terrain context resolution and root-only parcel eligibility remain unchanged.
- Natural block replacement guards and chunk-local writing remain.
- R25 Bloomlands-only 64-block inland setback from ocean, river and creek edges remains. No other biome receives this rule.

## R26 validation

The R26 CI workflow checks:

- connected wood skeleton and connected complete tree;
- representative chunk slices against the full deterministic geometry;
- a broad crown-to-bole ratio, minimum canopy footprint and tapered trunk profile;
- foliage block volume exceeding the wood framework;
- multi-directional foliage distribution and the live wood/leaf state adapter;
- build-height clearance, maximum horizontal reach, Maven build and exact one-JAR-plus-source delivery package.

Automated geometry tests are not a substitute for visual approval in a live Paper 26.2 world. The new output must still be inspected in-game before this shape is considered approved.
