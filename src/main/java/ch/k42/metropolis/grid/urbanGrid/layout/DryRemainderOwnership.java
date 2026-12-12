package ch.k42.metropolis.grid.urbanGrid.layout;

/** Handoff of genuinely unassigned rural dry cells to woodland; city gaps stay unresolved. */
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

    interface GeneratedCityMask {
        boolean contains(int x, int z);
    }

    static Result commit(WorldLayout.Domain domain, WorldLayout.Mask shore,
                         PlannedShoreOwnership.Prepared prepared) {
        return commit(domain, shore, prepared, null);
    }

    static Result commit(WorldLayout.Domain domain, WorldLayout.Mask shore,
                         PlannedShoreOwnership.Prepared prepared, GeneratedCityMask generatedCity) {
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

                // A dry leftover inside a generated city is not countryside.
                // Leave it unclaimed so the layout audit fails closed and the
                // renderer cannot disguise a missing district/road owner as forest.
                if (generatedCity != null && generatedCity.contains(x, z)) {
                    domain.kind[i][j] = WorldLayout.UNCLAIMED;
                    result.unresolved++;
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

                // Forest is the ultimate dry-ground owner. Do not leave a
                // dry ZONE or an unpopulated cell simply because the planner
                // failed to give it to a block/road. Keep that failure visible
                // through Result.unresolved and auditCompletedCoverage(); the
                // natural paint is a safe fallback, not a claim that the
                // subdivision was geometrically correct.
                domain.kind[i][j] = WorldLayout.NATURAL;
                result.woodland++;
                if (stillNeedsUrbanOwnership || touchesCity) result.unresolved++;
            }
        }
        return result;
    }

    private static long key(int x, int z) {
        return ((long) x << 32) ^ (z & 0xffffffffL);
    }
}
