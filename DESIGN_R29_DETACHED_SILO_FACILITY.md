# R29 — Detached underground silo facilities

## Generation model

The R28 missile silo remains the primary, complete landmark. Its three existing
surface/interior variants remain independent and unchanged. The new laboratory
and fallout shelter are optional, separate underground facilities, not wings
or rooms built into the silo.

After a silo has been selected and its original 6×6-chunk surface footprint
reserved, R29 performs an independent deterministic 25% facility roll. A
second independent hash chooses laboratory or fallout shelter with equal
probability. Neither roll advances the existing farm random streams.

If the roll succeeds, the planner checks two inward-facing cardinal directions
for a region-contiguous underground route and a clear footprint. The complex
is placed inside the same 16×16-chunk farm cell, but outside the silo's reserved
6×6-chunk site and outside already-used structure chunks. If neither route fits,
the silo remains standalone.

## Physical separation

- The silo remains unchanged except for the single doorway opened in its lowest
  control-centre level when an annex is actually selected.
- A narrow, reinforced personnel tunnel exits the outer silo wall, descends
  eight blocks over 32 blocks, and passes through two closed blast bulkheads.
- The facility rooms begin at 78 blocks from the silo centre, beyond the
  46-block silo perimeter. There are no east/west wings or facility rooms
  wrapped around the silo.
- The independent facility floor is 72 blocks below the farm surface, eight
  blocks below the lowest silo control-centre floor.
- The annex writes only below the surface safety plane; it does not construct
  an above-ground building, apron, fence, entrance tower, or surface path.

## Surface preservation

The annex is held in a separate underground-only feature list. It is not
included in FarmLayout.reserved(), is not marked in the surface used grid,
and does not change the 6×6 silo reservation. FarmField.java,
FarmGenerator.java, FarmPainter.java, FarmMissileSilo.java, and
FarmMissileSiloGeometry.java remain byte-identical to R28.

## Validation

QA/R29/run_silo_annex_probe.sh checks both facility types in all four
orientations, confirms the connector and room doorways are open, asserts the
rooms are detached from the silo perimeter and remain underground, and checks
full-geometry/chunk-slice parity. A source audit verifies independent placement
hashes and the separation between surface reservations and underground paint.
