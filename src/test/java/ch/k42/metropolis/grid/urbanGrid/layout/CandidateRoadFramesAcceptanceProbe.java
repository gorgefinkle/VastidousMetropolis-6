package ch.k42.metropolis.grid.urbanGrid.layout;
import java.util.*;
/** Candidate must reserve its own roads before ownership can be committed. */
public final class CandidateRoadFramesAcceptanceProbe {
    private static int count;
    static void ok(boolean b,String msg){count++;if(!b)throw new AssertionError(msg);}
    private static final int[] dx={0,1,0,-1},dz={-1,0,1,0};
    static int cx(WorldLayout.Rect r,int s,int q){return (s%2==0?r.minX+q:s==1?r.maxX:r.minX);}
    static int cz(WorldLayout.Rect r,int s,int q){return (s%2==1?r.minZ+q:s==0?r.minZ:r.maxZ);}
    static class Case {
        WorldLayout.Domain d;WorldLayout.Rect rect;
        boolean[][] st,closed;
        final int size=7;
        Case(int ox,int oz,int missing,boolean abandoned){
            d=new WorldLayout.Domain(1,ox-4,oz-4,ox+12,oz+12,1);
            rect=new WorldLayout.Rect(ox,oz,ox+size-1,oz+size-1);
            int w=d.kind.length,h=d.kind[0].length;
            st=new boolean[w][h];closed=new boolean[w][h];
            for(int s=0;s<4;s++)for(int t=0;t<size;t++){
                int x=cx(rect,s,t)+dx[s],z=cz(rect,s,t)+dz[s];
                if(s==missing){
                    if(abandoned)closed[x-d.minX][z-d.minZ]=true;
                    else d.kind[x-d.minX][z-d.minZ]=(byte)WorldLayout.ZONE;
                }else st[x-d.minX][z-d.minZ]=true;
            }
        }
        LayoutSearch.Result plan(WorldLayout.Mask water){return CandidateRoadFrames.reserve(d,
            new LayoutSearch.Result(List.of(rect),st,closed),water,5,14,(x,z)->false);}
        int at(LayoutSearch.Result result,int x,int z){return result.street[x-d.minX][z-d.minZ]?WorldLayout.STREET:d.kindAt(x,z);}
    }
    public static void main(String[] args){
        for(int side=0;side<4;side++)for(int ox:new int[]{-72,13})for(int oz:new int[]{-94,22})for(boolean abandoned:new boolean[]{false,true}){
            String label=side+"/"+ox+","+oz+"/abandoned="+abandoned;
            Case c=new Case(ox,oz,side,abandoned);
            LayoutSearch.Result out=c.plan((x,z)->false);
            ok(out!=null,"dry outside must be made a street "+label);
            for(int s=0;s<4;s++)for(int t=0;t<c.size;t++){
                int x=cx(c.rect,s,t)+dx[s],z=cz(c.rect,s,t)+dz[s];
                ok(c.at(out,x,z)==WorldLayout.STREET,"full frame "+label+" at "+x+","+z);
            }
            ok(c.d.blocks.isEmpty(),"no publication before acceptance "+label);
            Case wet=new Case(ox,oz,side,false);
            int wx=cx(wet.rect,side,3)+dx[side],wz=cz(wet.rect,side,3)+dz[side];
            LayoutSearch.Result wetResult=wet.plan((x,z)->x==wx&&z==wz);
            ok(wetResult!=null && !wetResult.street[wx-wet.d.minX][wz-wet.d.minZ],"water not paved "+label);
            ok(wet.d.kindAt(wx,wz)==WorldLayout.ZONE,"wet cell preserved "+label);
        }
        // A dry frame cannot be published where the entire face is physically water
        // and its own dimensions cannot donate a row.
        Case impossible=new Case(11,-21,0,false);
        LayoutSearch.Result denied=CandidateRoadFrames.reserve(impossible.d,
            new LayoutSearch.Result(List.of(impossible.rect),impossible.st,impossible.closed),
            (x,z)->z==-22,7,14,(x,z)->false);
        ok(denied==null,"reject truly unwrappable geometry");
        // A recursive sibling can contribute an accepted street at a
        // coordinate another child marked closed. The complete candidate's
        // road owner must win; the same chunk cannot also be rejected as an
        // unowned dry remainder.
        WorldLayout.Domain overlap=new WorldLayout.Domain(3,-8,-8,24,24,1);
        WorldLayout.Rect overlapBlock=new WorldLayout.Rect(0,0,6,6);
        boolean[][] overlapStreet=new boolean[33][33];
        boolean[][] overlapClosed=new boolean[33][33];
        for(int x=-1;x<=7;x++) {
            overlapStreet[x-overlap.minX][-1-overlap.minZ]=true;
            overlapStreet[x-overlap.minX][7-overlap.minZ]=true;
        }
        for(int z=0;z<7;z++) {
            overlapStreet[-1-overlap.minX][z-overlap.minZ]=true;
            overlapStreet[7-overlap.minX][z-overlap.minZ]=true;
        }
        int sharedRoadX=-1-overlap.minX, sharedRoadZ=3-overlap.minZ;
        overlapClosed[sharedRoadX][sharedRoadZ]=true;
        int fixedBlockX=20-overlap.minX, fixedBlockZ=20-overlap.minZ;
        overlap.kind[fixedBlockX][fixedBlockZ]=(byte)WorldLayout.BLOCK;
        overlapClosed[fixedBlockX][fixedBlockZ]=true;
        LayoutSearch.Result overlapResult=CandidateRoadFrames.reserve(overlap,
                new LayoutSearch.Result(List.of(overlapBlock),overlapStreet,overlapClosed),
                (x,z)->false,7,14,(x,z)->false,(x,z)->false,null);
        ok(overlapResult!=null,"closed bits overlapping accepted road/fixed-block owners are reconciled");
        ok(overlapResult.street[sharedRoadX][sharedRoadZ],"the accepted road remains owned");
        ok(!overlapResult.closed[sharedRoadX][sharedRoadZ],"the same owned road is not retained as closed");
        ok(!overlapResult.closed[fixedBlockX][fixedBlockZ],"a pre-reserved fixed/landmark block clears the closed bit too");

        // Closed dry cells are not acceptable merely because every
        // district frame is complete. Only a true exact-domain exterior
        // remainder can be handed to woodland.
        WorldLayout.Domain ownership=new WorldLayout.Domain(4,0,0,15,15,1);
        WorldLayout.Rect ownershipBlock=new WorldLayout.Rect(4,4,10,10);
        boolean[][] ownershipStreet=new boolean[16][16];
        boolean[][] ownershipClosed=new boolean[16][16];
        for(int x=3;x<=11;x++) {
            ownershipStreet[x][3]=true;
            ownershipStreet[x][11]=true;
        }
        for(int z=4;z<=10;z++) {
            ownershipStreet[3][z]=true;
            ownershipStreet[11][z]=true;
        }
        ownershipStreet[3][3]=ownershipStreet[11][3]=true;
        ownershipStreet[3][11]=ownershipStreet[11][11]=true;
        ownershipClosed[12][12]=true;
        LayoutSearch.Result innerDry=CandidateRoadFrames.reserve(ownership,
                new LayoutSearch.Result(List.of(ownershipBlock),ownershipStreet,ownershipClosed),
                (x,z)->false,7,14,(x,z)->false,
                (x,z)->WorldLayout.dryOuterRemainderAt(ownership,x,z),null);
        ok(innerDry==null,"an interior dry cell is rejected even when the district frame is complete");

        ownershipClosed[12][12]=false;
        ownershipClosed[0][8]=true;
        LayoutSearch.Result outerDry=CandidateRoadFrames.reserve(ownership,
                new LayoutSearch.Result(List.of(ownershipBlock),ownershipStreet,ownershipClosed),
                (x,z)->false,7,14,(x,z)->false,
                (x,z)->WorldLayout.dryOuterRemainderAt(ownership,x,z),null);
        ok(outerDry!=null && outerDry.closed[0][8],
                "a true domain-edge dry remainder may be retained for woodland");

        // An apparent outer-edge remainder is still not wilderness when it
        // carries a planned frontage obligation or touches an existing block.
        ownership.urbanBoundaryRoads.add(((long)0<<32) ^ (8 & 0xffffffffL));
        LayoutSearch.Result reservedOuter=CandidateRoadFrames.reserve(ownership,
                new LayoutSearch.Result(List.of(ownershipBlock),ownershipStreet,ownershipClosed),
                (x,z)->false,7,14,(x,z)->false,
                (x,z)->WorldLayout.dryOuterRemainderAt(ownership,x,z),null);
        ok(reservedOuter==null,"an outer cell with a mandatory urban-road marker is rejected");
        ownership.urbanBoundaryRoads.clear();

        ownership.kind[1][8]=(byte)WorldLayout.BLOCK;
        LayoutSearch.Result blockAdjacentOuter=CandidateRoadFrames.reserve(ownership,
                new LayoutSearch.Result(List.of(ownershipBlock),ownershipStreet,ownershipClosed),
                (x,z)->false,7,14,(x,z)->false,
                (x,z)->WorldLayout.dryOuterRemainderAt(ownership,x,z),null);
        ok(blockAdjacentOuter==null,"an outer remnant beside a developed block is not wilderness");
        ownership.kind[1][8]=(byte)WorldLayout.UNCLAIMED;

        System.out.println("CandidateRoadFramesAcceptanceProbe PASS checks="+count);
    }
}
