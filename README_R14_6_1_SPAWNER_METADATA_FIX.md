# R14.6.1 — Spawner Metadata Correction

**Version:** `0.1.29-R14.6.1-Spawner-Metadata-Fix-DEV`  
**Target:** Paper 26.2 / Java 25  
**Parent:** R14.6 compact branch-growth source

## Finding from the uploaded server log

The uploaded log is from Metropolis `0.1.26-R14.50-Terrain-Integrated-Hydrology-DEV`, not R14.6. It records 5,234 `Spawner coordinates were wrong!` warnings across the 8-hour run.

The current source has a deterministic mismatch in `FileClipboard`: the schematic scanner records both `SPONGE` and `WET_SPONGE` as spawner placeholders, but the deferred restoration path accepted only `SPONGE`. A wet-sponge placeholder was therefore collected as a spawner candidate and then rejected during restoration.

## Changes

- Deferred restoration now accepts both `Material.SPONGE` and `Material.WET_SPONGE`, matching the source-marker collection rule.
- Unexpected material types are aggregated once per metadata restoration batch. The warning reports the schematic filename, group, base chunk, rejected count, actual material counts, and up to four world/local coordinate examples.
- Added `SpawnerPlaceholderProbe` to verify that both sponge variants are accepted and ordinary blocks such as stone and air are rejected.

This fixes the confirmed material-type mismatch. It does **not** assume that every warning in the old R14.50 log was caused by wet-sponge markers. Any remaining mismatches will now identify the actual material and coordinates so true offset/overlap errors can be fixed at their source.

## Retained R14.6 work

R14.6.1 keeps the compact eight-byte branch support buffer, coordinate-indexed readiness waits, shared timeout ticker, explicit async drain wakeups, and disk-backed deferred population queue with the active-inclusive 128-entry RAM cap.

## Validation

The workflow runs the spawner placeholder probe, branch buffer and wait-index probes, the 1,200-job disk queue restart/retry/migration test, the R14.51 backpressure probe, existing hydrology/world-generation regressions, and the complete Java 25 Maven build.

The supplied server log cannot validate R14.6.1 runtime behavior because it was generated using R14.50. Install this follow-up for the next runtime test.
