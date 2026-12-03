package ch.k42.metropolis.grid.urbanGrid.parcel;

import ch.k42.metropolis.grid.urbanGrid.layout.RoadNames;
import java.util.List;
import org.bukkit.Chunk;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Sign;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Rotatable;

/** Places vanilla signpost overlays without replacing any block from a road/highway schematic. */
public final class RoadSignPainter {
   private static final int[][] CANDIDATES = {
         {2, 2}, {13, 2}, {13, 13}, {2, 13},
         {2, 8}, {13, 8}, {8, 2}, {8, 13}
   };

   private RoadSignPainter() {
   }

   public static boolean paint(Chunk chunk, long seed, List<RoadNames.NamedRoute> routes) {
      if (chunk == null || routes == null || routes.size() < 2) return false;

      String[] lines = new String[]{"", "", "", ""};
      for (int i = 0; i < 2 && i < routes.size(); i++) {
         RoadNames.NamedRoute route = routes.get(i);
         lines[i * 2] = fit(route.directions);
         lines[i * 2 + 1] = fit(route.name);
      }

      long key = seed ^ ((long) chunk.getX() << 32) ^ (chunk.getZ() & 0xffffffffL);
      int offset = (int) Math.floorMod(mix(key), CANDIDATES.length);
      for (int attempt = 0; attempt < CANDIDATES.length; attempt++) {
         int[] candidate = CANDIDATES[(offset + attempt) % CANDIDATES.length];
         int x = candidate[0], z = candidate[1];

         // Sidewalk/shoulder height varies by schematic. Find existing solid support,
         // but only place into air: no road, curb, decoration, or schematic block is replaced.
         for (int supportY = StreetParcel.ROAD_SURFACE_Y + 1;
              supportY >= StreetParcel.ROAD_SURFACE_Y - 2; supportY--) {
            int signY = supportY + 1;
            if (signY <= chunk.getWorld().getMinHeight()
                    || signY >= chunk.getWorld().getMaxHeight() - 1) continue;

            Block support = chunk.getBlock(x, supportY, z);
            Block target = chunk.getBlock(x, signY, z);
            Block clearance = chunk.getBlock(x, signY + 1, z);

            // postPopulate may be re-entered after a chunk refresh. Recognize our own
            // sign at the deterministic candidate before searching for another spot.
            if (target.getType() == Material.OAK_SIGN && target.getState() instanceof Sign) {
               Sign existing = (Sign) target.getState();
               boolean same = true;
               for (int line = 0; line < 4; line++) {
                  if (!lines[line].equals(existing.getLine(line))) {
                     same = false;
                     break;
                  }
               }
               if (same) return true;
            }

            if (!support.getType().isSolid() || !target.getType().isAir()
                    || !clearance.getType().isAir()) continue;

            target.setType(Material.OAK_SIGN, false);
            BlockData data = target.getBlockData();
            if (data instanceof Rotatable) {
               ((Rotatable) data).setRotation(BlockFace.SOUTH);
               target.setBlockData(data, false);
            }

            if (!(target.getState() instanceof Sign)) {
               target.setType(Material.AIR, false);
               return false;
            }
            Sign sign = (Sign) target.getState();
            for (int line = 0; line < 4; line++) sign.setLine(line, lines[line]);
            sign.update(true, false);
            return true;
         }
      }
      return false;
   }

   private static String fit(String text) {
      if (text == null) return "";
      return text.length() <= 15 ? text : text.substring(0, 15);
   }

   private static long mix(long value) {
      value += 0x9E3779B97F4A7C15L;
      value = (value ^ (value >>> 30)) * 0xBF58476D1CE4E5B9L;
      value = (value ^ (value >>> 27)) * 0x94D049BB133111EBL;
      return value ^ (value >>> 31);
   }
}
