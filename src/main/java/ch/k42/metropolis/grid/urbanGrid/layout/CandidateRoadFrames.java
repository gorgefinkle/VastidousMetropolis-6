package ch.k42.metropolis.grid.urbanGrid.layout;

import java.util.ArrayList;
import java.util.List;

/** Recovered ready-first district-frame search candidate validation from R30ea. */
final class CandidateRoadFrames {
    private static final int STREET = WorldLayout.STREET, LANE = WorldLayout.LANE, ZONE=WorldLayout.ZONE;
    private static final int[] DX={0,1,0,-1};
    private static final int[] DZ={-1,0,1,0};
    private CandidateRoadFrames() {}
    interface ExternalRoad { boolean at(int x,int z); }
    interface OuterRemainder { boolean at(int x,int z); }
    interface RoadWindowPolicy {
        /** Return null only when Morphomos will remove enough cells to break every listed new 2x2. */
        String failure(WorldLayout.Domain d, List<WorldLayout.Rect> blocks,
                       boolean[][] streets, boolean[][] closed, List<int[]> windows);
    }
    private static final ThreadLocal<String> LAST_FAILURE = ThreadLocal.withInitial(() -> "");

    static String lastFailure() {
        return LAST_FAILURE.get();
    }

    private static LayoutSearch.Result reject(String reason) {
        LAST_FAILURE.set(reason);
        return null;
    }

    static LayoutSearch.Result reserve(WorldLayout.Domain d, LayoutSearch.Result input, WorldLayout.Mask forbidden,
                                       int minBlock, int maxBlock, ExternalRoad external) {
        return reserve(d, input, forbidden, minBlock, maxBlock, external, (x,z) -> false);
    }

    static LayoutSearch.Result reserve(WorldLayout.Domain d, LayoutSearch.Result input, WorldLayout.Mask forbidden,
                                       int minBlock, int maxBlock, ExternalRoad external, OuterRemainder outer) {
        return reserve(d, input, forbidden, minBlock, maxBlock, external, outer, null);
    }

    static LayoutSearch.Result reserve(WorldLayout.Domain d, LayoutSearch.Result input, WorldLayout.Mask forbidden,
                                       int minBlock, int maxBlock, ExternalRoad external, OuterRemainder outer,
                                       RoadWindowPolicy roadWindowPolicy) {
        LAST_FAILURE.set("");
        if(input==null) return reject("search returned no candidate");
        int width=d.kind.length,depth=d.kind[0].length;
        boolean[][] streets=new boolean[width][depth], closed=new boolean[width][depth];
        for(int x=0;x<width;x++){
            System.arraycopy(input.street[x],0,streets[x],0,depth);
            System.arraycopy(input.closed[x],0,closed[x],0,depth);
        }
        List<WorldLayout.Rect> blocks=new ArrayList<>(input.blocks);
        // Keep the exact rectangles proposed by the initial cut. Frame
        // allocation may grow/inset a working copy; a failed transformed
        // rectangle must feed its no-good back to the original placement.
        List<WorldLayout.Rect> originalBlocks=new ArrayList<>(input.blocks);
        boolean[][] claimed=new boolean[width][depth];
        for(WorldLayout.Rect r:input.blocks) {
            for(int x=r.minX;x<=r.maxX;x++)for(int z=r.minZ;z<=r.maxZ;z++){
                if(!owned(d,x,z))return reject(
                        "district rectangle leaves its exact super-cell ownership at "+x+","+z
                                +" for block "+r);
                claimed[x-d.minX][z-d.minZ]=true;
            }
        }
        for(int x=0;x<width;x++)for(int z=0;z<depth;z++)if(streets[x][z]&&claimed[x][z]) {
            int wx=d.minX+x,wz=d.minZ+z;
            for(WorldLayout.Rect block:blocks) {
                if(wx>=block.minX && wx<=block.maxX && wz>=block.minZ && wz<=block.maxZ)
                    return reject("district rectangle overlaps another block or street at "
                            +wx+","+wz+" for block "+block);
            }
            return reject("candidate street intersects a district block at "+wx+","+wz);
        }
        for(int i=0;i<blocks.size();i++) {
            WorldLayout.Rect r=blocks.get(i);
            WorldLayout.Rect original=originalBlocks.get(i);
            for(int side=0;side<4;side++) {
                if(fullFrame(d,streets,r,side,external))continue;
                WorldLayout.Rect bigger=expanded(r,side);
                if(bigger.width()<=maxBlock && bigger.depth()<=maxBlock &&
                        canGrowToRoad(d,streets,claimed,r,side,forbidden,external)) {
                    r=bigger; blocks.set(i,r);
                    for(int p=0;p<length(r,side);p++){
                        int x=onX(r,side,p),z=onZ(r,side,p);
                        if(owned(d,x,z)) {
                            claimed[x-d.minX][z-d.minZ]=true;
                            closed[x-d.minX][z-d.minZ]=false;
                        }
                    }
                    continue;
                }
                boolean canPave=true;
                for(int p=0;p<length(r,side);p++){
                    int x=onX(r,side,p)+DX[side],z=onZ(r,side,p)+DZ[side];
                    if(!road(d,streets,x,z,external) && !pavable(d,claimed,x,z,forbidden)){
                        canPave=false;break;
                    }
                }
                if(canPave){
                    for(int p=0;p<length(r,side);p++){
                        int x=onX(r,side,p)+DX[side],z=onZ(r,side,p)+DZ[side];
                        if(owned(d,x,z) && !road(d,streets,x,z,external)) {
                            streets[x-d.minX][z-d.minZ]=true;
                            closed[x-d.minX][z-d.minZ]=false;
                        }
                    }
                    continue;
                }
                WorldLayout.Rect smaller=inset(r,side);
                if(smaller.width()<minBlock || smaller.depth()<minBlock)return reject(
                        "district side has no frame, cannot pave/grow, and cannot shrink legally: original "
                                +original+" current "+r+" side="+side);
                for(int p=0;p<length(r,side);p++){
                    int x=onX(r,side,p),z=onZ(r,side,p);
                    if(!owned(d,x,z)||!claimed[x-d.minX][z-d.minZ])return reject(
                            "inset would pave a chunk not owned by this district at "+x+","+z
                                    +" for original "+original+" current "+r);
                    streets[x-d.minX][z-d.minZ]=true;
                    closed[x-d.minX][z-d.minZ]=false;
                    claimed[x-d.minX][z-d.minZ]=false;
                }
                r=smaller;blocks.set(i,r);
            }
        }
        // Every accepted district must own all four road-ring corners as well
        // as its four straight faces. A side-only frame can pass the old exact
        // search yet fail PlanRegions.completeStreetFrame at the corners.
        // Acquire each corner inside this candidate, never after publication.
        for(int blockIndex=0;blockIndex<blocks.size();blockIndex++) {
            WorldLayout.Rect r=blocks.get(blockIndex);
            WorldLayout.Rect original=originalBlocks.get(blockIndex);
            int[] xs={r.minX-1,r.maxX+1,r.minX-1,r.maxX+1};
            int[] zs={r.minZ-1,r.minZ-1,r.maxZ+1,r.maxZ+1};
            for(int i=0;i<4;i++) {
                int x=xs[i],z=zs[i];
                if(road(d,streets,x,z,external))continue;
                if(!pavable(d,claimed,x,z,forbidden))return reject(
                        "district frame corner is occupied, reserved, or outside its domain at "
                                +x+","+z+" for original "+original+" current "+r);
                streets[x-d.minX][z-d.minZ]=true;
                closed[x-d.minX][z-d.minZ]=false;
            }
        }
        boolean[][] used=new boolean[width][depth];
        for(int blockIndex=0;blockIndex<blocks.size();blockIndex++) {
            WorldLayout.Rect r=blocks.get(blockIndex);
            WorldLayout.Rect original=originalBlocks.get(blockIndex);
            for(int x=r.minX;x<=r.maxX;x++)for(int z=r.minZ;z<=r.maxZ;z++){
                if(!owned(d,x,z))return reject(
                        "district rectangle leaves its exact super-cell ownership at "+x+","+z
                                +" for block "+original+" current "+r);
                int cx=x-d.minX,cz=z-d.minZ;
                if(used[cx][cz] || streets[cx][cz] ||
                   d.kind[cx][cz]==STREET || d.kind[cx][cz]==LANE)return reject(
                           "district rectangle overlaps another block or street at "+x+","+z
                                   +" for block "+original+" current "+r);
                used[cx][cz]=true;
            }
        }
        for(int blockIndex=0;blockIndex<blocks.size();blockIndex++) {
            WorldLayout.Rect r=blocks.get(blockIndex);
            WorldLayout.Rect original=originalBlocks.get(blockIndex);
            for(int side=0;side<4;side++)
                if(!fullFrame(d,streets,r,side,external))return reject(
                        "district still lacks a full side frame after reservation: original "
                                +original+" current "+r+" side="+side);
            if(!road(d,streets,r.minX-1,r.minZ-1,external)
                    || !road(d,streets,r.maxX+1,r.minZ-1,external)
                    || !road(d,streets,r.minX-1,r.maxZ+1,external)
                    || !road(d,streets,r.maxX+1,r.maxZ+1,external))return reject(
                            "district still lacks one of its four road-frame corners: original "
                                    +original+" current "+r);
        }

        // Recursive sibling results can donate a road-frame cell that another
        // child previously marked closed. Resolve ownership once the complete
        // set of blocks and streets is assembled: a cell with an accepted
        // block/road owner is not also a closed remainder. Only genuinely
        // unclaimed dry cells proceed to the outer-edge/shore test below.
        for(int x=0;x<width;x++)for(int z=0;z<depth;z++) {
            if(!closed[x][z])continue;
            int wx=d.minX+x,wz=d.minZ+z;
            if(streets[x][z] || used[x][z] || d.kind[x][z]==WorldLayout.BLOCK
                    || existingRoad(d,wx,wz,external))
                closed[x][z]=false;
        }
        // A raw 2x2 is rejected only when the real post-zoning Morphomos
        // plan would retain all four cells as roads. The policy is evaluated
        // against the candidate's actual block contexts and protection sets.
        // Inspect the COMPLETE proposed road network, including recursive
        // cuts and leaf frames. A window is new if it contains a road not
        // already owned by the world plan; input.street is still tentative.
        List<int[]> newDoubleWindows = new ArrayList<>();
        for(int cx=0;cx<width;cx++)for(int cz=0;cz<depth;cz++) {
            if(!streets[cx][cz])continue;
            int x=cx+d.minX,z=cz+d.minZ;
            if(existingRoad(d,x,z,external))continue;
            for(int ox=x-1;ox<=x;ox++)for(int oz=z-1;oz<=z;oz++){
                boolean allExisting=true,allNew=true;
                for(int xx=ox;xx<=ox+1;xx++)for(int zz=oz;zz<=oz+1;zz++){
                    if(!existingRoad(d,xx,zz,external))allExisting=false;
                    if(!road(d,streets,xx,zz,external))allNew=false;
                }
                if(allNew&&!allExisting)newDoubleWindows.add(new int[]{ox,oz});
            }
        }
        if(!newDoubleWindows.isEmpty()) {
            if(roadWindowPolicy==null)
                return reject("new street reservation would create a forbidden 2x2 street window at "
                        +newDoubleWindows.get(0)[0]+","+newDoubleWindows.get(0)[1]);
            String policyFailure=roadWindowPolicy.failure(d,blocks,streets,closed,newDoubleWindows);
            if(policyFailure!=null)return reject(policyFailure);
        }

        // A closed cell is not a shoreline decision until this candidate has
        // completed all block extensions, street faces and frame corners.
        // Any closed dry cell that those existing decisions could not claim
        // still rejects the candidate before it can be published.
        for (int x=0;x<width;x++) for (int z=0;z<depth;z++) {
            if(!closed[x][z])continue;
            int wx=d.minX+x,wz=d.minZ+z;
            boolean shoreOwned=PlannedShoreOwnership.shoreOwns(forbidden,wx,wz);
            boolean outerEdge=outer!=null && outer.at(wx,wz);
            boolean outerOwned=outerEdge
                    && WorldLayout.legitimateOuterForestRemainder(d,blocks,wx,wz);
            if(!shoreOwned && !outerOwned) {
                int kind=d.kind[x][z];
                return reject("exact carve leaves dry interior unowned closed chunk at "+wx+","+wz
                        +" [kind="+kind+", street="+streets[x][z]+", block="+used[x][z]
                        +", existingRoad="+existingRoad(d,wx,wz,external)
                        +", shore="+shoreOwned+", outerEdge="+outerEdge
                        +", outerEligible="+outerOwned+", domainOwned="+d.owned[x][z]+"]");
            }
        }
        return new LayoutSearch.Result(blocks,streets,closed);
    }

    static boolean closedCellsHaveLegitimateOwner(WorldLayout.Domain d, boolean[][] closed,
                                                    WorldLayout.Mask shore) {
        return closedCellsHaveLegitimateOwner(d, closed, shore, (x,z) -> false);
    }

    static boolean closedCellsHaveLegitimateOwner(WorldLayout.Domain d, boolean[][] closed,
                                                    WorldLayout.Mask shore, OuterRemainder outer) {
        return closedCellsHaveLegitimateOwner(d,closed,shore,outer,java.util.Collections.emptyList());
    }

    static boolean closedCellsHaveLegitimateOwner(WorldLayout.Domain d, boolean[][] closed,
                                                    WorldLayout.Mask shore, OuterRemainder outer,
                                                    List<WorldLayout.Rect> blocks) {
        for (int x = 0; x < closed.length; x++) for (int z = 0; z < closed[x].length; z++) {
            if (!closed[x][z]) continue;
            int wx=d.minX+x,wz=d.minZ+z;
            if(PlannedShoreOwnership.shoreOwns(shore,wx,wz))continue;
            if(outer==null || !outer.at(wx,wz)
                    || !WorldLayout.legitimateOuterForestRemainder(d,blocks,wx,wz))return false;
        }
        return true;
    }

    private static boolean inside(WorldLayout.Domain d,int x,int z){
        return x>=d.minX&&x<=d.maxX&&z>=d.minZ&&z<=d.maxZ;
    }
    /** A bounding-box cell is not necessarily owned by this irregular domain. */
    private static boolean owned(WorldLayout.Domain d,int x,int z){
        return inside(d,x,z) && d.owned[x-d.minX][z-d.minZ];
    }
    private static boolean existingRoad(WorldLayout.Domain d,int x,int z,ExternalRoad outside){
        if(owned(d,x,z)) {
            int kind=d.kind[x-d.minX][z-d.minZ];
            if(kind==STREET||kind==LANE)return true;
        }
        return outside!=null && outside.at(x,z);
    }
    private static boolean road(WorldLayout.Domain d,boolean[][] paved,int x,int z,ExternalRoad outside){
        // A cell in another domain may be reused only if it is already an
        // immutable road. It is never read from or written into this Domain's
        // rectangular backing arrays as though this domain owned it.
        if(!owned(d,x,z))return outside!=null&&outside.at(x,z);
        int k=d.kind[x-d.minX][z-d.minZ];
        return k==STREET||k==LANE||paved[x-d.minX][z-d.minZ];
    }
    private static boolean pavable(WorldLayout.Domain d,boolean[][] occupied,int x,int z,WorldLayout.Mask mask){
        if(!owned(d,x,z))return false;
        int cx=x-d.minX,cz=z-d.minZ,k=d.kind[cx][cz];
        return !occupied[cx][cz] && (k==ZONE||k==WorldLayout.UNCLAIMED) && (mask==null||!mask.at(x,z));
    }
    private static int length(WorldLayout.Rect r,int side){return (side&1)==0?r.width():r.depth();}
    private static int onX(WorldLayout.Rect r,int side,int p){return (side&1)==0?r.minX+p:side==1?r.maxX:r.minX;}
    private static int onZ(WorldLayout.Rect r,int side,int p){return (side&1)==1?r.minZ+p:side==0?r.minZ:r.maxZ;}
    private static boolean fullFrame(WorldLayout.Domain d,boolean[][] streets,WorldLayout.Rect r,int side,ExternalRoad outside){
        for(int p=0;p<length(r,side);p++)if(!road(d,streets,onX(r,side,p)+DX[side],onZ(r,side,p)+DZ[side],outside))return false;
        return true;
    }
    private static boolean canGrowToRoad(WorldLayout.Domain d,boolean[][] streets,boolean[][] occupied,
                                         WorldLayout.Rect r,int side,WorldLayout.Mask mask,ExternalRoad outside){
        for(int p=0;p<length(r,side);p++){
            int x=onX(r,side,p)+DX[side],z=onZ(r,side,p)+DZ[side];
            if(!pavable(d,occupied,x,z,mask)||!road(d,streets,x+DX[side],z+DZ[side],outside))return false;
        }
        return true;
    }
    private static WorldLayout.Rect expanded(WorldLayout.Rect r,int side){
        return switch(side){
            case 0->new WorldLayout.Rect(r.minX,r.minZ-1,r.maxX,r.maxZ);
            case 1->new WorldLayout.Rect(r.minX,r.minZ,r.maxX+1,r.maxZ);
            case 2->new WorldLayout.Rect(r.minX,r.minZ,r.maxX,r.maxZ+1);
            default->new WorldLayout.Rect(r.minX-1,r.minZ,r.maxX,r.maxZ);
        };
    }
    private static WorldLayout.Rect inset(WorldLayout.Rect r,int side){
        return switch(side){
            case 0->new WorldLayout.Rect(r.minX,r.minZ+1,r.maxX,r.maxZ);
            case 1->new WorldLayout.Rect(r.minX,r.minZ,r.maxX-1,r.maxZ);
            case 2->new WorldLayout.Rect(r.minX,r.minZ,r.maxX,r.maxZ-1);
            default->new WorldLayout.Rect(r.minX+1,r.minZ,r.maxX,r.maxZ);
        };
    }
}
