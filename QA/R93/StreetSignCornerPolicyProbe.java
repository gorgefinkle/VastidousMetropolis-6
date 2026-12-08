package ch.k42.metropolis.grid.urbanGrid.signs;

import ch.k42.metropolis.grid.urbanGrid.enums.PieceOpenness;
import ch.k42.metropolis.grid.urbanGrid.enums.RoadType;
import java.util.List;

public final class StreetSignCornerPolicyProbe {
    private StreetSignCornerPolicyProbe() { }
    public static void main(String[] args) {
        check(RoadType.STREET_T_N, 1, 0);
        check(RoadType.STREET_T_E, 2, 1);
        check(RoadType.STREET_T_S, 3, 2);
        check(RoadType.STREET_T_W, 0, 3);
        List<Integer> x = StreetSignCornerPolicy.cornersFor(RoadType.STREET_X);
        require(x.equals(List.of(1, 3)), "X must use NE and SW opposite corners");
        require(Math.abs(x.get(0) - x.get(1)) == 2, "X posts must not be neighboring");
        require(StreetSignCornerPolicy.cornersFor(RoadType.STREET_I_NS).isEmpty(), "NS straight must have no post");
        require(StreetSignCornerPolicy.cornersFor(RoadType.STREET_I_EW).isEmpty(), "EW straight must have no post");
        require(StreetSignCornerPolicy.cornersFor(RoadType.STREET_C_NE).equals(List.of(1)), "corner must retain one post");
        require(StreetSignCornerPolicy.cornersFor(RoadType.STREET_D_N).equals(List.of(0)), "dead end must retain one post");
        require(StreetSignCornerPolicy.cornersFor(RoadType.HIGHWAY_C_NE).equals(List.of(1, 3)),
                "highway X must use the same opposite-corner policy");
        System.out.println("PASS R93 T/X corner policy across all four T orientations.");
    }
    private static void check(RoadType t,int expectedLeft,int expectedRight) {
        List<Integer> selected=StreetSignCornerPolicy.cornersFor(t);
        require(selected.equals(List.of(expectedLeft)),t+" must produce one left post, got "+selected);
        require(!selected.contains(expectedRight),t+" must leave the right STOP corner free");
        require(Integer.bitCount(PieceOpenness.sides(t))==3,t+" must be a three-way T");
    }
    private static void require(boolean ok,String message) {
        if(!ok)throw new IllegalStateException("FAIL R93: "+message);
    }
}
