package ch.k42.metropolis.grid.urbanGrid.signs;
import ch.k42.metropolis.grid.urbanGrid.enums.RoadType;
import ch.k42.metropolis.grid.urbanGrid.highway.HighwayNetwork;
public final class HighwayOverheadSignPolicyProbe {
 private HighwayOverheadSignPolicyProbe(){}
 public static void main(String[] args){
  boolean[][] c=new boolean[9][9];int x=4,z=4;c[3][4]=c[5][4]=true;c[4][5]=true;
  HighwayNetwork.Mask m=(a,b)->a<0||b<0||a>=9||b>=9?false:c[b][a];
  require(HighwayOverheadSignPolicy.isCandidate(RoadType.HIGHWAY_T_N,true,HighwayNetwork.Shape.STRAIGHT),"road joins highway");
  require(HighwayOverheadSignPolicy.axis(m,x,z,RoadType.HIGHWAY_T_E,HighwayNetwork.Shape.STRAIGHT)==HighwayOverheadSignPolicy.Axis.NORTH_SOUTH,"east road joins a north-south highway");
  require(HighwayOverheadSignPolicy.incomingTrafficDirection(RoadType.HIGHWAY_T_E,HighwayOverheadSignPolicy.Axis.NORTH_SOUTH)==HighwaySignpostLayout.NORTH,"east-side T is the northbound incoming lane");
  require(HighwayOverheadSignPolicy.facingDirection(HighwaySignpostLayout.NORTH)==HighwaySignpostLayout.SOUTH,"northbound lane sign faces incoming traffic");
  require(HighwaySignpostLayout.map(HighwaySignpostLayout.NORTH,4).z()==13,"northbound gantry sits inside its lane chunk near the incoming edge");
  require(HighwayOverheadSignPolicy.incomingTrafficDirection(RoadType.HIGHWAY_T_W,HighwayOverheadSignPolicy.Axis.NORTH_SOUTH)==HighwaySignpostLayout.SOUTH,"west-side T is the southbound incoming lane");
  require(HighwayOverheadSignPolicy.facingDirection(HighwaySignpostLayout.SOUTH)==HighwaySignpostLayout.NORTH,"southbound lane sign faces incoming traffic");
  require(HighwaySignpostLayout.map(HighwaySignpostLayout.SOUTH,4).z()==2,"southbound gantry sits inside its lane chunk near the incoming edge");
  require(HighwayOverheadSignPolicy.incomingTrafficDirection(RoadType.HIGHWAY_T_N,HighwayOverheadSignPolicy.Axis.EAST_WEST)==HighwaySignpostLayout.WEST,"north-side T is the westbound incoming lane");
  require(HighwayOverheadSignPolicy.facingDirection(HighwaySignpostLayout.WEST)==HighwaySignpostLayout.EAST,"westbound lane sign faces incoming traffic");
  require(HighwayOverheadSignPolicy.incomingTrafficDirection(RoadType.HIGHWAY_T_S,HighwayOverheadSignPolicy.Axis.EAST_WEST)==HighwaySignpostLayout.EAST,"south-side T is the eastbound incoming lane");
  require(HighwayOverheadSignPolicy.facingDirection(HighwaySignpostLayout.EAST)==HighwaySignpostLayout.WEST,"eastbound lane sign faces incoming traffic");
  require(!HighwayOverheadSignPolicy.isCandidate(RoadType.HIGHWAY_C_NE,false,HighwayNetwork.Shape.T),"do not place an extra gantry in the T's C core");
  require(HighwayOverheadSignPolicy.isCandidate(RoadType.HIGHWAY_C_NE,false,HighwayNetwork.Shape.X),"retain four-way crossing sign support");
  require(!HighwayOverheadSignPolicy.isCandidate(RoadType.HIGHWAY_TURN_NE,false,HighwayNetwork.Shape.BEND),"ordinary bend excluded");
  require(HighwayOverheadSignPolicy.isCandidate(RoadType.HIGHWAY_T_E,false,HighwayNetwork.Shape.STRAIGHT),"incoming lane T owns the highway sign");
  require(!HighwayOverheadSignPolicy.isCandidate(RoadType.HIGHWAY_TIN_N,false,HighwayNetwork.Shape.T),"parallel TIN lane does not get a duplicate T gantry");
  require(HighwayOverheadSignPolicy.isCandidate(RoadType.HIGHWAY_TIN_N,true,HighwayNetwork.Shape.BEND),"road joins outer highway bend");
  require(HighwayOverheadSignPolicy.isCandidate(RoadType.HIGHWAY_TINM_E,true,HighwayNetwork.Shape.BEND),"mirrored outer highway bend road join");
  require(HighwayOverheadSignPolicy.isCandidate(RoadType.HIGHWAY_C_NE,false,HighwayNetwork.Shape.X),"highway cross junction");
  System.out.println("PASS HighwayOverheadSignPolicy: T-lane flow, single-chunk footprint and incoming-traffic facing.");
 }
 private static void require(boolean ok,String m){if(!ok)throw new IllegalStateException(m);}
}
