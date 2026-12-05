package ch.k42.metropolis.grid.urbanGrid.layout;

import ch.k42.metropolis.grid.urbanGrid.enums.ContextType;
import ch.k42.metropolis.grid.urbanGrid.enums.PieceOpenness;
import ch.k42.metropolis.grid.urbanGrid.enums.RoadType;
import ch.k42.metropolis.grid.urbanGrid.highway.HighwayNetwork;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * R30ea highway-facing district repair. A frontage street is removed only
 * when a complete, connected two-lane highway remains as the district's
 * outside road. The dry-gap case also absorbs the intervening dry row; it
 * must never paint a replacement street beside the highway.
 */
final class HighwayFrontageRoads {
   private HighwayFrontageRoads() { }

   private static long key(int x, int z) {
      return ((long) x << 32) ^ ((long) z & 0xffffffffL);
   }

   static int prevent(WorldLayout.Domain d, HighwayNetwork.Mask highway, int maximum,
                      WorldLayout.Mask water) {
      int changed = 0;
      List<WorldLayout.Rect> original = new ArrayList<>(d.blocks);
      original.sort(Comparator.comparingInt((WorldLayout.Rect r) -> r.minZ)
              .thenComparingInt(r -> r.minX));
      for (WorldLayout.Rect rect : original) {
         if (!d.blocks.contains(rect) || d.landmarks.containsKey(rect)) continue;
         ContextType context = d.contexts.get(rect);
         if (context == null) continue;
         for (int side = 0; side < 4; side++) {
            int absorbDepth;
            if (eligible(d, highway, rect, side, maximum)) {
               absorbDepth = 1; // Original: block -> street -> two highway lanes.
            } else if (eligibleAcrossDryGap(d, water, highway, rect, side, maximum)) {
               absorbDepth = 2; // Reclaim street + dry ZONE strip; highway becomes the frontage.
            } else {
               continue;
            }

            boolean alongX = side < 2;
            int first = alongX ? rect.minX : rect.minZ;
            int last = alongX ? rect.maxX : rect.maxZ;
            int dx = side == 2 ? -1 : side == 3 ? 1 : 0;
            int dz = side == 0 ? -1 : side == 1 ? 1 : 0;
            WorldLayout.Rect next = expand(rect, side, absorbDepth);
            for (int at = first; at <= last; at++) {
               int x = alongX ? at : side == 2 ? rect.minX : rect.maxX;
               int z = alongX ? side == 0 ? rect.minZ : rect.maxZ : at;
               for (int distance = 1; distance <= absorbDepth; distance++) {
                  d.kind[x + dx * distance - d.minX][z + dz * distance - d.minZ]
                          = (byte) WorldLayout.BLOCK;
               }
            }
            d.blocks.remove(rect);
            d.blocks.add(next);
            d.contexts.remove(rect);
            d.contexts.put(next, context);
            changed += (last - first + 1) * absorbDepth;
            break;
         }
      }
      return changed;
   }

   private static WorldLayout.Rect expand(WorldLayout.Rect r, int side, int amount) {
      return switch (side) {
         case 0 -> new WorldLayout.Rect(r.minX, r.minZ - amount, r.maxX, r.maxZ);
         case 1 -> new WorldLayout.Rect(r.minX, r.minZ, r.maxX, r.maxZ + amount);
         case 2 -> new WorldLayout.Rect(r.minX - amount, r.minZ, r.maxX, r.maxZ);
         default -> new WorldLayout.Rect(r.minX, r.minZ, r.maxX + amount, r.maxZ);
      };
   }

   private static boolean eligible(WorldLayout.Domain d, HighwayNetwork.Mask highway,
                                   WorldLayout.Rect rect, int side, int maximum) {
      boolean alongX = side < 2;
      int first = alongX ? rect.minX : rect.minZ;
      int last = alongX ? rect.maxX : rect.maxZ;
      if (last - first + 1 < 3) return false;
      if ((alongX ? rect.depth() : rect.width()) + 1 > maximum) return false;
      int dx = side == 2 ? -1 : side == 3 ? 1 : 0;
      int dz = side == 0 ? -1 : side == 1 ? 1 : 0;
      int mask = alongX ? PieceOpenness.E | PieceOpenness.W : PieceOpenness.N | PieceOpenness.S;
      for (int at = first; at <= last; at++) {
         int x = alongX ? at : side == 2 ? rect.minX : rect.maxX;
         int z = alongX ? side == 0 ? rect.minZ : rect.maxZ : at;
         if (d.kindAt(x + dx, z + dz) != WorldLayout.STREET || immutable(d, x + dx, z + dz)) return false;
         for (int distance = 2; distance <= 3; distance++) {
            if (!openHighwayAt(highway, x + dx * distance, z + dz * distance, mask)) return false;
         }
      }
      return validEndCaps(d, highway, rect, side, 1, 2);
   }

   /**
    * Handles a frontage that has one dry ZONE row between its ordinary street
    * and the two highway lanes:
    *
    *   BLOCK | STREET | dry ZONE | LANE | LANE
    *
    * Both non-highway rows are absorbed into the rectangle. The full face
    * must be dry/owned, the frontage street must be unprotected, and every
    * highway lane must be a correctly oriented continuous piece. End-cap
    * streets are retained on both ends so the enlarged block has a complete
    * highway-facing road boundary rather than an isolated rectangular carve.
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
      int laneMask = alongX ? PieceOpenness.E | PieceOpenness.W : PieceOpenness.N | PieceOpenness.S;

      for (int at = first; at <= last; at++) {
         int x = alongX ? at : side == 2 ? rect.minX : rect.maxX;
         int z = alongX ? side == 0 ? rect.minZ : rect.maxZ : at;
         int streetX = x + dx, streetZ = z + dz;
         int gapX = x + dx * 2, gapZ = z + dz * 2;
         if (d.kindAt(streetX, streetZ) != WorldLayout.STREET || immutable(d, streetX, streetZ)) {
            return false;
         }
         if (!ownedDryZone(d, water, gapX, gapZ)) return false;
         if (!openHighwayAt(highway, x + dx * 3, z + dz * 3, laneMask)
                 || !openHighwayAt(highway, x + dx * 4, z + dz * 4, laneMask)) {
            return false;
         }
      }
      return validEndCaps(d, highway, rect, side, 2, 3);
   }

   /**
    * The old frontage road's two end connections must remain in place.
    * For a one-cell absorption the highway starts at offset 2; for the dry
    * gap case both offsets 1 and 2 are street end-cap cells and the highway
    * starts at offset 3.
    */
   private static boolean validEndCaps(WorldLayout.Domain d, HighwayNetwork.Mask highway,
                                       WorldLayout.Rect rect, int side, int retainedStreetDepth,
                                       int highwayStartDistance) {
      boolean alongX = side < 2;
      int first = alongX ? rect.minX : rect.minZ;
      int last = alongX ? rect.maxX : rect.maxZ;
      int a = alongX ? rect.minZ : rect.minX;
      int b = alongX ? rect.maxZ : rect.maxX;
      int dx = side == 2 ? -1 : side == 3 ? 1 : 0;
      int dz = side == 0 ? -1 : side == 1 ? 1 : 0;

      for (int end : new int[]{first - 1, last + 1}) {
         for (int cross = a; cross <= b; cross++) {
            int x = alongX ? end : cross;
            int z = alongX ? cross : end;
            if (d.kindAt(x, z) != WorldLayout.STREET) return false;
         }
         int x = alongX ? end : side == 2 ? rect.minX : rect.maxX;
         int z = alongX ? side == 0 ? rect.minZ : rect.maxZ : end;
         for (int distance = 1; distance <= retainedStreetDepth; distance++) {
            if (d.kindAt(x + dx * distance, z + dz * distance) != WorldLayout.STREET) return false;
         }
         if (!highway.at(x + dx * highwayStartDistance, z + dz * highwayStartDistance)
                 || !highway.at(x + dx * (highwayStartDistance + 1),
                                z + dz * (highwayStartDistance + 1))) {
            return false;
         }
      }
      return true;
   }

   private static boolean openHighwayAt(HighwayNetwork.Mask highway, int x, int z, int mask) {
      if (!highway.at(x, z)) return false;
      RoadType piece = HighwayNetwork.pieceFor(highway, x, z);
      if (piece == null) return false;
      if ((PieceOpenness.sides(piece) & mask) == mask) return true;
      // A bend's inner lane is authored as a TURN piece even though the
      // completed 2x2 bend resolves it to an all-open C; its adjacent straight
      // is likewise a bend-straight. The base piece mask alone would falsely
      // reject a legitimate curved highway frontage. bendInfo verifies that
      // this lane belongs to the network's complete deterministic bend shape.
      return HighwayNetwork.bendInfo(highway, x, z) != null;
   }

   private static boolean ownedDryZone(WorldLayout.Domain d, WorldLayout.Mask water, int x, int z) {
      if (x < d.minX || x > d.maxX || z < d.minZ || z > d.maxZ) return false;
      if (!d.owned[x - d.minX][z - d.minZ]) return false;
      return d.kindAt(x, z) == WorldLayout.ZONE && (water == null || !water.at(x, z));
   }

   private static boolean immutable(WorldLayout.Domain d, int x, int z) {
      int ix = x - d.minX, iz = z - d.minZ;
      if (ix < 0 || iz < 0 || ix >= d.kind.length || iz >= d.kind[0].length) return true;
      return d.urbanBoundaryRoads.contains(key(x, z))
              || d.ruralBoundaryRoads.contains(key(x, z))
              || d.provisionalRecoveredFrameRoads.contains(key(x, z))
              || d.creekOutletRing.containsKey(key(x, z))
              || d.shoreRoad != null && d.shoreRoad[ix][iz]
              || d.fixedRoadBeforeCarve != null && d.fixedRoadBeforeCarve[ix][iz];
   }
}
