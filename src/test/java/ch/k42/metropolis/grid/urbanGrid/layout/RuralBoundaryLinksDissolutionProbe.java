package ch.k42.metropolis.grid.urbanGrid.layout;

import ch.k42.metropolis.grid.urbanGrid.enums.ContextType;

/**
 * Regression probe for the distinction between a real FARM/NATURAL frontage
 * and an internal seam within the shared NATURAL boundary family.
 */
public final class RuralBoundaryLinksDissolutionProbe {
    private RuralBoundaryLinksDissolutionProbe() { }

    private static long key(int x,int z) {
        return ((long)x<<32)^(z&0xffffffffL);
    }

    private static WorldLayout.Domain domain() {
        return new WorldLayout.Domain(1,-4,-4,4,4,16);
    }

    private static void kind(WorldLayout.Domain d,int x,int z,int kind) {
        d.kind[x-d.minX][z-d.minZ]=(byte)kind;
    }

    private static void block(WorldLayout.Domain d,int x,int z,ContextType context) {
        WorldLayout.Rect r=new WorldLayout.Rect(x,z,x,z);
        d.blocks.add(r);
        d.contexts.put(r,context);
        kind(d,x,z,WorldLayout.BLOCK);
    }

    private static void check(boolean condition,String message) {
        if(!condition)throw new AssertionError(message);
    }

    private static void directFarmForestFrontageSurvives() {
        WorldLayout.Domain d=domain();
        kind(d,0,0,WorldLayout.STREET);
        block(d,0,-1,ContextType.FOREST);
        block(d,0,1,ContextType.FARM);

        int added=RuralBoundaryLinks.protect(d,null);
        check(added==1,"direct FARM/FOREST frontage must reserve exactly its own road cell");
        check(d.ruralBoundaryRoads.contains(key(0,0)),
                "direct FARM/FOREST frontage was not preserved");
        check(!WorldLayout.sameBoundaryFamilyOpposite(d,0,0),
                "FARM/FOREST is a mixed boundary, not a same-family seam");
    }

    private static void naturalConnectorIsNotExpanded(int northKind,int southKind,
                                                       boolean northForest,String label) {
        WorldLayout.Domain d=domain();

        // The west/east streets are valid, direct FARM/FOREST frontage anchors.
        kind(d,-1,0,WorldLayout.STREET);
        kind(d,1,0,WorldLayout.STREET);
        block(d,-1,-1,ContextType.FOREST);
        block(d,-1,1,ContextType.FARM);
        block(d,1,-1,ContextType.FOREST);
        block(d,1,1,ContextType.FARM);

        // The middle street is only a connector; its own north/south faces
        // are both in the shared natural family.
        kind(d,0,0,WorldLayout.STREET);
        if(northForest) block(d,0,-1,ContextType.FOREST);
        else kind(d,0,-1,northKind);
        kind(d,0,1,southKind);

        int added=RuralBoundaryLinks.protect(d,(x,z)->false);
        check(d.ruralBoundaryRoads.contains(key(-1,0)) &&
              d.ruralBoundaryRoads.contains(key(1,0)),
                label+": legal FARM/FOREST anchor roads must remain protected");
        check(!d.ruralBoundaryRoads.contains(key(0,0)),
                label+": natural-to-natural connector was incorrectly protected");
        check(added==2,label+": only the two direct boundary anchors should be added");
        check(WorldLayout.sameBoundaryFamilyOpposite(d,0,0),
                label+": same-family natural seam was not recognized");
    }

    private static void familyChecksMatchPlanRegions() {
        WorldLayout.Domain d=domain();
        block(d,-1,0,ContextType.FOREST);
        kind(d,1,0,WorldLayout.ZONE);
        check(WorldLayout.sameBoundaryFamilyOpposite(d,0,0),
                "FOREST/CREEK must count as one natural boundary family");

        WorldLayout.Domain creek=domain();
        kind(creek,-1,0,WorldLayout.ZONE);
        kind(creek,1,0,WorldLayout.ZONE);
        check(WorldLayout.sameBoundaryFamilyOpposite(creek,0,0),
                "CREEK/CREEK must count as one natural boundary family");

        WorldLayout.Domain mixed=domain();
        block(mixed,-1,0,ContextType.FARM);
        block(mixed,1,0,ContextType.FOREST);
        check(!WorldLayout.sameBoundaryFamilyOpposite(mixed,0,0),
                "FARM/FOREST must remain a mixed boundary");
    }

    public static void main(String[] args) {
        directFarmForestFrontageSurvives();
        naturalConnectorIsNotExpanded(WorldLayout.BLOCK,WorldLayout.ZONE,true,
                "FOREST/CREEK connector");
        naturalConnectorIsNotExpanded(WorldLayout.ZONE,WorldLayout.ZONE,false,
                "CREEK/CREEK connector");
        familyChecksMatchPlanRegions();
        System.out.println("RuralBoundaryLinksDissolutionProbe PASS: FARM/FOREST retained; FOREST/CREEK and CREEK/CREEK connector spillover blocked; dry-frame seams use the same family rule.");
    }
}
