# R18 — GodTree-form Mother Willow

R18 continues from the verified R17 Java 25 build and preserves the inherited R15 waterway cleanup and R16 Bloomlands province recovery.

## Mother Willow design

- The original Mother Willow root plate and root geometry are retained.
- Roots, trunk, and all major/secondary limbs use one consistent OAK_LOG material. The uploaded schematics guide form, not the wood palette.
- The above-ground form favors the GodTree reference: broad low-spreading co-dominant boughs, curved heavy scaffold limbs, multiple upright leaders, irregular hierarchical forks, and layered hanging foliage curtains.
- Foliage is built as overlapping rounded leaf lobes along drooping twig curtains with shorter side sprays. The previous Mother Willow 4–7 narrow tassel generator is replaced.
- The overall tree targets 12 blocks below the actual world's getMaxHeight(), with horizontal scale remaining broad. On a 320-high world the target top is Y=308.
- Chunk-slice rendering keeps the enlarged outer crown available across its full footprint.

## Validation

- Offline geometry probe asserts the generated top is within two blocks of the world-relative target, verifies the wide footprint and five major boughs, and checks scaling for multiple build heights.
- CI runs the inherited R15 water/CreekOrigin audit, R16 Bloomlands picker probes, Java 25 Maven build, embedded version check, and exact release packaging.
- Live Paper 26.2 visual review remains required after installation.
