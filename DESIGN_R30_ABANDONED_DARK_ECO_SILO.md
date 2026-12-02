# R30 — Abandoned monumental silo and complete lower facility

This branch is a clean rebuild from the R28 integration base. The old R14.42 /
R28 missile-silo geometry and the failed R29 annex prototype are intentionally
not reused.

## Silo silhouette and surface

- A monumental circular hatch with six thick, interlocking sliding sectors.
- Four deterministic states: sealed, ajar, half-open, and jammed.
- Rust is mottled per panel, with dark mechanical ribs, seized actuator housings
  and a thick layered collar.
- When open, the real deep shaft is exposed. No grated cover, security fence,
  access road, vehicle gate, floodlights, guard post or surface ladder exit.
- The shaft ladder ends at a protected landing/vestibule under the hatch.

## Rebuilt shaft

- A reinforced, weathered cylindrical shaft with deep structural buttresses.
- A corroded, hollow missile remnant and a small number of staggered maintenance
  catwalks tied into the shell by solid support beams.
- No reuse of the old launch table, four-post gantry, eight-level annular rails,
  control-room wing or old surface apron.

## Separate lower facility

The facility is a separate rectangular building near the lower third of the
shaft, with a single enclosed connector. It is not embedded in the shaft wall
and no rooms wrap around the silo.

All facility types share:
- an outer blast door, an arrival corridor, a second security door, reception
  and a large central commons;
- a director's office, administration/records, briefing room and communications;
- a mess hall, adjacent full kitchen, staff quarters, washrooms/showers and
  infirmary;
- power generation, water filtration, maintenance and general storage.

The laboratory type adds wet-lab benches, specimen storage, containment and
instrumentation/observation. The fallout-shelter type adds hydroponics,
long-term food stores, water reserves and a furnished recreation/library room.

Rooms include lighting, furniture, equipment, lockers, beds, tables, chairs,
cabinets, work surfaces, storage and restrained abandonment clutter. This is
meant to read as a once-occupied facility, not empty rooms with a few blocks.

## Variability and placement

- A lower facility is independently optional (65% selection chance). When
  present, its type is selected separately as either a laboratory or a
  fallout shelter; when absent, the shaft and protected landing still build.
- Hatch state, facility presence/type and flood condition use separate rolls.
- The flooded state raises water through the lower silo only; the entry and
  inhabited floors remain above the waterline.
- The original 6x6-chunk surface reservation and centre calculation are kept.
  The planner additionally verifies an 8x8 same-height subsurface envelope, but
  does not mark its outer two-chunk ring used. Existing fields may remain on the
  surface above the detached lower facility, with no road or security overlay.
- The surface remains road-free: no access spur, paved approach, fence, gate,
  guard post, floodlight line or security road is painted around the hatch.
- The existing farm painter remains chunk-clipped; the new geometry is a pure
  deterministic function of world seed, site position and selected states.

## Validation status

This is an initial geometry implementation, not visually approved. The Java
build and geometry probes must pass, then the structure must be inspected in a
generated Paper 26.2 world. The hatch state silhouettes, shaft visibility,
protected ladder landing, room connectivity, facility furnishing, flooding,
and surrounding farm-field preservation all require inspection. Branch growth
is staged until the exact adjacent road/building cutout pairs have completed;
branches are not rejected or shortened to work around late cutout edits.
