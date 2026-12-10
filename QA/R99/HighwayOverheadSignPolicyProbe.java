package ch.k42.metropolis.grid.urbanGrid.signs;
import ch.k42.metropolis.grid.urbanGrid.enums.RoadType;
import ch.k42.metropolis.grid.urbanGrid.highway.HighwayNetwork;
public final class HighwayOverheadSignPolicyProbe {
 private HighwayOverheadSignPolicyProbe(){}
 public static void main(String[] args){
  boolean[][] c=new boolean[9][9];int x=4,z=4;c[3][4]=c[5][4]=true;c[4][5]=true;
  HighwayNetwork.Mask m=(a,b)->a<0||b<0||a>=9||b>=9?false:c[b][a];
  require(HighwayOverheadSignPolicy.isCandidate(RoadType.HIGHWAY_T_N,true,HighwayNetwork.Shape.STRAIGHT),"road joins highway");
  require(HighwayOverheadSignPolicy.axis(m,x,z,RoadType.HIGHWAY_T_E,HighwayNetwork.Shape.STRAIGHT)==HighwayOverheadSignPolicy.Axis.NORTH_SOUTH,"axis from turnoff");
  require(HighwayOverheadSignPolicy.supportEntryDirection(RoadType.HIGHWAY_T_E,HighwayOverheadSignPolicy.Axis.NORTH_SOUTH,HighwayNetwork.Shape.T)==HighwaySignpostLayout.WEST,"east turn-off anchors at east shoulder");
  require(HighwayOverheadSignPolicy.facingDirection(HighwaySignpostLayout.WEST)==HighwaySignpostLayout.EAST,"east turn-off sign faces east");
  require(HighwaySignpostLayout.map(HighwaySignpostLayout.WEST,4).x()==13,"east-facing support is three blocks in from east chunk edge");
  require(HighwayOverheadSignPolicy.supportEntryDirection(RoadType.HIGHWAY_T_W,HighwayOverheadSignPolicy.Axis.NORTH_SOUTH,HighwayNetwork.Shape.T)==HighwaySignpostLayout.EAST,"west turn-off anchors at west shoulder");
  require(HighwayOverheadSignPolicy.facingDirection(HighwaySignpostLayout.EAST)==HighwaySignpostLayout.WEST,"west turn-off sign faces west");
  require(HighwaySignpostLayout.map(HighwaySignpostLayout.EAST,4).x()==2,"west-facing support is two blocks in from west chunk edge");
  require(HighwayOverheadSignPolicy.supportEntryDirection(RoadType.HIGHWAY_T_N,HighwayOverheadSignPolicy.Axis.EAST_WEST,HighwayNetwork.Shape.T)==HighwaySignpostLayout.SOUTH,"north turn-off anchors at north shoulder");
  require(HighwayOverheadSignPolicy.facingDirection(HighwaySignpostLayout.SOUTH)==HighwaySignpostLayout.NORTH,"north turn-off sign faces north");
  require(HighwayOverheadSignPolicy.supportEntryDirection(RoadType.HIGHWAY_T_S,HighwayOverheadSignPolicy.Axis.EAST_WEST,HighwayNetwork.Shape.T)==HighwaySignpostLayout.NORTH,"south turn-off anchors at south shoulder");
  require(HighwayOverheadSignPolicy.facingDirection(HighwaySignpostLayout.NORTH)==HighwaySignpostLayout.SOUTH,"south turn-off sign faces south");
  require(HighwayOverheadSignPolicy.canonicalStreetLane(m,x,z,HighwayOverheadSignPolicy.Axis.NORTH_SOUTH),"one gantry on west lane");
  require(HighwayOverheadSignPolicy.poleSide(m,x,z,HighwayOverheadSignPolicy.Axis.NORTH_SOUTH)==-1,"outside shoulder");
  require(!HighwayOverheadSignPolicy.isCandidate(RoadType.HIGHWAY_TURN_NE,false,HighwayNetwork.Shape.BEND),"ordinary bend excluded");
  require(HighwayOverheadSignPolicy.isCandidate(RoadType.HIGHWAY_TIN_N,false,HighwayNetwork.Shape.T),"highway T junction");
  require(HighwayOverheadSignPolicy.isCandidate(RoadType.HIGHWAY_TIN_N,true,HighwayNetwork.Shape.BEND),"road joins outer highway bend");
  require(HighwayOverheadSignPolicy.isCandidate(RoadType.HIGHWAY_TINM_E,true,HighwayNetwork.Shape.BEND),"mirrored outer highway bend road join");
  require(HighwayOverheadSignPolicy.isCandidate(RoadType.HIGHWAY_C_NE,false,HighwayNetwork.Shape.X),"highway cross junction");
  System.out.println("PASS HighwayOverheadSignPolicy: junction selection, axis, shoulder and sign-facing transforms.");
 }
 private static void require(boolean ok,String m){if(!ok)throw new IllegalStateException(m);}
}
