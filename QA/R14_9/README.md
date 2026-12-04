# R14.9 — variantGroup hard clone-radius behavior

`variantGroup` belongs in each separately authored schematic `CONFIG.json` that represents a member of the same building family:

```json
{
  "buildName": "church_west",
  "variantGroup": "church"
}
```

A second church config uses the same `"variantGroup": "church"` value. The configs and schematics remain separate candidates. Their normal configured appearance odds remain unchanged; there is no variant-weight field.

When a member is placed, the ordinary hard `cloneRadius` excludes every other member of that explicit group. The same rule applies to landmark placement, including the persistent cross-tile landmark placement index.

The tag does not affect Dense Residential family locking, candidate eligibility, or the optional soft variant-penalty system. Without a tag, the existing exact imported-schematic `groupId` hard duplicate behavior remains unchanged.
