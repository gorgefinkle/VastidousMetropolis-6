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
  return name.startsWith("HIGHWAY_T_")
   || name.startsWith("HIGHWAY_TIN_")
   || name.startsWith("HIGHWAY_TINM_")
   || (streetJoins&&name.startsWith("HIGHWAY_C_"));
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
 /**
  * Assigns one cardinal approach to a support assembly. C quadrants map to
  * their outside arm; T/TIN pieces map to their authored turn-off direction.
  * This keeps each incoming quadrant independently placeable.
  */
 static int incomingDirection(RoadType piece, Axis axis, HighwayNetwork.Shape shape) {
  if (piece == null) return axis == Axis.NORTH_SOUTH ? 0 : 1;
  String name = piece.name();
  if (name.startsWith("HIGHWAY_C_")) {
   return switch (name.substring(name.length() - 2)) {
    case "NW" -> 0;
    case "NE" -> 1;
    case "SE" -> 2;
    case "SW" -> 3;
    default -> axis == Axis.NORTH_SOUTH ? 0 : 1;
   };
  }
  if (name.startsWith("HIGHWAY_T_") || name.startsWith("HIGHWAY_TIN_")
      || name.startsWith("HIGHWAY_TINM_") || name.startsWith("HIGHWAY_SIDE_")) {
   return switch (name.charAt(name.length() - 1)) {
    case 'N' -> 0; case 'E' -> 1; case 'S' -> 2; case 'W' -> 3;
    default -> axis == Axis.NORTH_SOUTH ? 0 : 1;
   };
  }
  if (name.startsWith("HIGHWAY_TURN_") || name.startsWith("HIGHWAY_TURNOUT_")) {
   String suffix = name.substring(name.lastIndexOf('_') + 1);
   return switch (suffix) {
    case "NE" -> 0; case "SE" -> 1; case "SW" -> 2; case "NW" -> 3;
    default -> axis == Axis.NORTH_SOUTH ? 0 : 1;
   };
  }
  return axis == Axis.NORTH_SOUTH ? 0 : 1;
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
