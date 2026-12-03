package ch.k42.metropolis.grid.urbanGrid.layout;

import ch.k42.metropolis.grid.urbanGrid.highway.HighwayNetwork;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Stable names for the directional strips in the immutable road plan.
 *
 * Streets are deliberately named by their straight axis, not by a connected-component
 * flood fill: opposite directions share a name through X/T intersections, while a
 * perpendicular strip at a 90-degree bend gets a different name. The coordinate is
 * world-chunk based, so the identity is independent of tile/chunk generation order.
 *
 * Highway identities are separate: one city-loop name, one name for each inner X axis,
 * and one shared name for the intercity connector network.
 */
public final class RoadNames {
   public interface StreetMap {
      boolean isRoadStreet(int x, int z);
      int opennessAt(int x, int z);
   }

   public static final class NamedRoute {
      public final int directionMask;
      public final String directions;
      public final String name;

      public NamedRoute(int directionMask, String directions, String name) {
         this.directionMask = directionMask;
         this.directions = directions;
         this.name = name;
      }

      @Override
      public String toString() {
         return this.directions + ": " + this.name;
      }
   }

   private static final int N = 1, E = 2, S = 4, W = 8;
   private static final int NS = N | S, EW = E | W;
   private static final String[] ROOTS = {
         "Alder", "Beacon", "Birch", "Briar", "Brook", "Cedar", "Cinder", "Copper",
         "Dawson", "Ember", "Garnet", "Harbor", "Iron", "Maple", "Morrow", "North",
         "Quarry", "River", "Ridge", "Silver", "Stone", "Tanner", "Union", "Walnut",
         "Willow", "Ash", "Elm", "Oak", "Pine", "Raven", "Slate", "Grove"
   };
   private static final String[] STREET_SUFFIXES = {
         "St", "Ave", "Rd", "Blvd", "Dr", "Way", "Ln", "Ct"
   };
   private static final int[] DX = {0, 1, 0, -1};
   private static final int[] DZ = {-1, 0, 1, 0};
   private static final String[] DIR_NAMES = {"N", "E", "S", "W"};

   private RoadNames() {
   }

   /**
    * Names each independent straight strip entering this street cell.
    *
    * X: N/S and E/W are two routes.
    * T: the opposite pair is one route; the unmatched arm is a second route.
    * Corner: the two perpendicular arms are separate routes.
    * Dead end: one route reaches the end of its strip.
    */
   public static List<NamedRoute> streetNamesAt(long seed, StreetMap roads, int x, int z) {
      if (roads == null || !roads.isRoadStreet(x, z)) {
         return Collections.emptyList();
      }

      int mask = roads.opennessAt(x, z);
      if (mask == 0) {
         return Collections.emptyList();
      }

      List<NamedRoute> result = new ArrayList<NamedRoute>(2);
      boolean northSouth = (mask & NS) == NS;
      boolean eastWest = (mask & EW) == EW;

      if (northSouth) {
         result.add(new NamedRoute(NS, "N/S", streetNameAtPort(seed, x, z, 0)));
      } else {
         if ((mask & N) != 0) result.add(new NamedRoute(N, "N", streetNameAtPort(seed, x, z, 0)));
         if ((mask & S) != 0) result.add(new NamedRoute(S, "S", streetNameAtPort(seed, x, z, 2)));
      }

      if (eastWest) {
         result.add(new NamedRoute(EW, "E/W", streetNameAtPort(seed, x, z, 1)));
      } else {
         if ((mask & E) != 0) result.add(new NamedRoute(E, "E", streetNameAtPort(seed, x, z, 1)));
         if ((mask & W) != 0) result.add(new NamedRoute(W, "W", streetNameAtPort(seed, x, z, 3)));
      }

      return Collections.unmodifiableList(result);
   }

   /**
    * Returns the name for the straight strip on the requested side of a street cell.
    * Direction 0=N, 1=E, 2=S, 3=W. Both ends of the same strip resolve identically.
    */
   public static String streetNameAtPort(long seed, int x, int z, int direction) {
      if (direction < 0 || direction > 3) {
         throw new IllegalArgumentException("direction must be 0=N, 1=E, 2=S, or 3=W");
      }
      boolean northSouth = direction == 0 || direction == 2;
      int lineCoordinate = northSouth ? x : z;
      long axis = northSouth ? 0x4E53535452454554L : 0x4557535452454554L;
      long h = mix(seed ^ axis ^ ((long) lineCoordinate * 0x9E3779B97F4A7C15L));
      return formatName(h, STREET_SUFFIXES);
   }

   /** The same world-wide identity is used by every external/intercity connector lane. */
   public static String intercityHighwayName(long seed) {
      long h = mix(seed ^ 0x494E544552434954L);
      return formatName(h, new String[]{"Xway", "Expy", "Pkwy", "Hwy", "Link", "Route", "Way", "Road"});
   }

   /** One identity for every side and corner of a particular city's highway ring. */
   public static String cityRingName(long seed, HighwayNetwork.City city) {
      return cityHighwayName(seed, city, 0, "Loop");
   }

   /** The east-west half of the inner X has its own identity, separate from the ring and north-south axis. */
   public static String cityEastWestName(long seed, HighwayNetwork.City city) {
      return cityHighwayName(seed, city, 1, "Expy");
   }

   /** The north-south half of the inner X has its own identity, separate from the ring and east-west axis. */
   public static String cityNorthSouthName(long seed, HighwayNetwork.City city) {
      return cityHighwayName(seed, city, 2, "Pkwy");
   }

   private static String cityHighwayName(long seed, HighwayNetwork.City city, int kind, String suffix) {
      long cityKey = ((long) city.a * 0x9E3779B97F4A7C15L)
              ^ ((long) city.b * 0xC2B2AE3D27D4EB4FL)
              ^ ((long) kind * 0x165667B19E3779F9L);
      long h = mix(seed ^ cityKey ^ 0x4349545948575953L);
      return ROOTS[(int) Math.floorMod(h, ROOTS.length)] + " " + suffix + " "
              + (100 + (int) Math.floorMod(h >>> 17, 900));
   }

   /**
    * Produces two-name signs at the city's inner X, where each inner axis crosses the ring,
    * and where an intercity connector attaches to the ring. It returns no entry for ordinary
    * highway chunks, so signs are not spammed down every lane.
    */
   public static List<NamedRoute> highwayIntersectionNamesAt(long seed, HighwayNetwork network,
                                                               int x, int z) {
      if (network == null) return Collections.emptyList();
      HighwayNetwork.City city = network.cityContaining(x, z);
      if (city == null || !city.present) return Collections.emptyList();

      HighwayNetwork.Snapshot nearby = network.snapshot(x - 1, z - 1, x + 1, z + 1);
      if (!nearby.at(x, z)) return Collections.emptyList();

      List<NamedRoute> result = new ArrayList<NamedRoute>(2);

      // The one chosen cell of the central 2x2 X junction.
      if (x == city.cx && z == city.cz) {
         result.add(new NamedRoute(EW, "E/W", cityEastWestName(seed, city)));
         result.add(new NamedRoute(NS, "N/S", cityNorthSouthName(seed, city)));
         return Collections.unmodifiableList(result);
      }

      // A through-axis meets the two-chunk-wide ring. The ring name is deliberately
      // the same on all four sides and around all four 90-degree corners.
      if ((x == city.x0 || x == city.x1 - 1) && z == city.cz) {
         result.add(new NamedRoute(NS, "N/S", cityRingName(seed, city)));
         result.add(new NamedRoute(EW, "E/W", cityEastWestName(seed, city)));
         return Collections.unmodifiableList(result);
      }
      if (x == city.cx && (z == city.z0 || z == city.z1 - 1)) {
         result.add(new NamedRoute(EW, "E/W", cityRingName(seed, city)));
         result.add(new NamedRoute(NS, "N/S", cityNorthSouthName(seed, city)));
         return Collections.unmodifiableList(result);
      }

      // External links enter a city only at its ring. Detect the actual planned lane
      // outside the box; do not infer an attachment from a nearby road or parcel.
      for (int direction = 0; direction < 4; direction++) {
         int nx = x + DX[direction], nz = z + DZ[direction];
         if (city.boxContains(nx, nz) || !nearby.at(nx, nz)) continue;

         // The connector is two chunks wide. Place only one sign for the pair:
         // the lower coordinate across its width owns the sign.
         int acrossX = direction == 0 || direction == 2 ? nx - 1 : nx;
         int acrossZ = direction == 1 || direction == 3 ? nz - 1 : nz;
         if (nearby.at(acrossX, acrossZ)) continue;

         String ringDirections = direction == 1 || direction == 3 ? "N/S" : "E/W";
         result.add(new NamedRoute(direction == 1 || direction == 3 ? NS : EW,
                 ringDirections, cityRingName(seed, city)));
         result.add(new NamedRoute(1 << direction, DIR_NAMES[direction], intercityHighwayName(seed)));
         return Collections.unmodifiableList(result);
      }

      return Collections.emptyList();
   }

   private static String formatName(long h, String[] suffixes) {
      String root = ROOTS[(int) Math.floorMod(h, ROOTS.length)];
      String suffix = suffixes[(int) Math.floorMod(h >>> 9, suffixes.length)];
      int number = 100 + (int) Math.floorMod(h >>> 19, 900);
      return root + " " + suffix + " " + number;
   }

   private static long mix(long value) {
      value += 0x9E3779B97F4A7C15L;
      value = (value ^ (value >>> 30)) * 0xBF58476D1CE4E5B9L;
      value = (value ^ (value >>> 27)) * 0x94D049BB133111EBL;
      return value ^ (value >>> 31);
   }
}
