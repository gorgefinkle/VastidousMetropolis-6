package ch.k42.metropolis.grid.urbanGrid.river;

import ch.k42.metropolis.grid.urbanGrid.highway.HighwayNetwork;

import java.util.ArrayList;
import java.util.List;

/** Geometry regression for the hard route-wide district berth requirement. */
public final class CreekRouteDistrictFitPolicyProbe {
    private CreekRouteDistrictFitPolicyProbe() {}

    public static void main(String[] args) {
        RiverConfig.setRiverEnabled(true);
        RiverConfig.setRiverStraight(false);
        BoundedRiverSegment xBound=new BoundedRiverSegment(91L,false,
                8.0,8.0,160.0,8.0,16.0,16.0);
        int required=5;

        require(xBound.getAlongHiChunk()==9,
                "an exact positive chunk-boundary endpoint must exclude the empty next chunk");
        require(Double.isFinite(xBound.spineAcross(9))
                        && Double.isNaN(xBound.spineAcross(10)),
                "positive endpoint chunk sampling must match the half-open route span");
        BoundedRiverSegment negativeBoundary=new BoundedRiverSegment(93L,false,
                -200.0,8.0,-160.0,8.0,16.0,16.0);
        require(negativeBoundary.getAlongHiChunk()==-11,
                "an exact negative chunk-boundary endpoint must retain the preceding intersected chunk");
        require(Double.isFinite(negativeBoundary.spineAcross(-11))
                        && Double.isNaN(negativeBoundary.spineAcross(-10)),
                "negative endpoint chunk sampling must match the half-open route span");

        int noRoad=CreekRouteDistrictFitPolicy.minimumParallelClearance(xBound,List.of(),required);
        require(noRoad==required+1,
                "route with no nearby parallel highway must report the clear-space cap");

        List<HighwayNetwork.Rect> oneGap=new ArrayList<>();
        addParallelLanes(oneGap,xBound,1);
        int one=CreekRouteDistrictFitPolicy.minimumParallelClearance(xBound,oneGap,required);
        require(one==1,
                "one fully clear chunk beside the creek must be measured exactly");
        require(!CreekSitePlacementPolicy.hasParallelDistrictClearance(one,required),
                "one chunk must not be accepted for a complete district plus frontage road");

        List<HighwayNetwork.Rect> fiveGaps=new ArrayList<>();
        addParallelLanes(fiveGaps,xBound,required);
        int five=CreekRouteDistrictFitPolicy.minimumParallelClearance(xBound,fiveGaps,required);
        require(five==required,
                "five full clear chunks must satisfy the district berth");

        List<HighwayNetwork.Rect> perpendicular=new ArrayList<>();
        int along=(xBound.getAlongLoChunk()+xBound.getAlongHiChunk())/2;
        perpendicular.add(new HighwayNetwork.Rect(along,
                xBound.getAlongLoChunk()-4,along,xBound.getAlongHiChunk()+4));
        int crossingOnly=CreekRouteDistrictFitPolicy.minimumParallelClearance(
                xBound,perpendicular,required);
        require(crossingOnly==required+1,
                "a perpendicular crossing must not be mistaken for a parallel frontage obstruction");

        int[] districtLineClearance={-1};
        CreekRouteDistrictFitPolicy.AdditionalRoadAxis districtStreet=(x,z)->{
            double outer=Math.max(0.0,xBound.getEnvelopeHalfWidth()-1.0);
            for(int at=xBound.getAlongLoChunk();at<=xBound.getAlongHiChunk();at++) {
                int roadZ=(int)Math.floor(xBound.spineAcross(at)+outer+1.5);
                if(x==at&&z==roadZ) return BoundedHighwayAxis.EAST_WEST;
            }
            return 0;
        };
        int boundaryStreet=CreekRouteDistrictFitPolicy.minimumParallelClearance(
                xBound,List.of(),required,districtStreet);
        require(boundaryStreet==1,
                "a planned district-boundary street must count as a parallel obstruction");

        BoundedRiverSegment zBound=new BoundedRiverSegment(92L,true,
                8.0,8.0,8.0,160.0,16.0,16.0);
        List<HighwayNetwork.Rect> zOneGap=new ArrayList<>();
        addParallelLanes(zOneGap,zBound,1);
        require(CreekRouteDistrictFitPolicy.minimumParallelClearance(
                        zBound,zOneGap,required)==1,
                "north-south creek must classify its same-axis route obstruction correctly");

        System.out.println("CreekRouteDistrictFitPolicyProbe: PASS");
    }

    private static void addParallelLanes(List<HighwayNetwork.Rect> out,
                                         BoundedRiverSegment river,int gap) {
        double outer=Math.max(0.0,river.getEnvelopeHalfWidth()-1.0);
        int side=1;
        for(int along=river.getAlongLoChunk();along<=river.getAlongHiChunk();along++) {
            double spine=river.spineAcross(along);
            int across=(int)Math.floor(spine+side*(outer+gap+0.5));
            int x=river.isZBound()?across:along;
            int z=river.isZBound()?along:across;
            // A one-cell rectangle has both axis bits. The test is about
            // geometric route clearance rather than highway-piece topology.
            out.add(new HighwayNetwork.Rect(x,z,x,z));
        }
    }

    private static void require(boolean value,String message) {
        if(!value) throw new AssertionError(message);
    }
}
