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
    * Whether the local frame qualifies for a dissolved street outside a
    * generated city. FARM requires two distinct FARM blocks. Natural blocks
    * may merge with each other or with a natural ZONE/NATURAL exterior.
    */
   public static boolean shouldDissolve(int family, int distinctBlocks, boolean naturalExterior) {
      return shouldDissolve(family, distinctBlocks, naturalExterior, false);
   }

   /**
    * A one-sided natural block/exterior seam is not permission to consume an
    * ordinary city street. Inside a generated city, only a real shared edge
    * between two or more same-family natural blocks may dissolve. The rural
    * natural-family rules remain unchanged.
    */
   public static boolean shouldDissolve(int family, int distinctBlocks,
                                        boolean naturalExterior, boolean insideCity) {
      if (family == FARM) return distinctBlocks >= 2;
      if (family == NATURAL) {
         if (insideCity) return distinctBlocks >= 2;
         return distinctBlocks >= 2 || naturalExterior;
      }
      return false;
   }

   /** Dead-chain cleanup is a countryside operation, never a city street owner. */
   public static boolean shouldPruneDeadChain(boolean insideCity) {
      return !insideCity;
   }
}
