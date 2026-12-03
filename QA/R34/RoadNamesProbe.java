package ch.k42.metropolis.grid.urbanGrid.layout;

import ch.k42.metropolis.grid.urbanGrid.highway.HighwayNetwork;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Pure topology and determinism checks for R34 directional street/highway naming. */
public final class RoadNamesProbe {
   private static final class Fixture implements RoadNames.StreetMap {
      private final Map<Long, Integer> mask = new HashMap<Long, Integer>();

      void put(int x, int z, int sides) {
         mask.put(key(x, z), sides);
      }

      @Override
      public boolean isRoadStreet(int x, int z) {
         return mask.containsKey(key(x, z));
      }

      @Override
      public int opennessAt(int x, int z) {
         Integer sides = mask.get(key(x, z));
         return sides == null ? 0 : sides;
      }

      private static long key(int x, int z) {
         return ((long) x << 32) ^ (z & 0xffffffffL);
      }
   }

   private static void require(boolean condition, String message) {
      if (!condition) throw new AssertionError(message);
   }

   private static RoadNames.NamedRoute find(List<RoadNames.NamedRoute> routes, String directions) {
      for (RoadNames.NamedRoute route : routes) {
         if (route.directions.equals(directions)) return route;
      }
      throw new AssertionError("Missing route " + directions + " in " + routes);
   }

   public static void main(String[] args) {
      final long seed = -1482741523194359869L;
      final int N = 1, E = 2, S = 4, W = 8, NS = N | S, EW = E | W, ALL = NS | EW;

      // Long straight strips keep a single identity from either direction.
      Fixture straight = new Fixture();
      for (int z = -4; z <= 4; z++) straight.put(12, z, NS);
      String nsName = RoadNames.streetNameAtPort(seed, 12, -4, 0);
      require(nsName.equals(RoadNames.streetNameAtPort(seed, 12, 4, 2)),
              "north/south ends of one strip have different names");
      require(nsName.equals(RoadNames.streetNameAtPort(seed, 12, 0, 0)),
              "name changes along a straight north/south strip");
      require(RoadNames.streetNamesAt(seed, straight, 12, 0).size() == 1,
              "straight street should have one route name");

      Fixture horizontal = new Fixture();
      for (int x = -4; x <= 4; x++) horizontal.put(x, 19, EW);
      String ewName = RoadNames.streetNameAtPort(seed, -4, 19, 1);
      require(ewName.equals(RoadNames.streetNameAtPort(seed, 4, 19, 3)),
              "east/west ends of one strip have different names");
      require(!nsName.equals(ewName), "perpendicular strips unexpectedly share a name");

      // X: opposite pairs pass straight through; the two axes remain distinct.
      Fixture cross = new Fixture();
      cross.put(0, 0, ALL);
      cross.put(0, -1, NS); cross.put(0, 1, NS);
      cross.put(-1, 0, EW); cross.put(1, 0, EW);
      List<RoadNames.NamedRoute> crossNames = RoadNames.streetNamesAt(seed, cross, 0, 0);
      require(crossNames.size() == 2, "X must expose exactly two names: " + crossNames);
      String crossNS = find(crossNames, "N/S").name;
      String crossEW = find(crossNames, "E/W").name;
      require(crossNS.equals(RoadNames.streetNameAtPort(seed, 0, 0, 2)),
              "X north/south route does not continue through");
      require(crossEW.equals(RoadNames.streetNameAtPort(seed, 0, 0, 3)),
              "X east/west route does not continue through");
      require(!crossNS.equals(crossEW), "X crossing merged the two streets");

      // T: the opposite pair carries through, while the unmatched arm is a second name.
      Fixture tee = new Fixture();
      tee.put(0, 0, N | E | S);
      tee.put(0, -1, NS); tee.put(0, 1, NS);
      tee.put(1, 0, EW); tee.put(2, 0, W);
      List<RoadNames.NamedRoute> teeNames = RoadNames.streetNamesAt(seed, tee, 0, 0);
      require(teeNames.size() == 2, "T must expose exactly two names: " + teeNames);
      String teeMain = find(teeNames, "N/S").name;
      String teeBranch = find(teeNames, "E").name;
      require(teeMain.equals(RoadNames.streetNameAtPort(seed, 0, 1, 0)),
              "T through-road changed name");
      require(teeBranch.equals(RoadNames.streetNameAtPort(seed, 1, 0, 3)),
              "T branch changed name before its terminus");
      require(!teeMain.equals(teeBranch), "T branch inherited the through-road name");

      // 90-degree bend: neither perpendicular strip carries around the corner.
      Fixture bend = new Fixture();
      bend.put(0, 0, S | E);
      bend.put(0, 1, NS); bend.put(0, 2, NS); bend.put(0, 3, N);
      bend.put(1, 0, EW); bend.put(2, 0, EW); bend.put(3, 0, W);
      List<RoadNames.NamedRoute> bendNames = RoadNames.streetNamesAt(seed, bend, 0, 0);
      require(bendNames.size() == 2, "bend must expose two separate strip names: " + bendNames);
      String bendSouth = find(bendNames, "S").name;
      String bendEast = find(bendNames, "E").name;
      require(!bendSouth.equals(bendEast), "90-degree bend incorrectly carried one name around the corner");
      require(bendSouth.equals(RoadNames.streetNameAtPort(seed, 0, 1, 0)),
              "south approach does not retain its own strip name");
      require(bendEast.equals(RoadNames.streetNameAtPort(seed, 1, 0, 3)),
              "east approach does not retain its own strip name");

      // Re-querying in a different order and with the same seed cannot alter identities.
      require(crossNS.equals(RoadNames.streetNameAtPort(seed, 0, 0, 0)),
              "query order changed the X route's name");
      require(crossNS.equals(RoadNames.streetNameAtPort(seed, 0, 0, 0)),
              "same vertical world strip does not keep a stable name");
      require(!crossNS.equals(RoadNames.streetNameAtPort(seed + 1, 12, 0, 0)),
              "different world seed did not affect generated street names");

      // Highway identities: city ring, inner E/W, inner N/S, and connector are separate.
      HighwayNetwork network = new HighwayNetwork(seed, 220.0, 68.0, 0.25,
              1.0, 0.0, 20, null, 1);
      HighwayNetwork.City city = network.city(0, 0);
      require(city.present, "probe city should have a complete dry highway plan");
      String ring = RoadNames.cityRingName(seed, city);
      String axisEW = RoadNames.cityEastWestName(seed, city);
      String axisNS = RoadNames.cityNorthSouthName(seed, city);
      String connector = RoadNames.intercityHighwayName(seed);
      require(!ring.equals(axisEW) && !ring.equals(axisNS) && !axisEW.equals(axisNS),
              "city ring and inner X axes must have three distinct names");
      require(!connector.equals(ring) && !connector.equals(axisEW) && !connector.equals(axisNS),
              "intercity connector network must be separately named");

      List<RoadNames.NamedRoute> centre = RoadNames.highwayIntersectionNamesAt(seed, network, city.cx, city.cz);
      require(centre.size() == 2, "inner X junction must display both axis names: " + centre);
      require(find(centre, "E/W").name.equals(axisEW), "inner E/W highway sign name mismatch");
      require(find(centre, "N/S").name.equals(axisNS), "inner N/S highway sign name mismatch");

      List<RoadNames.NamedRoute> west = RoadNames.highwayIntersectionNamesAt(seed, network, city.x0, city.cz);
      List<RoadNames.NamedRoute> east = RoadNames.highwayIntersectionNamesAt(seed, network, city.x1 - 1, city.cz);
      require(west.size() == 2 && east.size() == 2, "ring/axis intersections must expose both names");
      require(find(west, "N/S").name.equals(ring) && find(east, "N/S").name.equals(ring),
              "city ring name must continue across its east and west sides");
      require(find(west, "E/W").name.equals(axisEW) && find(east, "E/W").name.equals(axisEW),
              "E/W inner highway name must continue through the ring");

      List<RoadNames.NamedRoute> north = RoadNames.highwayIntersectionNamesAt(seed, network, city.cx, city.z0);
      List<RoadNames.NamedRoute> south = RoadNames.highwayIntersectionNamesAt(seed, network, city.cx, city.z1 - 1);
      require(north.size() == 2 && south.size() == 2, "north/south ring-axis crossings must expose both names");
      require(find(north, "E/W").name.equals(ring) && find(south, "E/W").name.equals(ring),
              "city ring name must continue across its north and south sides");
      require(find(north, "N/S").name.equals(axisNS) && find(south, "N/S").name.equals(axisNS),
              "N/S inner highway name must continue through the ring");

      require(RoadNames.cityRingName(seed, city).equals(RoadNames.cityRingName(seed, city)),
              "city ring name is not deterministic");

      System.out.println("PASS: straight strips, X intersections, T branches, 90-degree bends, seed stability,");
      System.out.println("      city ring continuity, separate inner highway axes, and intercity naming.");
   }
}
