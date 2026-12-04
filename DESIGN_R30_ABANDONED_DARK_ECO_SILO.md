# R33 — Abandoned silo with accessible rocket cargo

The silo no longer generates any detached underground facility. The laboratory,
fallout shelter, lower building, room partitions, furnishings, internal facility
access, and connector have been removed from the planner and geometry.

## Retained silo structure

- Monumental circular hatch with six thick, interlocking sliding sectors.
- Four deterministic hatch states: sealed, ajar, half-open, and jammed.
- Weathered cylindrical shaft, reinforced shell and radial buttresses.
- Corroded hollow missile remnant inside the shaft.
- Staggered maintenance catwalks and the protected ladder landing beneath the hatch.
- Optional flooding affects the shaft around the rocket, not the rocket's cargo space.
- The original road-free surface behavior remains: no driveway, road, gate, fence,
  guard post, or security perimeter is painted.

## Rocket cargo

The rocket casing has a grounded interior cargo deck and a deliberate lower breach
so the player can enter it from the shaft. Inside are:

- One guaranteed top-tier residential loot chest. It bypasses the optional farm
  chest spawn-odds setting, while still respecting the configured chest-name/loot
  integration and configured maximum loot level, even if optional chest renaming is disabled.
- Four TNT blocks arranged around the chest as a visible secured payload.
- A water-exclusion radius around the rocket so the flooded variant cannot overwrite
  the chest, TNT, or cargo deck.

## Placement and preservation

The silo keeps its rare 4% selection chance, 6x6-chunk surface footprint,
orientation selection, hatch-state selection, and optional shaft flooding.
There is no longer an 8x8 subsurface reservation because no detached facility is
painted beneath neighboring fields. The farm painter remains chunk-clipped and
deterministic. Schematic streets and highways are not modified by this feature.

## Validation

The R33 source audit verifies facility-generation code is absent, the rocket chest
is guaranteed and top-tier, TNT is placed inside the rocket, and flooding excludes
the cargo area. The geometry probe covers all 4 orientations, all 4 hatch states,
both flood states, deterministic output, build bounds, chest tier and TNT presence.
The full Java 25 / Paper 26.2 build and release packaging are required before the
JAR is considered ready to test. In-game inspection is still required to approve
the visual result.
