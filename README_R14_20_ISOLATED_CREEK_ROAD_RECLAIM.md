# Metropolis R14.20 — isolated creek-road reclaim candidate

This candidate addresses orphan RoadParcel cells left beside accepted creeks after Morphomos street dissolution.

## Change
- The creek-road retirement pass now considers both dead-end and isolated road cells.
- Isolated cells are reclaimed only when they are near an accepted creek, outside a lot footprint, not adjacent to a building, not protected by the immutable street/lane plan, not a committed city/city-road reservation, and not carrying an explicit creek-route edge.
- A connected accepted creek-local road remains protected.
- The chunk is assigned to the creek carrier when the creek owns any bank column; otherwise it is added to the shared dry-forest Morphomos region.
- Stale creek approach/perimeter markers are cleared only for an actually isolated orphan.

## Verification
- Full Java 25 Maven package build: PASS in GitHub Actions.
- Seven ownership-policy regression cases: PASS.
- This is not yet a seed-specific replay of world seed -753984001592427150 at chunks (89,-613) and (90,-613), and it has not yet been tested in a live Paper world. Keep the PR in draft until those checks are done.
