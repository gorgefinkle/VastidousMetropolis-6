# R17 — GodTree-inspired Mother Willow

R17 is based on R16, retaining the R15 removal of biome-generated lakes/outlet waterways, independent CreekOrigin creeks, main rivers, oceans, and R16 Bloomlands province recovery.

## Mother Willow

- The uploaded GodTreePack Willow 2-1 / Willow 2-3 schematics have a 277 × 205 × 122 block envelope. Their defining features are a broad, low-spreading woody skeleton, several heavy leaders, and hanging foliage curtains.
- Retain the original Mother Willow root plate.
- Add five main boughs joining the bole at different heights and spreading outward.
- Size main boughs and leaders against the actual parent bole radius at the joining node. Leader side branches inherit the pipe-model radius at their exact attachment location; forks inherit the parent's terminal cross-section.
- Restore the older 4–7-shoot hanging foliage, including the original woody pendulous shoots, frequent leaf clusters, and side buds. No fence trails.
- Scale height relative to the actual world's getMaxHeight(), targeting 12 blocks below the build ceiling. Preserve a broad horizontal scale of at least 1.20x.

## Validation

The new R17 geometry probe checks ceiling-relative height, broad reference-scale footprint, five boughs, parent-junction diameters, and the restored hanging leaf pattern. Java 25 Maven build and inherited R15/R16 regression audits remain in the workflow. Live Paper 26.2 visual review is still required.
