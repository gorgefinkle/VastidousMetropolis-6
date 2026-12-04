package ch.k42.metropolis.grid.urbanGrid.layout;

import ch.k42.metropolis.grid.urbanGrid.enums.ContextType;

/**
 * Protect only ALREADY PLANNED street pieces that directly separate FARM
 * from wilderness. Adjacent connectors do not inherit boundary ownership;
 * they remain subject to the normal Morphomos dissolution rule.
 */
final class RuralBoundaryLinks {
    private RuralBoundaryLinks() {}
    private static long key(int x,int z){return ((long)x<<32)^(z&0xffffffffL);}

    private static ContextType blockContext(WorldLayout.Domain d,int x,int z) {
        if(d.kindAt(x,z)!=WorldLayout.BLOCK)return null;
        for(WorldLayout.Rect r:d.blocks) if(x>=r.minX&&x<=r.maxX&&z>=r.minZ&&z<=r.maxZ)
            return d.contexts.get(r);
        return null;
    }
    private static boolean farm(WorldLayout.Domain d,int x,int z) {
        return blockContext(d,x,z)==ContextType.FARM;
    }
    private static boolean wilderness(WorldLayout.Domain d,WorldLayout.Mask water,int x,int z) {
        int k=d.kindAt(x,z);
        if(k==WorldLayout.NATURAL)return true;
        if(k==WorldLayout.BLOCK)return blockContext(d,x,z)==ContextType.FOREST;
        // An unsolved (UNCLAIMED) cell has no committed identity. A ZONE
        // cell, however, is independently reserved for water, shore, or
        // the bounded creek's unbuilt dry bank and is never another FARM.
        return k==WorldLayout.ZONE && water!=null && water.at(x,z);
    }
    private static boolean direct(WorldLayout.Domain d,WorldLayout.Mask water,int x,int z) {
        if(d.kindAt(x,z)!=WorldLayout.STREET)return false;
        return farm(d,x,z+1)&&wilderness(d,water,x,z-1)
            || farm(d,x,z-1)&&wilderness(d,water,x,z+1)
            || farm(d,x+1,z)&&wilderness(d,water,x-1,z)
            || farm(d,x-1,z)&&wilderness(d,water,x+1,z);
    }
    static int protect(WorldLayout.Domain d,WorldLayout.Mask water) {
        // Only a street cell that independently separates FARM from
        // wilderness is a mandatory rural boundary road. Do not propagate
        // ownership to adjacent connectors: those cells may lie on a
        // FOREST/creek or creek/creek seam and must remain eligible for the
        // normal Morphomos dissolution rule.
        int added=0;
        for(int x=d.minX;x<=d.maxX;x++)for(int z=d.minZ;z<=d.maxZ;z++) {
            if(direct(d,water,x,z) && d.ruralBoundaryRoads.add(key(x,z))) added++;
        }
        return added;
    }
}
