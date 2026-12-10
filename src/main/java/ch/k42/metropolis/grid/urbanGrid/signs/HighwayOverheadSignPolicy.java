package ch.k42.metropolis.grid.urbanGrid.signs;
import ch.k42.metropolis.grid.urbanGrid.enums.RoadType;
import ch.k42.metropolis.grid.urbanGrid.highway.HighwayNetwork;
/** Pure junction ownership and orientation rules for overhead highway signs. */
final class HighwayOverheadSignPolicy {
 enum Axis { NORTH_SOUTH, EAST_WEST }
 private HighwayOverheadSignPolicy() {}
 static boolean isCandidate(RoadType piece, boolean streetJoins, HighwayNetwork.Shape shape) {
  if(shape==HighwayNetwork.Shape.T||shape==HighwayNetwork.Shape.X)return true;
  if(piece==null)return false;
  String name=piece.name();
  return name.startsWith("HIGHWAY_T_")||(streetJoins&&name.startsWith("HIGHWAY_C_"));
 }
 static Axis axis(HighwayNetwork.Mask mask,int x,int z,RoadType piece,HighwayNetwork.Shape shape) {
  boolean n=mask.at(x,z-1),e=mask.at(x+1,z),s=mask.at(x,z+1),w=mask.at(x-1,z);
  if(n&&s&&!(e&&w))return Axis.NORTH_SOUTH;
  if(e&&w&&!(n&&s))return Axis.EAST_WEST;
  if(shape==HighwayNetwork.Shape.X)return Axis.NORTH_SOUTH;
  if(piece!=null){String name=piece.name();char side=name.charAt(name.length()-1);
   if(name.startsWith("HIGHWAY_T_")||name.startsWith("HIGHWAY_TIN_")||name.startsWith("HIGHWAY_TINM_"))
    return side=='N'||side=='S'?Axis.EAST_WEST:Axis.NORTH_SOUTH;
  }
  return n||s?Axis.NORTH_SOUTH:Axis.EAST_WEST;
 }
 static boolean canonicalT(HighwayNetwork.Mask mask,int x,int z) {
  for(int dz=-1;dz<=1;dz++)for(int dx=-1;dx<=1;dx++){
   if(Math.abs(dx)+Math.abs(dz)!=1)continue;
   if(HighwayNetwork.shapeAt(mask,x+dx,z+dz)==HighwayNetwork.Shape.T
      &&(x+dx<x||(x+dx==x&&z+dz<z)))return false;
  } return true;
 }
 static boolean canonicalStreetLane(HighwayNetwork.Mask mask,int x,int z,Axis axis) {
  return axis==Axis.NORTH_SOUTH?(mask.at(x+1,z)||!mask.at(x-1,z)):(mask.at(x,z+1)||!mask.at(x,z-1));
 }
 static int poleSide(HighwayNetwork.Mask mask,int x,int z,Axis axis) {
  return axis==Axis.NORTH_SOUTH?(mask.at(x+1,z)?-1:1):(mask.at(x,z+1)?-1:1);
 }
}
