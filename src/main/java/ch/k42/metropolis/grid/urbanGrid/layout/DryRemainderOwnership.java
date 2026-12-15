package ch.k42.metropolis.grid.urbanGrid.layout;

/** Handoff of genuinely unassigned dry cells to woodland, reconstructed from R30ea. */
final class DryRemainderOwnership {
    private DryRemainderOwnership() { }

    static final class Result {
        int woodland;
        int shore;
        int unresolved;
    }

    static Result commit(WorldLayout.Domain domain, WorldLayout.Mask shore) {
        return commit(domain, shore, new PlannedShoreOwnership.Prepared(shore,
                domain.minX,domain.minZ,domain.maxX,domain.maxZ));
    }

    static Result commit(WorldLayout.Domain domain, WorldLayout.Mask shore,
                         PlannedShoreOwnership.Prepared prepared) {
        Result result = new Result();
        for (int i = 0; i < domain.kind.length; i++) {
            for (int j = 0; j < domain.kind[i].length; j++) {
                if (!domain.owned[i][j]) continue;
                if (domain.kind[i][j] != WorldLayout.ZONE && domain.kind[i][j] != WorldLayout.UNCLAIMED) continue;
                int x = domain.minX + i, z = domain.minZ + j;
                // Actual water and the renderer's own bank/shore remain ZONE.
                // Only dry ZONE and in-domain UNCLAIMED remainders reach the forest handoff.
                if (shore != null && shore.at(x,z)) {
                    domain.kind[i][j] = WorldLayout.ZONE;
                    result.shore++;
                    continue;
                }
                if (prepared.owns(x,z)) {
                    domain.kind[i][j] = WorldLayout.ZONE;
                    result.shore++;
                    continue;
                }

                boolean stillNeedsUrbanOwnership =
                        (domain.shoreRoad != null && domain.shoreRoad[i][j])
                        || (domain.noRing != null && domain.noRing[i][j])
                        || (domain.fixedRoadBeforeCarve != null && domain.fixedRoadBeforeCarve[i][j])
                        || domain.urbanBoundaryRoads.contains(key(x,z))
                        || domain.creekOutletRing.containsKey(key(x,z));
                boolean touchesCity = false;
                for (int dir = 0; dir < 4; dir++) {
                    int xx = x + (dir == 0 ? -1 : dir == 1 ? 1 : 0);
                    int zz = z + (dir == 2 ? -1 : dir == 3 ? 1 : 0);
                    if (domain.kindAt(xx,zz) == WorldLayout.BLOCK) { touchesCity = true; break; }
                }

                // Determine whether this is genuinely unused outer woodland
                // BEFORE assigning a terrain owner. A dry interior remainder
                // is evidence that the initial subdivision failed; painting it
                // as NATURAL would hide the bad cut as a forest strip even
                // though the domain was marked failed afterwards.
                boolean legitimateOuter = WorldLayout.legitimateOuterForestRemainder(
                        domain,domain.blocks,x,z);
                if (stillNeedsUrbanOwnership || touchesCity || !legitimateOuter) {
                    // Fail closed at the cell level too. UNCLAIMED is not
                    // interpreted by UrbanGrid as forest or shoreline, so a
                    // bad subdivision cannot become a visually plausible
                    // woodland strip. The domain audit records the failure.
                    domain.kind[i][j] = WorldLayout.UNCLAIMED;
                    result.unresolved++;
                } else {
                    domain.kind[i][j] = WorldLayout.NATURAL;
                    domain.naturalOrigin[i][j] = WorldLayout.NATURAL_ORIGIN_OUTER_DRY_REMAINDER;
                    result.woodland++;
                }
            }
        }
        return result;
    }

    private static long key(int x, int z) {
        return ((long) x << 32) ^ (z & 0xffffffffL);
    }
}
