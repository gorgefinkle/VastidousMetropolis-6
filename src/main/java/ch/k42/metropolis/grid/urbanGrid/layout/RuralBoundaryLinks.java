package ch.k42.metropolis.grid.urbanGrid.layout;

import ch.k42.metropolis.grid.urbanGrid.enums.ContextType;

/** Protect only planned roads that directly separate FARM from wilderness or physical water/bank. */
final class RuralBoundaryLinks {
    private RuralBoundaryLinks() { }
    private static long key(int x, int z) { return ((long) x << 32) ^ (z & 0xffffffffL); }

    /** A temporary dry creek lattice reservation is not a physical water/bank boundary. */
    static boolean physicalWaterZone(boolean inZone, boolean creekPlanningOnlyDry) {
        return inZone && !creekPlanningOnlyDry;
    }

    private static boolean physicalWaterAt(WorldLayout.Mask water, int x, int z) {
        if (water == null) return false;
        boolean planningOnlyDry = water instanceof WaterField field
                && field.isCreekPlanningOnlyDryAt(x, z);
        return physicalWaterZone(water.at(x, z), planningOnlyDry);
    }

    private static ContextType blockContext(WorldLayout.Domain domain, int x, int z) {
        if (domain.kindAt(x, z) != WorldLayout.BLOCK) return null;
        for (WorldLayout.Rect rect : domain.blocks) {
            if (x >= rect.minX && x <= rect.maxX && z >= rect.minZ && z <= rect.maxZ) {
                return domain.contexts.get(rect);
            }
        }
        return null;
    }

    private static boolean farm(WorldLayout.Domain domain, int x, int z) {
        return blockContext(domain, x, z) == ContextType.FARM;
    }

    private static boolean wilderness(WorldLayout.Domain domain, WorldLayout.Mask water, int x, int z) {
        int kind = domain.kindAt(x, z);
        if (kind == WorldLayout.NATURAL) return true;
        if (kind == WorldLayout.BLOCK) return blockContext(domain, x, z) == ContextType.FOREST;
        return kind == WorldLayout.ZONE && physicalWaterAt(water, x, z);
    }

    private static boolean direct(WorldLayout.Domain domain, WorldLayout.Mask water, int x, int z) {
        if (domain.kindAt(x, z) != WorldLayout.STREET) return false;
        return farm(domain, x, z + 1) && wilderness(domain, water, x, z - 1)
                || farm(domain, x, z - 1) && wilderness(domain, water, x, z + 1)
                || farm(domain, x + 1, z) && wilderness(domain, water, x - 1, z)
                || farm(domain, x - 1, z) && wilderness(domain, water, x + 1, z);
    }

    static int protect(WorldLayout.Domain domain, WorldLayout.Mask water) {
        int added = 0;
        for (int x = domain.minX; x <= domain.maxX; x++) {
            for (int z = domain.minZ; z <= domain.maxZ; z++) {
                if (direct(domain, water, x, z) && domain.ruralBoundaryRoads.add(key(x, z))) added++;
            }
        }
        return added;
    }
}
