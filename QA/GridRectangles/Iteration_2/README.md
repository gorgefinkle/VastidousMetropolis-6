# GridRectangles — Iteration 2

This iteration preserves rectangle geometry and per-schematic dimensions while correcting catalogue organization and plot-floor authoring.

## Asset order

Populated assets are placed in this order:

1. Schematic type (BUILD, then FILLER, ROAD, HIGHWAY)
2. Primary context (OCEAN assets form their own group)
3. Original deterministic catalogue iteration within each type/context group

Each type/context family is packed independently into its own contiguous rectangular band before the bands are combined. A later small boat therefore cannot be placed into an earlier building family's leftover rectangle. Catalogue order is preserved inside the band; no randomizing or renumbering is used.

## Surface assignment

The complete slot layout is passed into PlotworldChunkGenerator before the world is created. Each chunk gets its final floor blocks during chunk generation, with no later repaint:

- Plot footprints, including unused future-build lots: grass blocks
- Streets and separators: stone bricks
- Plot border: bottom-half resin-brick slab

The later street chunk queue only causes required chunks to generate. It does not rewrite the floor after schematic placement.

## Cutout authoring

Place polished blackstone brick slabs on the bottom edge row of the selected plot. Each contiguous run represents one cutout span. Ordinary schematics may mark only the NORTH/front edge and save that span as `cutouts`; a `LANDMARK` schematic may mark all four edges and saves `cutoutN/E/S/W`. Keep markers at least one block away from corners.

When /metroplot save runs, it reads the north/east/south/west marker runs and converts them into cutoutN, cutoutE, cutoutS and cutoutW CONFIG entries; removes marker blocks from the saved schematic; writes a matching JSON sidecar beside the unincorporated schematic; and preserves original import/cache files.

For a new plot, a marker-only sidecar is completed by the normal /metroplot tag add <CONTEXT> wizard.
