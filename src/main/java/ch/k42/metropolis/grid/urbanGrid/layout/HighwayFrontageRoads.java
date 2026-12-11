package ch.k42.metropolis.grid.urbanGrid.layout;

import ch.k42.metropolis.grid.urbanGrid.enums.ContextType;
import ch.k42.metropolis.grid.urbanGrid.enums.PieceOpenness;
import ch.k42.metropolis.grid.urbanGrid.enums.RoadType;
import ch.k42.metropolis.grid.urbanGrid.highway.HighwayNetwork;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * R30ea highway-facing district repair. Recover from the archived behavior,
 * not from a new road-planning policy. The frontage check is intentionally
 * conservative around previously owned boundary streets.
 */
final class HighwayFrontageRoads {
   private HighwayFrontageRoads() { }

   private static long key(int x, int z) {
      return ((long)x << 32) ^ ((long)z & 0xffffffffL);
   }

   static int prevent(WorldLayout.Domain d, HighwayNetwork.Mask highway, int minimum) {
      int changed = 0;
      List<WorldLayout.Rect> original = new ArrayList<>(d.blocks);
      original.sort(Comparator.comparingInt((WorldLayout.Rect r) -> r.minZ)
              .thenComparingInt(r -> r.minX));
      for (WorldLayout.Rect rect : original) {
         if (!d.blocks.contains(rect) || d.landmarks.containsKey(rect)) continue;
         ContextType context = d.contexts.get(rect);
         if (context == null) continue;
         for (int side = 0; side < 4; side++) {
            if (!eligible(d, highway, rect, side, minimum)) continue;
            boolean alongX = side < 2;
            int first = alongX ? rect.minX : rect.minZ;
            int last = alongX ? rect.maxX : rect.maxZ;
            int beyond = side == 0 ? rect.minZ-1 : side == 1 ? rect.maxZ+1
                    : side == 2 ? rect.minX-1 : rect.maxX+1;
            WorldLayout.Rect next = side == 0
                    ? new WorldLayout.Rect(rect.minX, rect.minZ-1, rect.maxX, rect.maxZ)
                    : side == 1 ? new WorldLayout.Rect(rect.minX, rect.minZ, rect.maxX, rect.maxZ+1)
                    : side == 2 ? new WorldLayout.Rect(rect.minX-1, rect.minZ, rect.maxX, rect.maxZ)
                    : new WorldLayout.Rect(rect.minX, rect.minZ, rect.maxX+1, rect.maxZ);
            for (int at = first; at <= last; at++) {
               int x = alongX ? at : beyond, z = alongX ? beyond : at;
               d.kind[x-d.minX][z-d.minZ] = 3;
               d.urbanBoundaryRoads.remove(key(x, z));
            }
            d.blocks.remove(rect);
            d.blocks.add(next);
            d.contexts.remove(rect);
            d.contexts.put(next, context);
            changed += last-first+1;
            break;
         }
      }
      return changed;
   }


   static int preventDryGaps(WorldLayout.Domain d, WorldLayout.Mask water,
                                     HighwayNetwork.Mask highway, int minimum, int maximum) {
      return preventDryGaps(d, water, highway, minimum, maximum, null);
   }

   /**
    * The fixed FARM boundary-cap exception can sit on a domain edge. Include
    * the seed-stable roads just outside that domain when deciding whether the
    * donated cap would create a second parallel street row.
    */
   static int preventDryGaps(WorldLayout.Domain d, WorldLayout.Mask water,
                             HighwayNetwork.Mask highway, int minimum, int maximum,
                             WorldLayout.Mask externalRoads) {
      int changed = 0;
      List<WorldLayout.Rect> original = new ArrayList<>(d.blocks);
      original.sort(Comparator.comparingInt((WorldLayout.Rect r) -> r.minZ)
              .thenComparingInt(r -> r.minX));
      for (WorldLayout.Rect rect : original) {
         if (!d.blocks.contains(rect) || d.landmarks.containsKey(rect)) continue;
         ContextType context = d.contexts.get(rect);
         if (context == null) continue;
         for (int side = 0; side < 4; side++) {
            WorldLayout.Rect working = rect;
            boolean donateBoundaryCap = false;
            if (!eligibleAcrossDryGap(d, water, highway, rect, side, maximum)) {
               working = eligibleFarmBoundaryCapCore(d, water, highway, rect,
                       side, minimum, maximum, externalRoads);
               if (working == null) continue;
               donateBoundaryCap = true;
            }

            boolean alongX = side < 2;
            int first = alongX ? working.minX : working.minZ;
            int last = alongX ? working.maxX : working.maxZ;
            int dx = side == 2 ? -1 : side == 3 ? 1 : 0;
            int dz = side == 0 ? -1 : side == 1 ? 1 : 0;
            WorldLayout.Rect next = expand(working, side, 2);

            if (donateBoundaryCap) {
               // The full south row of this FARM block was validated as
               // owned, dry BLOCK. Donate it as the missing cross-street.
               int capZ = rect.maxZ;
               for (int x = rect.minX; x <= rect.maxX; x++) {
                  d.kind[x - d.minX][capZ - d.minZ] = (byte) WorldLayout.STREET;
               }
               // Preserve both existing street approaches and the shore-road
               // junction across the completed row. Highway lanes are outside
               // this range and remain independently owned.
               for (int x = rect.minX - 1; x <= next.maxX; x++) {
                  if (d.kindAt(x, capZ) == WorldLayout.STREET) {
                     d.ruralBoundaryRoads.add(key(x, capZ));
                  }
               }
               changed += rect.width();
            }

            // Absorb the existing frontage street and the dry ZONE strip.
            // Never paint over or move either highway lane.
            for (int at = first; at <= last; at++) {
               int x = alongX ? at : side == 2 ? working.minX : working.maxX;
               int z = alongX ? side == 0 ? working.minZ : working.maxZ : at;
               for (int distance = 1; distance <= 2; distance++) {
                  d.kind[x + dx * distance - d.minX][z + dz * distance - d.minZ]
                          = (byte) WorldLayout.BLOCK;
               }
            }
            d.blocks.remove(rect);
            d.blocks.add(next);
            d.contexts.remove(rect);
            d.contexts.put(next, context);
            changed += (last - first + 1) * 2;
            break;
         }
      }
      return changed;
   }

   /**
    * R53 domain-edge FARM cap exception. The district reaches the south edge
    * of its domain, so its final row is still BLOCK while the existing
    * frontage already has a street/shore/highway junction outside it.
    *
    * Only that complete, owned FARM row can be donated as the missing
    * perpendicular street end-cap. The remaining block is checked against
    * the ordinary two-row dry-gap topology, and its other end still requires
    * a complete street/highway connection.
    */
   static WorldLayout.Rect eligibleFarmBoundaryCapCore(WorldLayout.Domain d, WorldLayout.Mask water,
                                                         HighwayNetwork.Mask highway, WorldLayout.Rect rect,
                                                         int side, int minimum, int maximum) {
      return eligibleFarmBoundaryCapCore(d, water, highway, rect, side, minimum, maximum, null);
   }

   static WorldLayout.Rect eligibleFarmBoundaryCapCore(WorldLayout.Domain d, WorldLayout.Mask water,
                                                         HighwayNetwork.Mask highway, WorldLayout.Rect rect,
                                                         int side, int minimum, int maximum,
                                                         WorldLayout.Mask externalRoads) {
      if (side != 3 || rect.maxZ != d.maxZ
              || d.contexts.get(rect) != ContextType.FARM
              || d.landmarks.containsKey(rect)) return null;

      WorldLayout.Rect core = new WorldLayout.Rect(rect.minX, rect.minZ, rect.maxX, rect.maxZ - 1);
      int grownWidth = core.width() + 2;
      if (core.depth() < minimum || core.depth() > maximum
              || grownWidth < minimum || grownWidth > maximum) return null;
      if (!eligibleAcrossDryGapCore(d, water, highway, core, side, maximum)) return null;

      int capZ = rect.maxZ;
      // A two-cell run immediately beyond this domain edge is already a
      // committed road, not open land. Donating the FARM row in that case
      // would produce the exact doubled, two-chunk-wide street strip this
      // pass is meant to eliminate.
      int parallelRun = 0;
      for (int x = rect.minX; x <= rect.maxX; x++) {
         boolean outsideRoad = d.kindAt(x, capZ + 1) == WorldLayout.STREET
                 || d.kindAt(x, capZ + 1) == WorldLayout.LANE
                 || externalRoads != null && externalRoads.at(x, capZ + 1);
         parallelRun = outsideRoad ? parallelRun + 1 : 0;
         if (parallelRun >= 2) return null;
      }
      for (int x = rect.minX; x <= rect.maxX; x++) {
         int ix = x - d.minX, iz = capZ - d.minZ;
         if (ix < 0 || iz < 0 || ix >= d.kind.length || iz >= d.kind[0].length
                 || !d.owned[ix][iz]
                 || d.kindAt(x, capZ) != WorldLayout.BLOCK
                 || water != null && water.at(x, capZ)
                 || immutableForDryGap(d, x, capZ)) return null;
      }

      // The row must connect outwards on both ends: an existing west street,
      // then the existing east street and shore street, then both open lanes.
      if (d.kindAt(rect.minX - 1, capZ) != WorldLayout.STREET
              || d.kindAt(rect.maxX + 1, capZ) != WorldLayout.STREET
              || d.kindAt(rect.maxX + 2, capZ) != WorldLayout.STREET) return null;
      int laneMask = PieceOpenness.N | PieceOpenness.S;
      if (!openHighwayAt(highway, rect.maxX + 3, capZ, laneMask)
              || !openHighwayAt(highway, rect.maxX + 4, capZ, laneMask)) return null;
      return core;
   }

   /** The dry frontage on the core must be valid; one end-cap may be donated separately. */
   private static boolean eligibleAcrossDryGapCore(WorldLayout.Domain d, WorldLayout.Mask water,
                                                   HighwayNetwork.Mask highway, WorldLayout.Rect rect,
                                                   int side, int maximum) {
      boolean alongX = side < 2;
      int first = alongX ? rect.minX : rect.minZ;
      int last = alongX ? rect.maxX : rect.maxZ;
      if (last - first + 1 < 3) return false;
      if ((alongX ? rect.depth() : rect.width()) + 2 > maximum) return false;
      int dx = side == 2 ? -1 : side == 3 ? 1 : 0;
      int dz = side == 0 ? -1 : side == 1 ? 1 : 0;
      int laneMask = alongX ? PieceOpenness.E | PieceOpenness.W
              : PieceOpenness.N | PieceOpenness.S;
      for (int at = first; at <= last; at++) {
         int x = alongX ? at : side == 2 ? rect.minX : rect.maxX;
         int z = alongX ? side == 0 ? rect.minZ : rect.maxZ : at;
         int streetX = x + dx, streetZ = z + dz;
         int gapX = x + dx * 2, gapZ = z + dz * 2;
         if (d.kindAt(streetX, streetZ) != WorldLayout.STREET
                 || immutableForDryGap(d, streetX, streetZ)) return false;
         if (!ownedDryZone(d, water, gapX, gapZ)) return false;
         if (!openHighwayAt(highway, x + dx * 3, z + dz * 3, laneMask)
                 || !openHighwayAt(highway, x + dx * 4, z + dz * 4, laneMask)) return false;
      }
      // The start cap remains an existing, fully connected street. The
      // opposite cap is the owned FARM row separately validated above.
      return validDryGapEndCap(d, highway, rect, side,
              (alongX ? rect.minX : rect.minZ) - 1);
   }

   private static boolean validDryGapEndCap(WorldLayout.Domain d, HighwayNetwork.Mask highway,
                                             WorldLayout.Rect rect, int side, int end) {
      boolean alongX = side < 2;
      int firstCross = alongX ? rect.minZ : rect.minX;
      int lastCross = alongX ? rect.maxZ : rect.maxX;
      int dx = side == 2 ? -1 : side == 3 ? 1 : 0;
      int dz = side == 0 ? -1 : side == 1 ? 1 : 0;
      int laneMask = alongX ? PieceOpenness.E | PieceOpenness.W
              : PieceOpenness.N | PieceOpenness.S;
      for (int cross = firstCross; cross <= lastCross; cross++) {
         int x = alongX ? end : cross;
         int z = alongX ? cross : end;
         if (d.kindAt(x, z) != WorldLayout.STREET) return false;
      }
      int x = alongX ? end : side == 2 ? rect.minX : rect.maxX;
      int z = alongX ? side == 0 ? rect.minZ : rect.maxZ : end;
      return d.kindAt(x + dx, z + dz) == WorldLayout.STREET
              && d.kindAt(x + dx * 2, z + dz * 2) == WorldLayout.STREET
              && openHighwayAt(highway, x + dx * 3, z + dz * 3, laneMask)
              && openHighwayAt(highway, x + dx * 4, z + dz * 4, laneMask);
   }

   private static WorldLayout.Rect expand(WorldLayout.Rect r, int side, int amount) {
      return switch (side) {
         case 0 -> new WorldLayout.Rect(r.minX, r.minZ - amount, r.maxX, r.maxZ);
         case 1 -> new WorldLayout.Rect(r.minX, r.minZ, r.maxX, r.maxZ + amount);
         case 2 -> new WorldLayout.Rect(r.minX - amount, r.minZ, r.maxX, r.maxZ);
         default -> new WorldLayout.Rect(r.minX, r.minZ, r.maxX + amount, r.maxZ);
      };
   }

   /**
    * Exact dry-gap topology:
    *   BLOCK | STREET | owned dry ZONE | LANE | LANE
    *
    * Every chunk across the face must satisfy the same ownership and highway
    * checks. Both end caps must already be street-connected, so this cannot
    * create a new road or absorb a fragment that merely touches a highway.
    */
   static boolean eligibleAcrossDryGap(WorldLayout.Domain d, WorldLayout.Mask water,
                                       HighwayNetwork.Mask highway, WorldLayout.Rect rect,
                                       int side, int maximum) {
      boolean alongX = side < 2;
      int first = alongX ? rect.minX : rect.minZ;
      int last = alongX ? rect.maxX : rect.maxZ;
      if (last - first + 1 < 3) return false;
      if ((alongX ? rect.depth() : rect.width()) + 2 > maximum) return false;
      int dx = side == 2 ? -1 : side == 3 ? 1 : 0;
      int dz = side == 0 ? -1 : side == 1 ? 1 : 0;
      int laneMask = alongX ? PieceOpenness.E | PieceOpenness.W
              : PieceOpenness.N | PieceOpenness.S;

      for (int at = first; at <= last; at++) {
         int x = alongX ? at : side == 2 ? rect.minX : rect.maxX;
         int z = alongX ? side == 0 ? rect.minZ : rect.maxZ : at;
         int streetX = x + dx, streetZ = z + dz;
         int gapX = x + dx * 2, gapZ = z + dz * 2;
         if (d.kindAt(streetX, streetZ) != WorldLayout.STREET
                 || immutableForDryGap(d, streetX, streetZ)) return false;
         if (!ownedDryZone(d, water, gapX, gapZ)) return false;
         if (!openHighwayAt(highway, x + dx * 3, z + dz * 3, laneMask)
                 || !openHighwayAt(highway, x + dx * 4, z + dz * 4, laneMask)) {
            return false;
         }
      }
      return validDryGapEndCaps(d, highway, rect, side);
   }

   private static boolean validDryGapEndCaps(WorldLayout.Domain d, HighwayNetwork.Mask highway,
                                             WorldLayout.Rect rect, int side) {
      boolean alongX = side < 2;
      int first = alongX ? rect.minX : rect.minZ;
      int last = alongX ? rect.maxX : rect.maxZ;
      int a = alongX ? rect.minZ : rect.minX;
      int b = alongX ? rect.maxZ : rect.maxX;
      int dx = side == 2 ? -1 : side == 3 ? 1 : 0;
      int dz = side == 0 ? -1 : side == 1 ? 1 : 0;
      int laneMask = alongX ? PieceOpenness.E | PieceOpenness.W
              : PieceOpenness.N | PieceOpenness.S;

      for (int end : new int[]{first - 1, last + 1}) {
         for (int cross = a; cross <= b; cross++) {
            int x = alongX ? end : cross;
            int z = alongX ? cross : end;
            if (d.kindAt(x, z) != WorldLayout.STREET) return false;
         }
         int x = alongX ? end : side == 2 ? rect.minX : rect.maxX;
         int z = alongX ? side == 0 ? rect.minZ : rect.maxZ : end;
         if (d.kindAt(x + dx, z + dz) != WorldLayout.STREET
                 || d.kindAt(x + dx * 2, z + dz * 2) != WorldLayout.STREET) return false;
         if (!openHighwayAt(highway, x + dx * 3, z + dz * 3, laneMask)
                 || !openHighwayAt(highway, x + dx * 4, z + dz * 4, laneMask)) return false;
      }
      return true;
   }

   private static boolean openHighwayAt(HighwayNetwork.Mask highway, int x, int z, int mask) {
      if (!highway.at(x, z)) return false;
      RoadType piece = HighwayNetwork.pieceFor(highway, x, z);
      if (piece == null) return false;
      if ((PieceOpenness.sides(piece) & mask) == mask) return true;
      // The inner lane of a bend is based on HIGHWAY_TURN but resolves to an
      // all-open C; bendInfo confirms that the apparent axis mismatch is part
      // of a complete, deterministic 2x2 bend rather than a malformed lane.
      return HighwayNetwork.bendInfo(highway, x, z) != null;
   }

   private static boolean ownedDryZone(WorldLayout.Domain d, WorldLayout.Mask water, int x, int z) {
      if (x < d.minX || x > d.maxX || z < d.minZ || z > d.maxZ) return false;
      if (!d.owned[x - d.minX][z - d.minZ]) return false;
      return d.kindAt(x, z) == WorldLayout.ZONE && (water == null || !water.at(x, z));
   }

   /** Additional protections specific to the new row-reclaim case. */
   private static boolean immutableForDryGap(WorldLayout.Domain d, int x, int z) {
      return immutable(d, x, z)
              || d.ruralBoundaryRoads.contains(key(x, z))
              || d.provisionalRecoveredFrameRoads.contains(key(x, z));
   }

   private static boolean immutableForDirectHighwayFrontage(WorldLayout.Domain d, int x, int z) {
      int ix = x - d.minX, iz = z - d.minZ;
      if (ix < 0 || iz < 0 || ix >= d.kind.length || iz >= d.kind[0].length) return true;
      return d.ruralBoundaryRoads.contains(key(x, z))
              || d.provisionalRecoveredFrameRoads.contains(key(x, z))
              || d.creekOutletRing.containsKey(key(x, z))
              || d.shoreRoad != null && d.shoreRoad[ix][iz]
              || d.fixedRoadBeforeCarve != null && d.fixedRoadBeforeCarve[ix][iz];
   }

   private static boolean eligible(WorldLayout.Domain d, HighwayNetwork.Mask highway,
                                   WorldLayout.Rect rect, int side, int minimum) {
      boolean alongX = side < 2;
      int first = alongX ? rect.minX : rect.minZ;
      int last = alongX ? rect.maxX : rect.maxZ;
      if (last - first + 1 < 3) return false;
      if ((alongX ? rect.depth() : rect.width()) + 1 > minimum) return false;
      int dx = side == 2 ? -1 : side == 3 ? 1 : 0;
      int dz = side == 0 ? -1 : side == 1 ? 1 : 0;
      int mask = alongX ? 10 : 5;
      for (int at = first; at <= last; at++) {
         int x = alongX ? at : side == 2 ? rect.minX : rect.maxX;
         int z = alongX ? side == 0 ? rect.minZ : rect.maxZ : at;
         if (d.kindAt(x+dx,z+dz) != 2 || immutableForDirectHighwayFrontage(d,x+dx,z+dz)) return false;
         for (int distance = 2; distance <= 3; distance++) {
            int hx=x+dx*distance,hz=z+dz*distance;
            if (!highway.at(hx,hz)) return false;
            RoadType piece = HighwayNetwork.pieceFor(highway,hx,hz);
            if (piece == null || (PieceOpenness.sides(piece) & mask) != mask) return false;
         }
      }
      for (int end : new int[]{first-1,last+1}) {
         int a = alongX ? rect.minZ : rect.minX;
         int b = alongX ? rect.maxZ : rect.maxX;
         for (int cross=a; cross<=b; cross++) {
            int x=alongX ? end : cross, z=alongX ? cross : end;
            if (d.kindAt(x,z) != 2) return false;
         }
         int x=alongX ? end : side==2 ? rect.minX:rect.maxX;
         int z=alongX ? side==0 ? rect.minZ:rect.maxZ : end;
         if (d.kindAt(x+dx,z+dz) != 2 || !highway.at(x+2*dx,z+2*dz)) return false;
      }
      return true;
   }

   private static boolean immutable(WorldLayout.Domain d, int x, int z) {
      int ix=x-d.minX, iz=z-d.minZ;
      if (ix<0 || iz<0 || ix>=d.kind.length || iz>=d.kind[0].length) return true;
      return d.urbanBoundaryRoads.contains(key(x,z)) || d.creekOutletRing.containsKey(key(x,z))
              || d.shoreRoad != null && d.shoreRoad[ix][iz]
              || d.fixedRoadBeforeCarve != null && d.fixedRoadBeforeCarve[ix][iz];
   }
}
