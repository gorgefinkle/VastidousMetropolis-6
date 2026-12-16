package ch.k42.metropolis.grid.urbanGrid.layout;

import java.util.concurrent.atomic.AtomicInteger;
/**
 * R11.1 reference-correct acceptance timing.
 *
 * The historical version of this probe expected the recursive exact tiler to
 * donate a street row after the acceptance callback rejected an unwrapped
 * rectangle. R30ea does not do that: the candidate is rejected atomically,
 * and frame reservation is evaluated on a complete candidate by the planner.
 * Both outcomes below were checked against R30ea's actual LayoutSearch class.
 */
public final class LayoutSearchFrameAcceptanceProbe {
    static int checks;
    static void ok(boolean b,String m){checks++;if(!b)throw new AssertionError(m);}
    public static void main(String[] args) {
        ok(WorldLayout.mayCommitGreedyRectangle(0),
                "a greedy rectangle that strands no free cells may be committed");
        ok(!WorldLayout.mayCommitGreedyRectangle(1),
                "a greedy rectangle may not strand even one dry free cell");
        ok(!WorldLayout.mayCommitGreedyRectangle(542),
                "large least-bad strips are never committed by the initial peel");

        LayoutSearch.RequiredCells first=new LayoutSearch.RequiredCells();
        first.addLocal(3,7);
        first.addLocal(-4,12);
        first.addRejectedWindowLocal(9,-2);
        first.addRejectedBlockLocal(2,4,5,8);
        first.addRejectedBlockLocal(-6,3,0,10);
        LayoutSearch.RequiredCells same=new LayoutSearch.RequiredCells();
        same.addRejectedBlockLocal(-6,3,0,10);
        same.addRejectedWindowLocal(9,-2);
        same.addLocal(-4,12);
        same.addRejectedBlockLocal(2,4,5,8);
        same.addLocal(3,7);
        LayoutSearch.RequiredCells different=new LayoutSearch.RequiredCells();
        different.addLocal(3,7);
        different.addLocal(-4,13);
        different.addRejectedWindowLocal(9,-2);
        different.addRejectedBlockLocal(2,4,5,9);
        different.addRejectedBlockLocal(-6,3,0,10);
        ok(first.fingerprint()==same.fingerprint(),
                "dry, road-window and rejected-block fingerprints are independent of insertion order");
        ok(first.fingerprint()!=different.fingerprint(),
                "different recursive ownership requirements produce a distinct memo identity");
        ok(first.isRejectedBlock(new WorldLayout.Rect(102,204,105,208),100,200),
                "a previously rejected rectangle is recognized in world coordinates");
        ok(!first.isRejectedBlock(new WorldLayout.Rect(102,204,105,209),100,200),
                "the rejected-rectangle constraint does not ban differently subdivided geometry");
        LayoutSearch.RequiredCells parsedFailure=new LayoutSearch.RequiredCells();
        ok(LayoutSearch.rememberRejectedBlock(parsedFailure,
                        "district side has no frame, cannot pave/grow, and cannot shrink legally: original [110..116,220..226] current [111..116,220..226] side=2",
                        100,200),
                "frame-side rejection is converted into a recursive no-good rectangle");
        ok(parsedFailure.isRejectedBlock(new WorldLayout.Rect(110,220,116,226),100,200),
                "the no-good records the original rectangle before a failed inset");
        ok(!parsedFailure.isRejectedBlock(new WorldLayout.Rect(111,220,116,226),100,200),
                "the transformed working rectangle is not mistaken for the original cut");
        ok(LayoutSearch.rememberRejectedBlock(parsedFailure,
                        "district rectangle overlaps another block or street at 130,244 for block [130..136,240..246]",
                        100,200),
                "early road-overlap rejection is converted into a rectangle no-good");
        ok(parsedFailure.isRejectedBlock(new WorldLayout.Rect(130,240,136,246),100,200),
                "early overlap no-good uses correct world coordinates");

        LayoutSearch.RequiredCells translated=new LayoutSearch.RequiredCells();
        translated.addLocal(9,9);
        translated.addRejectedWindowLocal(10,10);
        translated.addRejectedBlockLocal(8,8,9,9);
        boolean[][] child=new boolean[4][4];
        for(boolean[] row:child)java.util.Arrays.fill(row,true);
        LayoutSearch.RequiredCells childRules=translated.forComponent(child,8,8,100,200);
        ok(childRules.dryCellCount()==1,
                "a domain-local required cell is translated into a cropped child mask");
        ok(childRules.roadWindowCount()==1,
                "a rejected road window is translated into the child mask");
        ok(childRules.rejectedBlockCount()==1,
                "a whole rejected rectangle is propagated to its owning child");
        LayoutSearch.RequiredCells wrongOrigin=translated.forComponent(child,0,0,100,200);
        ok(wrongOrigin.isEmpty(),
                "constraints outside a cropped child are not misapplied to it");

        boolean[][] onlyRectangle=new boolean[6][6];
        for(boolean[] row:onlyRectangle)java.util.Arrays.fill(row,true);
        LayoutSearch.RequiredCells rejectedWhole=new LayoutSearch.RequiredCells();
        rejectedWhole.addRejectedBlockLocal(0,0,5,5);
        LayoutSearch.Result notRepeated=LayoutSearch.solve(
                onlyRectangle,100,200,4,9,98171L,3,
                candidate->{
                    for(boolean[] row: candidate.closed)
                        for(boolean closedCell:row)if(closedCell)return null;
                    return candidate;
                },(x,z)->true,0,rejectedWhole);
        ok(notRepeated==null || !rejectedWhole.containsRejectedBlock(notRepeated,100,200),
                "the rectangular fast path cannot republish an exact rejected block");

        for(int x0:new int[]{-91,7})for(int z0:new int[]{-43,21}) {
            boolean[][] free=new boolean[6][6];for(boolean[] row:free)java.util.Arrays.fill(row,true);
            int wetZ=z0+6;
            AtomicInteger tries=new AtomicInteger();
            LayoutSearch.Result rejected=LayoutSearch.solve(free,x0,z0,4,9,98171L,4,
                candidate->{
                    tries.incrementAndGet();
                    for(WorldLayout.Rect r:candidate.blocks)if(r.maxZ+1>=wetZ)return null;
                    return candidate;
                },(x,z)->z!=wetZ);
            ok(rejected==null || rejected.blocks.stream().noneMatch(r ->
                            r.minX==x0 && r.minZ==z0 && r.maxX==x0+5 && r.maxZ==z0+5),
                    "the rejected whole-domain frame must not be republished "+x0+","+z0);
            if(rejected!=null) for(WorldLayout.Rect r:rejected.blocks)
                ok(r.maxZ+1<wetZ,
                        "an alternative carve must still satisfy the complete-candidate acceptance rule");
            ok(tries.get()>=1,"the full rectangle was tested for acceptance");
            for(boolean[] row:free)for(boolean cell:row)ok(cell,"failed candidate did not mutate free source");

            LayoutSearch.Result accepted=LayoutSearch.solve(free,x0,z0,4,9,98171L,4,
                candidate->candidate,(x,z)->true);
            ok(accepted!=null,"valid complete candidate is accepted");
            ok(accepted.blocks.size()==1,"accepted candidate retains its one rectangle");
            WorldLayout.Rect b=accepted.blocks.get(0);
            ok(b.minX==x0&&b.minZ==z0&&b.maxX==x0+5&&b.maxZ==z0+5,
                    "exact fit is not shortened for an unneeded road donation");
            for(int x=0;x<6;x++)for(int z=0;z<6;z++)
                ok(!accepted.street[x][z],"no unplanned internal street "+x+","+z);

            boolean[][] small=new boolean[4][4];for(boolean[] row:small)java.util.Arrays.fill(row,true);
            LayoutSearch.Result no=LayoutSearch.solve(small,x0,z0,4,9,98171L,3,
                cand->{
                    for(WorldLayout.Rect r:cand.blocks)if(r.maxZ==z0+3)return null;
                    return cand;
                },(x,z)->z!=z0+4);
            ok(no==null || no.blocks.stream().noneMatch(r -> r.maxZ==z0+3),
                    "the rejected minimum-size rectangle is not republished");
            if(no!=null) for(WorldLayout.Rect r:no.blocks)
                ok(r.maxZ!=z0+3,
                        "an alternative minimum-piece candidate cannot bypass its acceptance filter");
        }
        System.out.println("LayoutSearchFrameAcceptanceProbe PASS checks="+checks);
    }
}
