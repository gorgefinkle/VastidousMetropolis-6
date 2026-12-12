package ch.k42.metropolis.grid.urbanGrid.layout;

import ch.k42.metropolis.grid.urbanGrid.enums.ContextType;
import ch.k42.metropolis.grid.urbanGrid.highway.HighwayNetwork;

/** Standalone deterministic policy probe; no Bukkit/Paper dependency. */
public final class MorphomosBoundaryFamilyProbe {
   private static void check(boolean condition, String message) {
      if (!condition) throw new AssertionError(message);
   }

   public static void main(String[] args) {
      int natural = MorphomosBoundaryFamily.NATURAL;
      int farm = MorphomosBoundaryFamily.FARM;
      check(MorphomosBoundaryFamily.of(ContextType.FOREST) == natural, "FOREST family");
      check(MorphomosBoundaryFamily.of(ContextType.RIVER) == natural, "RIVER family");
      check(MorphomosBoundaryFamily.of(ContextType.OCEAN) == natural, "OCEAN family");
      check(MorphomosBoundaryFamily.of(ContextType.FARM) == farm, "FARM family");
      check(MorphomosBoundaryFamily.of(ContextType.RESIDENTIAL) == MorphomosBoundaryFamily.NONE, "urban context family");

      // City-specific street ownership must use the real disjoint generated
      // city box, not WorldLayout.insideCityBox() (which covers the whole world).
      long seed = 13L;
      int lattice = 9;
      HighwayNetwork network = new HighwayNetwork(seed, 230, 68, 0.50, 1.0, 0.0,
              20, null, lattice);
      WorldLayout layout = new WorldLayout(network, seed, 7, 14, 97, 0, 0);
      HighwayNetwork.City city = network.city(0, 0);
      check(city.present, "test city must have a generated box");
      check(layout.isInsideGeneratedCity(city.cx, city.cz), "city centre belongs to the generated city box");
      check(!layout.isInsideGeneratedCity(city.x0 - 1, city.cz), "cell outside city box must remain rural");


      ContextType[] naturalContexts = {ContextType.FOREST, ContextType.RIVER, ContextType.OCEAN};
      for (ContextType left : naturalContexts) for (ContextType right : naturalContexts) {
         check(MorphomosBoundaryFamily.compatible(MorphomosBoundaryFamily.of(left),
                 MorphomosBoundaryFamily.of(right)), left + "/" + right + " must be same natural family");
      }
      check(MorphomosBoundaryFamily.compatible(farm, farm), "FARM/FARM");
      check(!MorphomosBoundaryFamily.compatible(farm, natural), "FARM/natural must retain road");
      check(!MorphomosBoundaryFamily.compatible(natural, farm), "natural/FARM reciprocity");
      check(!MorphomosBoundaryFamily.compatible(natural, MorphomosBoundaryFamily.NONE), "unknown owner must not dissolve");

      check(MorphomosBoundaryFamily.shouldDissolve(farm, 2, false), "FARM/FARM dissolve");
      check(!MorphomosBoundaryFamily.shouldDissolve(farm, 1, true), "FARM/natural exterior retains road");
      check(MorphomosBoundaryFamily.shouldDissolve(natural, 2, false), "natural/natural blocks dissolve");
      check(MorphomosBoundaryFamily.shouldDissolve(natural, 1, true), "one real natural block can own a dry natural seam");
      check(!MorphomosBoundaryFamily.shouldDissolve(natural, 0, true), "dry planning exterior without a real natural block must retain its street");
      check(MorphomosBoundaryFamily.shouldDissolve(natural, 0, false, true, true), "actual water remains a valid natural owner even inside a city");
      check(MorphomosBoundaryFamily.shouldDissolve(natural, 1, true, false, true), "one real natural block may own a city dry-exterior seam");
      check(!MorphomosBoundaryFamily.shouldDissolve(natural, 0, true, false, true), "dry exterior-only city seam must retain its road");
      check(MorphomosBoundaryFamily.shouldDissolve(natural, 2, false, false, true), "two natural blocks may still merge inside a city");
      check(!MorphomosBoundaryFamily.shouldDissolve(natural, 1, false), "single natural block without natural exterior");
      check(!MorphomosBoundaryFamily.shouldDissolve(natural, 0, false), "empty natural frame does not dissolve");
      check(!MorphomosBoundaryFamily.shouldPruneDeadChain(true), "city streets without an owner cannot be pruned");
      check(MorphomosBoundaryFamily.shouldPruneDeadChain(true, false), "rootless city streets must remain roads");
      check(MorphomosBoundaryFamily.shouldPruneDeadChain(true, true), "a city dead chain may retire when a real Morphomos block can own it");
      check(!MorphomosBoundaryFamily.shouldPruneDeadChain(true, false, false), "rootless dry city chains remain roads");
      check(MorphomosBoundaryFamily.shouldPruneDeadChain(true, false, true), "actual water may retire a rootless city boundary chain");
      check(MorphomosBoundaryFamily.shouldPruneDeadChain(false), "rural dead-chain pruning remains enabled");
      check(MorphomosBoundaryFamily.shouldPruneDeadChain(false, false), "rural pruning remains available without a root");
      check(!MorphomosBoundaryFamily.shouldDissolve(MorphomosBoundaryFamily.NONE, 8, true), "non-family never dissolves");
      System.out.println("MorphomosBoundaryFamilyProbe: PASS (natural matrix, farm isolation, reciprocity, exterior seams)");
   }
}
