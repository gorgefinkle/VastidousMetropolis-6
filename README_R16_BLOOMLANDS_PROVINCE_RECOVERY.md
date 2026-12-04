# R16 — Restore coherent Bloomlands provinces

R16 is stacked on R15. It retains the R15 removal of biome-driven wilderness lakes and outlet waterways, and keeps CreekOrigin, main rivers, and oceans separate and unchanged.

## Observed failure

The R15 overworld and Nether startup logs both reported a configured Bloomlands share of 1% in the discrete biome-field summary, but 0.00% in the later 9,216-point production-picker sample. That later sample runs after the live blur, habitat bias, keep-away, sharpening, hard-border selection, and painter hash. It is the relevant check for what the terrain painter can actually place.

## Cause addressed

The rare-province lattice was already sized to keep special habitats large enough for giant landmarks, but its quota planner allocated those provinces only to Karstlands. Bloomlands had been left in the ordinary common-biome source grid. With the default rare 1% share, the common-grid smoothing and hard-border dominant-biome selection could erase it completely.

## R16 change

- Allocate Bloomlands its configured normalized share in the same deterministic, non-overlapping 2x2 rare-cell province lattice as Karstlands.
- Exclude Bloomlands from the common weighted source grid so the share is not double-counted.
- Preserve Bloomlands rare-province cores through the 3x3 majority cleanup, matching Karstlands.
- Keep the 512-block minimum rare-cell sizing and 1,024-block minimum province footprint.
- Keep Bloomlands rarity tied to its configured share; do not raise its share as a workaround.
- No changes to CreekOrigin, main rivers, oceans, or R15 lake/outlet-waterway removal.

## Required validation

The R16 workflow runs:
- The R15 source audit to ensure lakes/outlet waterways remain disabled and CreekOrigin is still separate.
- The discrete hard-border Bloomlands appearance probe.
- The full production-picker probe, including blur, habitat bias, keep-away, sharpening, hard borders, deterministic painter roll, giant-mushroom sites, and Mother Willow sites.
- Maven clean package and embedded-version verification.

A live Paper 26.2 visual test remains necessary after the resulting JAR is installed.
