package ch.k42.metropolis.grid.urbanGrid.layout;

import ch.k42.metropolis.grid.urbanGrid.ocean.OceanConfig;
import ch.k42.metropolis.grid.urbanGrid.ocean.OceanProvider;
import ch.k42.metropolis.grid.urbanGrid.river.RiverConfig;
import ch.k42.metropolis.grid.urbanGrid.river.RiverProvider;
import java.util.HashMap;
import java.util.Map;

/** One shared WaterField per world seed. Built exactly the way UrbanGrid builds its own providers, so they agree. */
public final class WaterFields {
   private record Key(long seed, int lattice) { }
   private static final Map<Key, WaterField> CACHE = new HashMap<>();

   private WaterFields() {
   }

   /** Drop seed-wide hydrology roots on plugin shutdown. */
   public static synchronized void clearAll() {
      CACHE.clear();
   }

   public static WaterField forSeed(long seed, int lattice) {
      Key key = new Key(seed, lattice);
      WaterField field;
      synchronized (WaterFields.class) {
         field = CACHE.get(key);
         if (field == null) {
            OceanProvider ocean = new OceanProvider(seed);
            RiverProvider main;
            RiverProvider z = null;
            boolean converge = OceanConfig.isOceanEnabled() && RiverConfig.isRiverEnabled() && RiverConfig.isRiverConvergeOnOcean();
            if (converge) {
               double cx = ocean.getCenterChunkX();
               double cz = ocean.getCenterChunkZ();
               main = new RiverProvider(seed, false, cx, cz);
               z = RiverConfig.isRiverZBoundEnabled() ? new RiverProvider(seed, true, cz, cx) : null;
               ocean.attachRivers(main, z);
            } else {
               main = new RiverProvider(seed);
            }
            field = new WaterField(main, z, ocean, lattice);
            CACHE.put(key, field);
         }
      }
      return field;
   }
}
