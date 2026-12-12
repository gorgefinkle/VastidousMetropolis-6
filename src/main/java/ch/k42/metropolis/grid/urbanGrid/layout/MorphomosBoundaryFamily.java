package ch.k42.metropolis.grid.urbanGrid.layout;

import ch.k42.metropolis.grid.urbanGrid.enums.ContextType;

/**
 * Boundary adjacency policy for Morphomos roads.
 *
 * This class intentionally does not decide terrain ownership or region
 * membership. FOREST, RIVER and OCEAN share natural-boundary behavior, while
 * FARM remains its own family. WorldLayout ZONE/NATURAL cells are mapped to
 * NATURAL by PlanRegions before these predicates are used.
 */
public final class MorphomosBoundaryFamily {
   public static final int NONE = 0;
   public static final int FARM = 1;
   public static final int NATURAL = 2;

   private MorphomosBoundaryFamily() { }

   public static int of(ContextType context) {
      if (context == ContextType.FARM) return FARM;
      if (context != null && context.isNaturalBoundaryFamily()) return NATURAL;
      return NONE;
   }

   /** A non-empty neighbor can join the current family only when equal. */
   public static boolean compatible(int current, int neighbor) {
      return neighbor != NONE && (current == NONE || current == neighbor);
   }

   /**
    * Whether the local frame qualifies for a dissolved street. FARM requires
    * two distinct FARM blocks. Natural blocks can merge with each other, or
    * join a natural ZONE/NATURAL exterior; neither case creates a new region
    * or changes which painter owns the terrain.
    */
   public static boolean shouldDissolve(int family, int distinctBlocks, boolean naturalExterior) {
      return shouldDissolve(family, distinctBlocks, naturalExterior, false, false);
   }

   /**
    * Decide whether a street can be absorbed by its surroundings.
    *
    * Dry natural exterior must have at least one real natural block in its
    * neighbourhood; otherwise a planning ZONE can turn an ownerless dry city
    * street into forest. Real water remains a valid natural boundary on its
    * own, preserving existing river/creek/ocean shoreline retirement.
    */
   public static boolean shouldDissolve(int family, int distinctBlocks,
                                        boolean dryNaturalExterior, boolean waterExterior,
                                        boolean insideCity) {
      if (family == FARM) return distinctBlocks >= 2;
      if (family == NATURAL) {
         return distinctBlocks >= 2
                 || (distinctBlocks >= 1 && (dryNaturalExterior || waterExterior))
                 || waterExterior;
      }
      return false;
   }

   /** Dead-chain pruning is safe inside a city only when a real block or actual water owns the seam. */
   public static boolean shouldPruneDeadChain(boolean insideCity) {
      return !insideCity;
   }

   public static boolean shouldPruneDeadChain(boolean insideCity, boolean hasRegionRoot) {
      return !insideCity || hasRegionRoot;
   }

   public static boolean shouldPruneDeadChain(boolean insideCity,
                                              boolean hasRegionRoot,
                                              boolean touchesActualWater) {
      return !insideCity || hasRegionRoot || touchesActualWater;
   }
}
