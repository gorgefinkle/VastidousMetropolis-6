package ch.k42.metropolis.grid.urbanGrid.context;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Runtime equivalence and scale probe for the R115 spatial zoning-neighbour index. */
public final class DistrictContextAssignerSpatialProbe {
   private DistrictContextAssignerSpatialProbe() { }

   private static List<int[]> reference(int[] bx, int[] bz, int[] sx, int[] sz, int roadGap) {
      List<int[]> pairs = new ArrayList<>();
      for (int i = 0; i < bx.length; i++) {
         for (int j = i + 1; j < bx.length; j++) {
            int gx = Math.max(bx[j] - (bx[i] + sx[i]), bx[i] - (bx[j] + sx[j]));
            int gz = Math.max(bz[j] - (bz[i] + sz[i]), bz[i] - (bz[j] + sz[j]));
            int ox = Math.min(bx[i] + sx[i], bx[j] + sx[j]) - Math.max(bx[i], bx[j]);
            int oz = Math.min(bz[i] + sz[i], bz[j] + sz[j]) - Math.max(bz[i], bz[j]);
            if ((gx >= 0 && gx <= roadGap && oz >= 1)
                    || (gz >= 0 && gz <= roadGap && ox >= 1)) {
               pairs.add(new int[]{i, j});
            }
         }
      }
      return pairs;
   }

   private static void assertPairs(List<int[]> expected, List<int[]> actual, String label) {
      if (expected.size() != actual.size()) {
         throw new AssertionError(label + ": pair count changed expected=" + expected.size()
                 + " actual=" + actual.size());
      }
      for (int i = 0; i < expected.size(); i++) {
         int[] a = expected.get(i), b = actual.get(i);
         if (a[0] != b[0] || a[1] != b[1]) {
            throw new AssertionError(label + ": deterministic pair ordering changed at " + i
                    + " expected=" + a[0] + "," + a[1] + " actual=" + b[0] + "," + b[1]);
         }
      }
   }

   public static void main(String[] args) {
      Random random = new Random(0x115D157A11L);
      int randomCases = 300;
      for (int test = 0; test < randomCases; test++) {
         int n = 1 + random.nextInt(180);
         int[] bx = new int[n], bz = new int[n], sx = new int[n], sz = new int[n];
         for (int i = 0; i < n; i++) {
            bx[i] = random.nextInt(401) - 200;
            bz[i] = random.nextInt(401) - 200;
            sx[i] = 2 + random.nextInt(18);
            sz[i] = 2 + random.nextInt(18);
         }
         int roadGap = random.nextInt(5);
         assertPairs(reference(bx, bz, sx, sz, roadGap),
                 DistrictContextAssigner.buildNeighborPairs(bx, bz, sx, sz, roadGap),
                 "random layout " + test + " roadGap=" + roadGap);
      }

      final int side = 100;
      final int count = side * side;
      int[] bx = new int[count], bz = new int[count], sx = new int[count], sz = new int[count];
      for (int z = 0; z < side; z++) {
         for (int x = 0; x < side; x++) {
            int i = z * side + x;
            bx[i] = x * 10;
            bz[i] = z * 10;
            sx[i] = 8;
            sz[i] = 8;
         }
      }
      long started = System.nanoTime();
      List<int[]> large = DistrictContextAssigner.buildNeighborPairs(bx, bz, sx, sz, 2);
      long elapsedMs = (System.nanoTime() - started) / 1_000_000L;
      int expectedEdges = 2 * side * (side - 1);
      if (large.size() != expectedEdges) {
         throw new AssertionError("large grid expected " + expectedEdges + " edge pairs, found " + large.size());
      }
      for (int i = 1; i < large.size(); i++) {
         int[] previous = large.get(i - 1), current = large.get(i);
         if (previous[0] > current[0]
                 || previous[0] == current[0] && previous[1] >= current[1]) {
            throw new AssertionError("large-grid pairs are not unique lexicographic pairs");
         }
      }
      System.out.println("PASS DistrictContextAssignerSpatialProbe randomCases=" + randomCases
              + " largeRectangles=" + count + " edgePairs=" + large.size()
              + " elapsedMs=" + elapsedMs);
   }
}
