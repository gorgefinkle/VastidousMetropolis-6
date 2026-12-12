package ch.k42.metropolis.grid.urbanGrid.layout;

import ch.k42.metropolis.grid.urbanGrid.enums.ContextType;

public final class RuralBoundaryLinksProbe {
    private RuralBoundaryLinksProbe() { }

    public static void main(String[] args) {
        require(!RuralBoundaryLinks.physicalWaterZone(false, false),
                "land outside the water mask must not count as a physical boundary");
        require(RuralBoundaryLinks.physicalWaterZone(true, false),
                "actual water/bank mask cells must remain physical boundaries");
        require(!RuralBoundaryLinks.physicalWaterZone(true, true),
                "temporary dry creek planning reservations must not become physical water boundaries");

        WorldLayout.Domain domain = new WorldLayout.Domain(1, 0, 0, 10, 10, 64);
        WorldLayout.Rect farm = new WorldLayout.Rect(4, 4, 4, 4);
        domain.blocks.add(farm);
        domain.contexts.put(farm, ContextType.FARM);
        domain.kind[4][4] = (byte) WorldLayout.BLOCK;
        domain.kind[4][2] = (byte) WorldLayout.NATURAL;
        domain.kind[4][3] = (byte) WorldLayout.STREET;
        domain.kind[5][3] = (byte) WorldLayout.STREET;
        domain.kind[5][2] = (byte) WorldLayout.STREET;

        int added = RuralBoundaryLinks.protect(domain, (x, z) -> false);
        require(added == 1, "only direct boundary street should be protected");
        require(domain.ruralBoundaryRoads.contains(key(4,3)), "direct FARM/wilderness boundary missing");
        require(!domain.ruralBoundaryRoads.contains(key(5,3)),
                "connector road was incorrectly promoted to mandatory frontage");
        System.out.println("PASS RuralBoundaryLinksProbe: actual water protection, dry-envelope rejection, direct edge ownership and connector release.");
    }

    private static long key(int x,int z){return ((long)x<<32)^(z&0xffffffffL);}
    private static void require(boolean ok,String message){if(!ok)throw new AssertionError(message);}
}
