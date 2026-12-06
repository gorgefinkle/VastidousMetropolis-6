# R72 validation notes

R72 corrects the CraftEngine municipal-sign resource installation by copying the two held-item model JSON files into the installed pack's `assets/metropolis/models/item/` tree. Both sign blocks use CraftEngine 26.11's supported `default:loot_table/self` template.

Spawn selection now uses `Mats.firstAirAboveIfLoaded` with the first air block above Metropolis's base-terrain cap as its fallback, preventing spawn selection from synchronously populating an unloaded chunk.

Ocean boat candidate variants that share dimensions and hull draft reuse the same footprint/depth gate result within a candidate origin. The cross-candidate depth memo is bounded to avoid unbounded growth during large tile scans.

The isolated validation workflow also packages the versioned JAR, one-JAR install ZIP, and complete source ZIP after the build checks pass.\n\nThe R72 acceptance audit is in `check_r72_plotworld_and_signs.py`. A successful source audit and Maven package do not substitute for a live Paper 26.2 startup, CraftEngine reload, and in-game sign placement test.
