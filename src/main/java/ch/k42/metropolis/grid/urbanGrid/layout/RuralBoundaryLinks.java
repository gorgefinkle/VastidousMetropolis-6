package ch.k42.metropolis.grid.urbanGrid.layout;

import ch.k42.metropolis.grid.urbanGrid.enums.ContextType;
import java.util.HashSet;
import java.util.Set;

/**
 * Protect ALREADY PLANNED street pieces along a countryside/wilderness
 * boundary, plus their immediate street junctions.  The rectangle's road
 * geometry is not altered: this only records mandatory owners before
 * Morphomos decides which same-context internal streets may disappear.
 *
 * A NATURAL cell is an explicit, committed wilderness parcel in the world
 * plan.  Treating it as UNKNOWN here silently converted FARM/FOREST frontage
 * into an eligible FARM/FARM seam and stranded creek-side road corners.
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
    private static boolean street(WorldLayout.Domain d,int x,int z) {
        return d.kindAt(x,z)==WorldLayout.STREET;
    }
    private static boolean sameContextOpposite(WorldLayout.Domain d,int x,int z) {
        ContextType w=blockContext(d,x-1,z),e=blockContext(d,x+1,z);
        ContextType n=blockContext(d,x,z-1),s=blockContext(d,x,z+1);
        return w!=null&&w==e && w.isMorphomos() || n!=null&&n==s && n.isMorphomos();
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
