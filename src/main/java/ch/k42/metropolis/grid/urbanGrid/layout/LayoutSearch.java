package ch.k42.metropolis.grid.urbanGrid.layout;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * The exact carve, used when the quick peel of a domain leaves chunks over. It cuts the free chunks of a domain by
 * depth-first search: a street goes only where both of its sides are free, and every piece it leaves must still be able
 * to hold a block. A piece's solution depends only on its own shape (and place), so it is solved once and remembered
 * (memo); the number of candidate cuts tried per piece grows with each retry. Pure Java, no state shared between runs.
 *
 * Some pieces have no exact tiling at all (a minBlock-wide square with a corner missing is too small to cut and is not
 * a rectangle). From the later attempts on, such a small piece is given its largest block and the rest of it is handed
 * back as unusable ("closed"): the caller makes terrain of it, like every other chunk no block can ever hold.
 */
final class LayoutSearch {

   /** The carve of a domain: blocks (world chunks), street and closed cells (domain-local, [x][z]). */
   static final class Result {
      final List<WorldLayout.Rect> blocks;
      final boolean[][] street;
      final boolean[][] closed;

      Result(List<WorldLayout.Rect> blocks, boolean[][] street, boolean[][] closed) {
         this.blocks = blocks;
         this.street = street;
         this.closed = closed;
      }
   }

   /**
    * Dry cells rejected by the complete frame allocator become constraints
    * on subsequent deterministic alternatives. Coordinates are domain-local
    * and are shared by both guided search orders.
    */
   static final class RequiredCells {
      private static final class RejectedBlock {
         final int minX, minZ, maxX, maxZ;
         RejectedBlock(int minX, int minZ, int maxX, int maxZ) {
            this.minX=minX; this.minZ=minZ; this.maxX=maxX; this.maxZ=maxZ;
         }
         @Override public boolean equals(Object value) {
            if (!(value instanceof RejectedBlock)) return false;
            RejectedBlock other=(RejectedBlock)value;
            return minX==other.minX && minZ==other.minZ
                    && maxX==other.maxX && maxZ==other.maxZ;
         }
         @Override public int hashCode() {
            int h=minX; h=31*h+minZ; h=31*h+maxX; return 31*h+maxZ;
         }
         long fingerprint() {
            long a=(((long)minX)<<32) ^ (minZ & 0xffffffffL);
            long b=(((long)maxX)<<32) ^ (maxZ & 0xffffffffL);
            return mixFingerprint(a ^ Long.rotateLeft(b,19));
         }
      }

      private final java.util.Set<Long> cells = new java.util.HashSet<>();
      // Candidate-created roads in a rejected Morphomos 2x2 are geometry no-goods.
      private final java.util.Set<Long> rejectedRoadCells = new java.util.HashSet<>();
      // A final Morphomos rejection is retry feedback, not a permanent ban:
      // a different zoning arrangement may dissolve that same raw window.
      private final java.util.Set<Long> rejectedRoadWindows = new java.util.HashSet<>();
      // A block whose complete frame cannot be owned must not be recreated
      // unchanged by the next recursive attempt. The no-good is exact geometry,
      // not a ban on its cells: a different cut may own them as smaller blocks
      // or roads.
      private final java.util.Set<RejectedBlock> rejectedBlocks = new java.util.HashSet<>();
      private transient RequiredSignature cachedSignature;
      private transient int cachedOriginX, cachedOriginZ;

      boolean addLocal(int x, int z) {
         boolean changed = cells.add((((long)x) << 32) ^ (z & 0xffffffffL));
         if (changed) cachedSignature = null;
         return changed;
      }
      boolean addRejectedWindowLocal(int x, int z) {
         boolean changed = rejectedRoadWindows.add((((long)x) << 32) ^ (z & 0xffffffffL));
         if (changed) cachedSignature = null;
         return changed;
      }
      boolean addRejectedRoadCellLocal(int x, int z) {
         boolean changed = rejectedRoadCells.add((((long)x) << 32) ^ (z & 0xffffffffL));
         if (changed) cachedSignature = null;
         return changed;
      }
      boolean isRejectedRoadCellLocal(int x, int z) {
         return rejectedRoadCells.contains((((long)x) << 32) ^ (z & 0xffffffffL));
      }
      boolean containsRejectedRoadCell(Sol solution) {
         if (solution == null || rejectedRoadCells.isEmpty()) return false;
         java.util.ArrayDeque<Sol> pending = new java.util.ArrayDeque<>();
         pending.push(solution);
         while (!pending.isEmpty()) {
            Sol current = pending.pop();
            for (int[] road : current.streets)
               if (isRejectedRoadCellLocal(road[0], road[1])) return true;
            for (Sol child : current.children) if (child != null) pending.push(child);
         }
         return false;
      }
      boolean addRejectedBlockLocal(int minX,int minZ,int maxX,int maxZ) {
         if(maxX<minX || maxZ<minZ)return false;
         boolean changed = rejectedBlocks.add(new RejectedBlock(minX,minZ,maxX,maxZ));
         if (changed) cachedSignature = null;
         return changed;
      }

      RequiredSignature signature(int originX, int originZ) {
         if (cachedSignature != null && cachedOriginX == originX && cachedOriginZ == originZ)
            return cachedSignature;
         long[] dry = new long[cells.size()];
         int dryIndex = 0;
         for (long value : cells) dry[dryIndex++] = value;
         java.util.Arrays.sort(dry);
         long[] roadCells = new long[rejectedRoadCells.size()];
         int roadCellIndex = 0;
         for (long value : rejectedRoadCells) roadCells[roadCellIndex++] = value;
         java.util.Arrays.sort(roadCells);
         long[] windows = new long[rejectedRoadWindows.size()];
         int windowIndex = 0;
         for (long value : rejectedRoadWindows) windows[windowIndex++] = value;
         java.util.Arrays.sort(windows);
         RectSignature[] blocks = new RectSignature[rejectedBlocks.size()];
         int blockIndex = 0;
         for (RejectedBlock block : rejectedBlocks) {
            blocks[blockIndex++] = new RectSignature(
                    block.minX, block.minZ, block.maxX, block.maxZ);
         }
         java.util.Arrays.sort(blocks);
         cachedOriginX = originX;
         cachedOriginZ = originZ;
         cachedSignature = new RequiredSignature(originX, originZ, dry, roadCells, windows, blocks);
         return cachedSignature;
      }
      boolean isRejectedBlock(WorldLayout.Rect rect,int originX,int originZ) {
         return rejectedBlocks.contains(new RejectedBlock(
                 rect.minX-originX,rect.minZ-originZ,
                 rect.maxX-originX,rect.maxZ-originZ));
      }
      boolean containsRejectedBlock(Sol solution,int originX,int originZ) {
         if(solution==null)return false;
         java.util.ArrayDeque<Sol> pending=new java.util.ArrayDeque<>();
         pending.push(solution);
         while(!pending.isEmpty()) {
            Sol current=pending.pop();
            for(WorldLayout.Rect rect:current.rects)
               if(isRejectedBlock(rect,originX,originZ))return true;
            for(Sol child:current.children)if(child!=null)pending.push(child);
         }
         return false;
      }
      boolean containsRejectedBlock(Result result,int originX,int originZ) {
         if(result==null)return false;
         for(WorldLayout.Rect rect:result.blocks)
            if(isRejectedBlock(rect,originX,originZ))return true;
         return false;
      }

      boolean isEmpty() { return cells.isEmpty() && rejectedRoadCells.isEmpty()
               && rejectedRoadWindows.isEmpty() && rejectedBlocks.isEmpty(); }
       int size() { return cells.size() + rejectedRoadCells.size()
               + rejectedRoadWindows.size() + rejectedBlocks.size(); }
      int dryCellCount() { return cells.size(); }
      int roadWindowCount() { return rejectedRoadWindows.size(); }
       int rejectedRoadCellCount() { return rejectedRoadCells.size(); }
       int rejectedBlockCount() { return rejectedBlocks.size(); }

      // External plans can affect a constrained solve only through road
      // ownership of required dry cells/windows. Rejected-block no-goods are
      // local to the candidate and do not depend on external owners.
      boolean needsExternalOwners() {
         return !cells.isEmpty() || !rejectedRoadWindows.isEmpty();
      }

      long fingerprint() {
         // Order-independent 64-bit fingerprints; HashSet.hashCode() is only
         // 32-bit and can collide for different required coordinate sets.
         long dry=0x243F6A8885A308D3L, windows=0x13198A2E03707344L;
         long roads=0xBE5466CF34E90C6CL, blocks=0x452821E638D01377L;
          for(long value:cells)dry+=mixFingerprint(value ^ 0xA4093822299F31D0L);
          for(long value:rejectedRoadCells)roads+=mixFingerprint(value ^ 0xC0AC29B7C97C50DDL);
          for(long value:rejectedRoadWindows)windows+=mixFingerprint(value ^ 0x082EFA98EC4E6C89L);
          for(RejectedBlock value:rejectedBlocks)blocks+=value.fingerprint();
          return mixFingerprint(dry ^ Long.rotateLeft(roads,11) ^ Long.rotateLeft(windows,23)
                  ^ Long.rotateLeft(blocks,41)
                  ^ ((long)cells.size()<<42)
                  ^ ((long)rejectedRoadCells.size()<<31)
                  ^ ((long)rejectedRoadWindows.size()<<21)
                  ^ rejectedBlocks.size());
      }

      boolean hasRejectedRoadWindow(Sol local, Sol external, RoadCapacity capacity,
                                    int originX, int originZ) {
         for(long packed:rejectedRoadWindows) {
            int x=(int)(packed >> 32), z=(int)packed;
            boolean allRoads=true;
            for(int dx=0;dx<=1 && allRoads;dx++)for(int dz=0;dz<=1;dz++) {
               int lx=x+dx,lz=z+dz,wx=originX+lx,wz=originZ+lz;
               if(!roadInSol(local,lx,lz) && !roadInSol(external,lx,lz)
                       && (capacity==null || !capacity.existingRoadAt(wx,wz))) {
                  allRoads=false;
                  break;
               }
            }
            if(allRoads)return true;
         }
         return false;
      }

      private static boolean roadInSol(Sol sol,int x,int z) {
         if(sol==null)return false;
         java.util.ArrayDeque<Sol> pending=new java.util.ArrayDeque<>();
         pending.push(sol);
         while(!pending.isEmpty()) {
            Sol current=pending.pop();
            for(int[] road:current.streets)if(road[0]==x && road[1]==z)return true;
            for(Sol child:current.children)if(child!=null)pending.push(child);
         }
         return false;
      }

      String firstUnowned(Result result, int originX, int originZ) {
         for (long packed : cells) {
            int lx = (int)(packed >> 32), lz = (int)packed;
            if (lx < 0 || lz < 0 || lx >= result.street.length || lz >= result.street[0].length)
               return "required dry ownership lies outside candidate at "
                       + (originX + lx) + "," + (originZ + lz);
            if (result.street[lx][lz]) continue;
            int wx = originX + lx, wz = originZ + lz;
            boolean inBlock = false;
            for (WorldLayout.Rect r : result.blocks) {
               if (wx >= r.minX && wx <= r.maxX && wz >= r.minZ && wz <= r.maxZ) {
                  inBlock = true;
                  break;
               }
            }
            if (!inBlock)
               return "required dry cell remains unowned after frame allocation at " + wx + "," + wz;
         }
         return null;
      }

      Long firstMissingPotential(Sol local, Sol external, int originX, int originZ) {
         for (long packed : cells) {
            int lx=(int)(packed >> 32), lz=(int)packed;
            int wx=originX+lx, wz=originZ+lz;
            if (!potentialInSol(local,lx,lz,wx,wz)
                    && !potentialInSol(external,lx,lz,wx,wz)) return packed;
         }
         return null;
      }

      RequiredCells forComponent(boolean[][] component,int componentOffX,int componentOffZ,
                                 int originX,int originZ) {
         return forComponent(component,Sol.EMPTY,componentOffX,componentOffZ,originX,originZ);
      }

      RequiredCells forComponent(boolean[][] component, Sol external,
                                 int componentOffX,int componentOffZ,
                                 int originX, int originZ) {
         RequiredCells subset=new RequiredCells();
         // A large immutable sibling/parent plan can be deeply nested. Re-walking
         // that whole tree once per required cell at every recursive component
         // level is quadratic in the number of reused owner nodes. Small plans
         // keep the allocation-free linear path; large plans use a bounded,
         // exact point-query cache on their persistent signatures.
         PlanSignature externalOwners = external == null
                 ? null : external.frozenExternalPlanSignature;
         boolean indexedExternal = externalOwners != null
                 && externalOwners.ownerRecordCount >= 32;
         for(long packed:cells) {
            int lx=(int)(packed >> 32), lz=(int)packed;
            int cx=lx-componentOffX, cz=lz-componentOffZ;
            if(cx<0 || cz<0 || cx>=component.length || cz>=component[0].length
                    || !component[cx][cz]) continue;
            int wx=originX+lx, wz=originZ+lz;
            boolean externalOwns = indexedExternal
                    ? externalOwners.potentiallyOwns(lx,lz,wx,wz,originX,originZ)
                    : potentialInSol(external,lx,lz,wx,wz);
            if(!externalOwns) subset.addLocal(lx,lz);
         }
         for(long packed:rejectedRoadCells) {
             int x=(int)(packed >> 32), z=(int)packed;
             int cx=x-componentOffX, cz=z-componentOffZ;
             // A candidate frame may place this road one cell beyond the
             // connected free component, so propagate no-goods through its
             // complete one-cell frame envelope, not only true mask cells.
             boolean touches=false;
             for(int dx=-1;dx<=1 && !touches;dx++)for(int dz=-1;dz<=1;dz++) {
                int px=cx+dx,pz=cz+dz;
                if(px>=0 && pz>=0 && px<component.length && pz<component[0].length
                        && component[px][pz]) { touches=true; break; }
             }
             if(touches) subset.rejectedRoadCells.add(packed);
          }
          for(long packed:rejectedRoadWindows) {
             int x=(int)(packed >> 32), z=(int)packed;
             boolean touches=false;
            for(int dx=0;dx<=1 && !touches;dx++)for(int dz=0;dz<=1;dz++) {
               int cx=x+dx-componentOffX, cz=z+dz-componentOffZ;
               if(cx>=0 && cz>=0 && cx<component.length && cz<component[0].length
                       && component[cx][cz]) { touches=true; break; }
            }
            if(touches)subset.rejectedRoadWindows.add(packed);
         }
         for(RejectedBlock block:rejectedBlocks) {
            boolean wholeBlockInside=true;
            for(int x=block.minX;x<=block.maxX && wholeBlockInside;x++) {
               for(int z=block.minZ;z<=block.maxZ;z++) {
                  int cx=x-componentOffX, cz=z-componentOffZ;
                  if(cx<0 || cz<0 || cx>=component.length || cz>=component[0].length
                          || !component[cx][cz]) { wholeBlockInside=false; break; }
               }
            }
            if(wholeBlockInside)subset.rejectedBlocks.add(block);
         }
         return subset;
      }

      private static boolean potentialInSol(Sol sol,int lx,int lz,int wx,int wz) {
         if(sol==null)return false;
         java.util.ArrayDeque<Sol> pending=new java.util.ArrayDeque<>();
         pending.push(sol);
         while(!pending.isEmpty()) {
            Sol current=pending.pop();
            for(int[] road:current.streets)
               if(road[0]==lx && road[1]==lz)return true;
            for(WorldLayout.Rect r:current.rects)
               if(wx>=r.minX-1 && wx<=r.maxX+1 && wz>=r.minZ-1 && wz<=r.maxZ+1)
                  return true;
            for(Sol child:current.children)if(child!=null)pending.push(child);
         }
         return false;
      }
   }

   private static final java.util.regex.Pattern DRY_CLOSED_FAILURE =
           java.util.regex.Pattern.compile(
                   "exact carve leaves dry interior unowned closed chunk at (-?\\d+),(-?\\d+)");
   private static final java.util.regex.Pattern ROAD_WINDOW_FAILURE =
           java.util.regex.Pattern.compile(
                   "(?:post-Morphomos plan retains a 2x2 road window|"
                   + "new 2x2 street window itself crosses (?:a domain edge|foreign domain ownership)|"
                   + "new street reservation would create a forbidden 2x2 street window) at (-?\\d+),(-?\\d+)");
   private static final java.util.regex.Pattern REJECTED_ROAD_CELL_FAILURE =
            java.util.regex.Pattern.compile("rejected new road cell at (-?\\d+),(-?\\d+)");
    private static final java.util.regex.Pattern REJECTED_BLOCK_FAILURE =
            java.util.regex.Pattern.compile(
                   "(?:district side has no frame, cannot pave/grow, and cannot shrink legally|"
                   + "district still lacks a full side frame after reservation|"
                   + "district still lacks one of its four road-frame corners|"
                   + "district frame corner is occupied, reserved, or outside its domain|"
                   + "inset would pave a chunk not owned by this district|"
                   + "district rectangle leaves its exact super-cell ownership|"
                   + "district rectangle overlaps another block or street).*?\\["
                   + "(-?\\d+)\\.\\.(-?\\d+),(-?\\d+)\\.\\.(-?\\d+)\\]");

   private static boolean rememberRejectedDryCell(RequiredCells required, String failure,
                                                    int originX, int originZ) {
      if (required == null || failure == null) return false;
      java.util.regex.Matcher matcher = DRY_CLOSED_FAILURE.matcher(failure);
      if (!matcher.find()) return false;
      try {
         int x = Integer.parseInt(matcher.group(1)) - originX;
         int z = Integer.parseInt(matcher.group(2)) - originZ;
         return required.addLocal(x, z);
      } catch (NumberFormatException ignored) {
         return false;
      }
   }

   private static boolean rememberRejectedRoadWindow(RequiredCells required, String failure,
                                                      int originX, int originZ) {
      if (required == null || failure == null) return false;
      java.util.regex.Matcher matcher = ROAD_WINDOW_FAILURE.matcher(failure);
      if (!matcher.find()) return false;
      try {
         int x = Integer.parseInt(matcher.group(1)) - originX;
         int z = Integer.parseInt(matcher.group(2)) - originZ;
         return required.addRejectedWindowLocal(x, z);
      } catch (NumberFormatException ignored) {
         return false;
      }
   }

   private static boolean rememberRejectedRoadCells(RequiredCells required,String failure,
                                                       int originX,int originZ) {
       if (required == null || failure == null) return false;
       java.util.regex.Matcher matcher = REJECTED_ROAD_CELL_FAILURE.matcher(failure);
       boolean changed = false;
       while (matcher.find()) {
          try {
             changed |= required.addRejectedRoadCellLocal(
                     Integer.parseInt(matcher.group(1)) - originX,
                     Integer.parseInt(matcher.group(2)) - originZ);
          } catch (NumberFormatException ignored) { }
       }
       return changed;
    }

    static boolean rememberRejectedBlock(RequiredCells required,String failure,
                                                   int originX,int originZ) {
      if(required==null || failure==null)return false;
      java.util.regex.Matcher matcher=REJECTED_BLOCK_FAILURE.matcher(failure);
      if(!matcher.find())return false;
      try {
         int minX=Integer.parseInt(matcher.group(1))-originX;
         int maxX=Integer.parseInt(matcher.group(2))-originX;
         int minZ=Integer.parseInt(matcher.group(3))-originZ;
         int maxZ=Integer.parseInt(matcher.group(4))-originZ;
         return required.addRejectedBlockLocal(minX,minZ,maxX,maxZ);
      } catch(NumberFormatException ignored) {
         return false;
      }
   }

   /** Whether a perimeter cell can be reserved as a road in the original
    * world plan, before any tentative subdivision commits. It may be a
    * committed road, a cut row from the free region, or explicitly dry
    * unassigned land. Water and protected natural ownership are never free.
    */
   interface RoadCapacity {
      boolean at(int x, int z);
      /** Already-owned roads are reused, never reclassified as streets. */
      default boolean existingRoadAt(int x, int z) { return false; }
      /** A dry-looking cell may still belong to the established shore buffer. */

      /** A residual may be handed to forest only at the domain's genuine outer edge. */

   }

   static volatile String lastFail = "";

   /**
    * @param free    the free chunks of the domain, [x][z], already without the chunks no block can hold (not modified)
    * @param originX world chunk of free[0][..]; originZ likewise
    * @return the carve, or null if no attempt found one
    */
   static Result solve(boolean[][] free, int originX, int originZ, int minBlock, int maxBlock,
                       long seed, int attempts) {
      return solve(free, originX, originZ, minBlock, maxBlock, seed, attempts,
              null, null, 0, new RequiredCells());
   }

   static Result solve(boolean[][] free, int originX, int originZ, int minBlock, int maxBlock,
                       long seed, int attempts, java.util.function.UnaryOperator<Result> accept) {
      return solve(free, originX, originZ, minBlock, maxBlock, seed, attempts,
              accept, null, 0, new RequiredCells());
   }

   static Result solve(boolean[][] free, int originX, int originZ, int minBlock, int maxBlock,
                       long seed, int attempts, java.util.function.UnaryOperator<Result> accept,
                       RoadCapacity capacity) {
      return solve(free, originX, originZ, minBlock, maxBlock, seed, attempts,
              accept, capacity, 0, new RequiredCells());
   }

   static Result solve(boolean[][] free, int originX, int originZ, int minBlock, int maxBlock,
                       long seed, int attempts, java.util.function.UnaryOperator<Result> accept,
                       RoadCapacity capacity, int guideMode) {
      return solve(free, originX, originZ, minBlock, maxBlock, seed, attempts,
              accept, capacity, guideMode, new RequiredCells());
   }

   /**
    * Share dry-cell ownership feedback between the two guided search orders.
    * A cell rejected by complete frame allocation becomes mandatory in the
    * next deterministic carve, so a new attempt cannot repeat that sliver.
    */
   static Result solve(boolean[][] free, int originX, int originZ, int minBlock, int maxBlock,
                       long seed, int attempts, java.util.function.UnaryOperator<Result> accept,
                       RoadCapacity capacity, int guideMode, RequiredCells required) {
      if (required == null) required = new RequiredCells();
      Result exactRectangle = RectangularTiling.solve(free, originX, originZ, minBlock, maxBlock);
      int maxAttempts = attempts;
      final int feedbackLimit = Math.min(24, attempts + 18);
      if (exactRectangle != null && required.containsRejectedBlock(exactRectangle,originX,originZ)) {
         lastFail = "rectangular shortcut reproduced a previously rejected district block";
      } else if (exactRectangle != null) {
         Result accepted = accept == null ? exactRectangle : accept.apply(exactRectangle);
         if (accepted != null) {
            String requiredFailure = required.firstUnowned(accepted, originX, originZ);
            if (requiredFailure == null && !required.containsRejectedBlock(accepted,originX,originZ))
               return accepted;
            lastFail = requiredFailure != null ? requiredFailure
                    : "rectangular fast path retained a rejected district block";
         } else {
            String rejection = CandidateRoadFrames.lastFailure();
            rememberRejectedDryCell(required, rejection, originX, originZ);
            rememberRejectedRoadWindow(required, rejection, originX, originZ);
            rememberRejectedBlock(required,rejection,originX,originZ);
             rememberRejectedRoadCells(required,rejection,originX,originZ);
             lastFail = "rectangular candidate rejected: " + rejection;
         }
      }
      if (!required.isEmpty()) maxAttempts = Math.min(feedbackLimit, attempts + 2);
      for (int attempt = 0; attempt < maxAttempts; attempt++) {
         // Avoid recreating previously rejected raw windows during recursive search.
         // The last two alternatives relax this heuristic and are still judged
         // by the authoritative Morphomos preview, so a different context
         // assignment may legitimately dissolve a window.
         boolean avoidRejectedWindows = attempt < maxAttempts - 2;
         LayoutSearch s = new LayoutSearch(free, originX, originZ, minBlock, maxBlock,
                  new Random(seed + attempt * 83492791L), capacity, guideMode, required,
                  avoidRejectedWindows);
         // Expand the separator horizon progressively across seeded attempts.
         // The bounded retries stay quick; the adaptive exact fallback below
         // still explores the full legal separator set when these passes fail.
         // This avoids paying the full cut-enumeration cost on every feedback retry.
         s.candLimit = Math.min(free.length + free[0].length, 6 + attempt * 6);
         s.allowAbsorb = attempt >= attempts / 2;
         if (s.run()) {
            boolean[][] closed = new boolean[free.length][free[0].length];
            for (int[] e : s.extraClosed) {
               if (!s.street[e[0]][e[1]]) closed[e[0]][e[1]] = true;
            }
            Result candidate = new Result(s.blocks, s.street, closed);
            Result accepted = accept == null ? candidate : accept.apply(candidate);
            String rejection = null;
            if (accepted != null) {
               rejection = required.firstUnowned(accepted, originX, originZ);
               if (rejection == null && required.containsRejectedBlock(accepted,originX,originZ))
                  rejection = "candidate still contains a previously rejected district block"; 
               if (rejection == null) return accepted;
            } else {
               rejection = CandidateRoadFrames.lastFailure();
            }
            if (rejection == null || rejection.isBlank())
               rejection = "candidate could not allocate all four street sides";
            boolean added = rememberRejectedDryCell(required, rejection, originX, originZ);
            added |= rememberRejectedRoadWindow(required, rejection, originX, originZ);
            added |= rememberRejectedBlock(required,rejection,originX,originZ);
             added |= rememberRejectedRoadCells(required,rejection,originX,originZ);
             if (!required.isEmpty() && maxAttempts < feedbackLimit)
               maxAttempts = Math.min(feedbackLimit, maxAttempts + (added ? 2 : 1));
            lastFail = "candidate rejected: " + rejection
                    + " [requiredDryCells=" + required.dryCellCount()
                    + " rejectedRoadWindows=" + required.roadWindowCount()
                    + " rejectedBlocks=" + required.rejectedBlockCount() + "]"
                    + "\\n" + s.searchDiagnostics();
         } else {
            lastFail = s.failNote + "\\n" + s.smallestFail
                    + "\\n" + s.searchDiagnostics();
            if (!required.isEmpty() && maxAttempts < feedbackLimit)
               maxAttempts++;
         }
      }

      // The bounded randomized passes are the fast path. A dense stepped
      // component can still exhaust their per-run node budget even though a
      // valid separator sequence exists. Before WorldLayout considers any
      // Peeler fallback, run an adaptive-depth exact search over every legal
      // separator. This pass does not give up an interior piece as a closed
      // remainder; any outer/shore remainder is still checked by accept().
      final long domainCells = (long) free.length * (long) free[0].length;
      final int deepBudget = (int) Math.min(240000L, Math.max(90000L, domainCells * 3L));
      for (int deepAttempt = 0; deepAttempt < 2; deepAttempt++) {
         // The second pass explores a fresh ownership context. A previously
         // rejected raw window may dissolve under that candidate's final
         // Morphomos zoning; CandidateRoadFrames remains the authoritative
         // final acceptance check.
         boolean avoidRejectedWindows = deepAttempt == 0 && required.roadWindowCount() > 0;
         LayoutSearch deep = new LayoutSearch(free, originX, originZ, minBlock, maxBlock,
                 new Random(seed ^ (0xD1B54A32D192ED03L + deepAttempt * 0x9E3779B97F4A7C15L)),
                 capacity, guideMode, required, avoidRejectedWindows);
         deep.budget = deepBudget;
         deep.candLimit = free.length + free[0].length;
         // Pass zero insists on exact coverage. Pass one may absorb a tiny
         // component, but the same final ownership callback must prove that
         // every closed cell is legitimate shore or genuine domain exterior.
         deep.allowAbsorb = deepAttempt == 1;
         if (!deep.run()) {
            lastFail = "adaptive exact search failed: " + deep.failNote
                    + "\n" + deep.searchDiagnostics();
            continue;
         }

         boolean[][] closed = new boolean[free.length][free[0].length];
         for (int[] e : deep.extraClosed) {
            if (!deep.street[e[0]][e[1]]) closed[e[0]][e[1]] = true;
         }
         Result candidate = new Result(deep.blocks, deep.street, closed);
         Result accepted = accept == null ? candidate : accept.apply(candidate);
         String rejection = null;
         if (accepted != null) {
            rejection = required.firstUnowned(accepted, originX, originZ);
            if (rejection == null && required.containsRejectedBlock(accepted,originX,originZ))
               rejection = "adaptive candidate still contains a previously rejected district block";
            if (rejection == null) return accepted;
         } else {
            rejection = CandidateRoadFrames.lastFailure();
         }
         if (rejection == null || rejection.isBlank())
            rejection = "adaptive exact candidate failed final ownership validation";
         boolean added = rememberRejectedDryCell(required, rejection, originX, originZ);
         added |= rememberRejectedRoadWindow(required, rejection, originX, originZ);
         added |= rememberRejectedBlock(required,rejection,originX,originZ);
          added |= rememberRejectedRoadCells(required,rejection,originX,originZ);
          lastFail = "adaptive exact candidate rejected: " + rejection
                 + " [requiredDryCells=" + required.dryCellCount()
                 + " rejectedRoadWindows=" + required.roadWindowCount()
                 + " rejectedBlocks=" + required.rejectedBlockCount() + "]"
                 + "\n" + deep.searchDiagnostics();
         // Even when the rejection is not expressible as a required-cell
         // or road-window constraint, the second deterministic order is
         // still valuable: it explores a different recursive cut sequence.
      }
      return null;
   }

   /** A connected child component cropped to its own bounds. Offsets are
    * relative to the parent mask and preserve its exact world coordinates.
    */
   static final class Piece {
      final boolean[][] mask;
      final int offsetX, offsetZ;

      Piece(boolean[][] mask, int offsetX, int offsetZ) {
         this.mask = mask;
         this.offsetX = offsetX;
         this.offsetZ = offsetZ;
      }
   }

   static final class Sol {
      static final Sol EMPTY = emptyExternalPlan();
      static final Sol FAILED = new Sol();
      final List<int[]> streets = new ArrayList<int[]>();
      final List<WorldLayout.Rect> rects = new ArrayList<WorldLayout.Rect>();
      final List<int[]> closed = new ArrayList<int[]>();
      final List<Sol> children = new ArrayList<Sol>();
      private PlanSignature frozenExternalPlanSignature;

      private static Sol emptyExternalPlan() {
         Sol empty = new Sol();
         empty.freezeExternalPlan();
         return empty;
      }

      /**
       * Freeze an owner snapshot once, after its streets and sibling plans are
       * assembled. Memo lookups then compare a cached structural key instead
       * of recursively traversing the same external plan on every node.
       */
      void freezeExternalPlan() {
         if (frozenExternalPlanSignature == null) {
            frozenExternalPlanSignature = PlanSignature.from(this);
         }
      }

      PlanSignature externalPlanSignature() {
         if (frozenExternalPlanSignature == null) {
            throw new IllegalStateException("External owner snapshot must be frozen before memoization");
         }
         return frozenExternalPlanSignature;
      }

      static Sol block(WorldLayout.Rect r) {
         Sol s = new Sol();
         s.rects.add(r);
         return s;
      }

      void apply(LayoutSearch c) {
         java.util.ArrayDeque<Sol> pending=new java.util.ArrayDeque<>();
         pending.push(this);
         while(!pending.isEmpty()) {
            Sol current=pending.pop();
            for(int[] st:current.streets)c.street[st[0]][st[1]]=true;
            c.blocks.addAll(current.rects);
            c.extraClosed.addAll(current.closed);
            for(int i=current.children.size()-1;i>=0;i--) {
               Sol child=current.children.get(i);
               if(child!=null)pending.push(child);
            }
         }
      }
   }

   /** Exact key for one external-owner point query, including its world origin. */
   static final class OwnerQuery {
      final long localCoordinate;
      final int originX, originZ;

      OwnerQuery(long localCoordinate, int originX, int originZ) {
         this.localCoordinate = localCoordinate;
         this.originX = originX;
         this.originZ = originZ;
      }

      @Override public boolean equals(Object other) {
         if (this == other) return true;
         if (!(other instanceof OwnerQuery)) return false;
         OwnerQuery that = (OwnerQuery) other;
         return localCoordinate == that.localCoordinate
                 && originX == that.originX && originZ == that.originZ;
      }

      @Override public int hashCode() {
         int hash = Long.hashCode(localCoordinate);
         hash = 31 * hash + originX;
         return 31 * hash + originZ;
      }
   }

   /**
    * Immutable, exact description of the external owners relevant to a
    * constrained carve. Roads and rectangles are canonicalized as sets:
    * RequiredCells queries only ask whether a road cell or a rectangle's
    * one-cell envelope owns a coordinate. Closed cells and tree shape do not
    * affect those queries.
    *
    * The signature is computed iteratively and cached on a frozen Sol
    * snapshot. Equality compares the complete canonical arrays, so hash
    * collisions cannot cause cross-context memo reuse.
    */
   /**
    * Cached persistent ownership-tree signature. Each Sol stores only its
    * own road/rectangle records plus references to its already-frozen child
    * signatures. A new parent/sibling context therefore composes in O(local
    * records + child count), instead of copying every road and rectangle in
    * the complete external plan at each recursive memo lookup.
    *
    * Tree equality is exact and iterative for regression diagnostics. Memo
    * keys use OwnerProjection below, which keeps only the exact owner answers
    * observed by the current RequiredCells predicates and is independent of
    * unrelated tree grouping.
    */
   static final class PlanSignature {
      static final PlanSignature EMPTY =
              new PlanSignature(new long[0], new RectSignature[0], new PlanSignature[0]);
      private final long[] roads;
      private final RectSignature[] blocks;
      private final PlanSignature[] children;
      private final int hash;
      final int ownerRecordCount;
      private final boolean cachePotentialQueries;
      private transient Map<OwnerQuery, Boolean> potentialCache;
      private transient int potentialCacheHits;

      private PlanSignature(long[] roads, RectSignature[] blocks, PlanSignature[] children) {
         this.roads = roads;
         this.blocks = blocks;
         this.children = children;
         long ownerCount = (long)roads.length + blocks.length;
         for (PlanSignature child : children) ownerCount += child.ownerRecordCount;
         this.ownerRecordCount = ownerCount >= Integer.MAX_VALUE
                 ? Integer.MAX_VALUE : (int)ownerCount;
         this.cachePotentialQueries = children.length != 0
                 || roads.length + blocks.length >= 16;
         int h = 31 * java.util.Arrays.hashCode(roads) + java.util.Arrays.hashCode(blocks);
         h = 31 * h + java.util.Arrays.hashCode(children);
         this.hash = h;
      }

      private static final class PotentialFrame {
         final PlanSignature node;
         final PotentialFrame parent;
         int nextChild;
         boolean checkedOwn;

         PotentialFrame(PlanSignature node, PotentialFrame parent) {
            this.node = node;
            this.parent = parent;
         }
      }

      private synchronized Boolean cachedPotential(OwnerQuery query) {
         if (this.potentialCache == null) return null;
         Boolean value = this.potentialCache.get(query);
         if (value != null) this.potentialCacheHits++;
         return value;
      }

      private synchronized void rememberPotential(OwnerQuery query, boolean value) {
         if (!this.cachePotentialQueries) return;
         if (this.potentialCache == null) {
            this.potentialCache =
                    new java.util.LinkedHashMap<OwnerQuery, Boolean>(16, 0.75f, true) {
                       @Override protected boolean removeEldestEntry(
                               Map.Entry<OwnerQuery, Boolean> eldest) {
                          return size() > 128;
                       }
                    };
         }
         this.potentialCache.put(query, value);
      }

      private boolean directlyOwns(long localCoordinate, int worldX, int worldZ) {
         if (java.util.Arrays.binarySearch(this.roads, localCoordinate) >= 0) return true;
         for (RectSignature block : this.blocks) {
            if (worldX >= block.minX - 1 && worldX <= block.maxX + 1
                    && worldZ >= block.minZ - 1 && worldZ <= block.maxZ + 1) return true;
         }
         return false;
      }

      /**
       * Test the exact road-cell / expanded-block-envelope ownership predicate.
       * Results are cached on immutable plan subtrees, so a new parent/sibling
       * signature can reuse the previous external root's answer instead of
       * rescanning all descendants.
       */
      boolean potentiallyOwns(int localX, int localZ, int worldX, int worldZ,
                               int originX, int originZ) {
         OwnerQuery query = new OwnerQuery(packCoordinate(localX, localZ), originX, originZ);
         java.util.ArrayDeque<PotentialFrame> pending = new java.util.ArrayDeque<>();
         pending.push(new PotentialFrame(this, null));
         while (!pending.isEmpty()) {
            PotentialFrame frame = pending.peek();
            Boolean cached = frame.node.cachedPotential(query);
            if (cached != null) {
               pending.pop();
               if (cached) {
                  for (PotentialFrame parent = frame.parent; parent != null; parent = parent.parent)
                     parent.node.rememberPotential(query, true);
                  return true;
               }
               continue;
            }
            if (!frame.checkedOwn) {
               frame.checkedOwn = true;
               if (frame.node.directlyOwns(query.localCoordinate, worldX, worldZ)) {
                  for (PotentialFrame parent = frame; parent != null; parent = parent.parent)
                     parent.node.rememberPotential(query, true);
                  return true;
               }
            }
            if (frame.nextChild < frame.node.children.length) {
               PlanSignature child = frame.node.children[frame.nextChild++];
               if (child != EMPTY) pending.push(new PotentialFrame(child, frame));
            } else {
               frame.node.rememberPotential(query, false);
               pending.pop();
            }
         }
         return false;
      }

      int potentialCacheSize() {
         return this.potentialCache == null ? 0 : this.potentialCache.size();
      }

      int potentialCacheHits() { return this.potentialCacheHits; }

      private static final class Frame {
         final Sol node;
         final boolean expanded;
         Frame(Sol node, boolean expanded) {
            this.node = node;
            this.expanded = expanded;
         }
      }

      private static final class Pair {
         final PlanSignature left, right;
         Pair(PlanSignature left, PlanSignature right) {
            this.left = left;
            this.right = right;
         }
      }

      static PlanSignature from(Sol root) {
         if (root == null) return EMPTY;
         if (root.frozenExternalPlanSignature != null) return root.frozenExternalPlanSignature;

         java.util.ArrayDeque<Frame> pending = new java.util.ArrayDeque<>();
         java.util.IdentityHashMap<Sol, Boolean> scheduled = new java.util.IdentityHashMap<>();
         pending.push(new Frame(root, false));
         scheduled.put(root, Boolean.TRUE);

         // Iterative post-order freeze. Completed child plans are immutable,
         // so their signatures are reused by reference in every parent.
         while (!pending.isEmpty()) {
            Frame frame = pending.pop();
            Sol node = frame.node;
            if (node.frozenExternalPlanSignature != null) continue;
            if (!frame.expanded) {
               pending.push(new Frame(node, true));
               for (int i = node.children.size() - 1; i >= 0; i--) {
                  Sol child = node.children.get(i);
                  if (child != null && child.frozenExternalPlanSignature == null
                          && !scheduled.containsKey(child)) {
                     scheduled.put(child, Boolean.TRUE);
                     pending.push(new Frame(child, false));
                  }
               }
               continue;
            }

            long[] roads = new long[node.streets.size()];
            int roadCount = 0;
            for (int[] road : node.streets) {
               roads[roadCount++] = ((long) road[0] << 32) ^ (road[1] & 0xffffffffL);
            }
            java.util.Arrays.sort(roads);
            roadCount = unique(roads, roadCount);
            if (roadCount != roads.length) roads = java.util.Arrays.copyOf(roads, roadCount);

            RectSignature[] blocks = new RectSignature[node.rects.size()];
            for (int i = 0; i < node.rects.size(); i++) {
               WorldLayout.Rect rect = node.rects.get(i);
               blocks[i] = new RectSignature(rect.minX, rect.minZ, rect.maxX, rect.maxZ);
            }
            java.util.Arrays.sort(blocks);
            int blockCount = unique(blocks);
            if (blockCount != blocks.length) blocks = java.util.Arrays.copyOf(blocks, blockCount);

            PlanSignature[] children = new PlanSignature[node.children.size()];
            int childCount = 0;
            for (Sol child : node.children) {
               if (child == null) continue;
               PlanSignature signature = child.frozenExternalPlanSignature;
               if (signature == null) {
                  throw new IllegalStateException("Candidate child signature was not frozen before its parent");
               }
               children[childCount++] = signature;
            }
            if (childCount != children.length) children = java.util.Arrays.copyOf(children, childCount);

            // No ownership records and no owned descendants is the canonical empty plan.
            boolean empty = roads.length == 0 && blocks.length == 0;
            if (empty) {
               for (PlanSignature child : children) {
                  if (child != EMPTY) { empty = false; break; }
               }
            }
            node.frozenExternalPlanSignature = empty
                    ? EMPTY : new PlanSignature(roads, blocks, children);
         }
         return root.frozenExternalPlanSignature;
      }

      private static int unique(long[] values, int length) {
         if (length == 0) return 0;
         int write = 1;
         for (int read = 1; read < length; read++) {
            if (values[read] != values[write - 1]) values[write++] = values[read];
         }
         return write;
      }

      private static int unique(RectSignature[] values) {
         if (values.length == 0) return 0;
         int write = 1;
         for (int read = 1; read < values.length; read++) {
            if (!values[read].equals(values[write - 1])) values[write++] = values[read];
         }
         return write;
      }

      @Override public boolean equals(Object other) {
         if (this == other) return true;
         if (!(other instanceof PlanSignature)) return false;
         java.util.ArrayDeque<Pair> pending = new java.util.ArrayDeque<>();
         pending.push(new Pair(this, (PlanSignature) other));
         while (!pending.isEmpty()) {
            Pair pair = pending.pop();
            PlanSignature left = pair.left, right = pair.right;
            if (left == right) continue;
            if (left.hash != right.hash
                    || !java.util.Arrays.equals(left.roads, right.roads)
                    || !java.util.Arrays.equals(left.blocks, right.blocks)
                    || left.children.length != right.children.length) return false;
            for (int i = left.children.length - 1; i >= 0; i--) {
               pending.push(new Pair(left.children[i], right.children[i]));
            }
         }
         return true;
      }

      /**
       * Project this immutable owner tree onto only the queries that can
       * affect the current constrained carve. The cache is keyed by exact
       * RequiredSignature, including the world origin used for rectangle
       * envelope checks.
       */
      // Child searches can alternate among a handful of exact requirement
      // projections. Keep a small access-ordered cache to preserve those hits,
      // while bounding retained history independently of search depth.
      private final Map<RequiredSignature, OwnerProjection> projectionCache =
              new java.util.LinkedHashMap<RequiredSignature, OwnerProjection>(16, 0.75f, true) {
                 @Override
                 protected boolean removeEldestEntry(Map.Entry<RequiredSignature, OwnerProjection> eldest) {
                    return size() > 16;
                 }
              };

      synchronized OwnerProjection projection(RequiredSignature required) {
         OwnerProjection cached = projectionCache.get(required);
         if (cached != null) return cached;
         OwnerProjection projected = OwnerProjection.from(this, required);
         projectionCache.put(required, projected);
         return projected;
      }

      @Override public int hashCode() {
         return hash;
      }
   }

   /** Exact, immutable constraints that affect one recursive carve. */
   static final class RequiredSignature {
      static final RequiredSignature EMPTY =
               new RequiredSignature(0, 0, new long[0], new long[0], new long[0], new RectSignature[0]);
       final int originX, originZ;
       final long[] dryCells, rejectedRoadCells, roadWindows;
       final RectSignature[] rejectedBlocks;
       private final int hash;

       RequiredSignature(int originX, int originZ, long[] dryCells, long[] rejectedRoadCells,
                         long[] roadWindows, RectSignature[] rejectedBlocks) {
          this.originX = originX;
          this.originZ = originZ;
          this.dryCells = dryCells;
          this.rejectedRoadCells = rejectedRoadCells;
          this.roadWindows = roadWindows;
          this.rejectedBlocks = rejectedBlocks;
          int h = 31 * Integer.hashCode(originX) + Integer.hashCode(originZ);
          h = 31 * h + java.util.Arrays.hashCode(dryCells);
          h = 31 * h + java.util.Arrays.hashCode(rejectedRoadCells);
          h = 31 * h + java.util.Arrays.hashCode(roadWindows);
          h = 31 * h + java.util.Arrays.hashCode(rejectedBlocks);
          this.hash = h;
       }

      @Override public boolean equals(Object other) {
         if (this == other) return true;
         if (!(other instanceof RequiredSignature)) return false;
         RequiredSignature that = (RequiredSignature) other;
         return originX == that.originX && originZ == that.originZ
                 && java.util.Arrays.equals(dryCells, that.dryCells)
                  && java.util.Arrays.equals(rejectedRoadCells, that.rejectedRoadCells)
                  && java.util.Arrays.equals(roadWindows, that.roadWindows)
                  && java.util.Arrays.equals(rejectedBlocks, that.rejectedBlocks);
      }

      @Override public int hashCode() { return hash; }
   }

   /**
    * Exact projection of external owners onto RequiredCells' queries.
    * dryPotential[i] is whether an external road or expanded block envelope
    * could own dryCells[i]. roadWindowMasks[i] records the four external road
    * bits for the corresponding rejected 2x2 window. No unrelated owner data
    * is included, because it cannot affect this constrained solve.
    */
   static final class OwnerProjection {
      static final OwnerProjection EMPTY = new OwnerProjection(new boolean[0], new int[0]);
      final boolean[] dryPotential;
      final int[] roadWindowMasks;
      private final int hash;

      OwnerProjection(boolean[] dryPotential, int[] roadWindowMasks) {
         this.dryPotential = dryPotential;
         this.roadWindowMasks = roadWindowMasks;
         this.hash = 31 * java.util.Arrays.hashCode(dryPotential)
                 + java.util.Arrays.hashCode(roadWindowMasks);
      }

      private static int indexFor(java.util.Map<Long, Integer> indices, long coordinate) {
         Integer found = indices.get(coordinate);
         if (found != null) return found;
         int next = indices.size();
         indices.put(coordinate, next);
         return next;
      }

      static OwnerProjection from(PlanSignature external, RequiredSignature required) {
         if (required.dryCells.length == 0 && required.roadWindows.length == 0) return EMPTY;

         java.util.Map<Long, Integer> positionIndices = new java.util.HashMap<>();
         int[] dryPositionIndices = new int[required.dryCells.length];
         for (int i = 0; i < required.dryCells.length; i++) {
            dryPositionIndices[i] = indexFor(positionIndices, required.dryCells[i]);
         }
         int[][] windowPositionIndices = new int[required.roadWindows.length][4];
         for (int i = 0; i < required.roadWindows.length; i++) {
            int x = (int)(required.roadWindows[i] >> 32);
            int z = (int)required.roadWindows[i];
            windowPositionIndices[i][0] = indexFor(positionIndices, packCoordinate(x, z));
            windowPositionIndices[i][1] = indexFor(positionIndices, packCoordinate(x + 1, z));
            windowPositionIndices[i][2] = indexFor(positionIndices, packCoordinate(x, z + 1));
            windowPositionIndices[i][3] = indexFor(positionIndices, packCoordinate(x + 1, z + 1));
         }

         boolean[] roadOwned = new boolean[positionIndices.size()];
         boolean[] blockPotential = new boolean[required.dryCells.length];
         if (external != null && external != PlanSignature.EMPTY) {
            java.util.ArrayDeque<PlanSignature> pending = new java.util.ArrayDeque<>();
            pending.push(external);
            while (!pending.isEmpty()) {
               PlanSignature current = pending.pop();
               for (long road : current.roads) {
                  Integer index = positionIndices.get(road);
                  if (index != null) roadOwned[index] = true;
               }
               if (required.dryCells.length != 0) {
                  for (RectSignature block : current.blocks) {
                     for (int i = 0; i < required.dryCells.length; i++) {
                        int wx = required.originX + (int)(required.dryCells[i] >> 32);
                        int wz = required.originZ + (int)required.dryCells[i];
                        if (wx >= block.minX - 1 && wx <= block.maxX + 1
                                && wz >= block.minZ - 1 && wz <= block.maxZ + 1) {
                           // A rectangle envelope is another way to potentially own
                           // a required dry cell; it does not contribute road bits.
                           blockPotential[i] = true;
                        }
                     }
                  }
               }
               for (int i = current.children.length - 1; i >= 0; i--) {
                  PlanSignature child = current.children[i];
                  if (child != PlanSignature.EMPTY) pending.push(child);
               }
            }
         }

         boolean[] dryPotential = new boolean[required.dryCells.length];
         for (int i = 0; i < dryPotential.length; i++)
            dryPotential[i] = roadOwned[dryPositionIndices[i]] || blockPotential[i];
         int[] windowMasks = new int[required.roadWindows.length];
         for (int i = 0; i < windowMasks.length; i++) {
            int mask = 0;
            for (int bit = 0; bit < 4; bit++)
               if (roadOwned[windowPositionIndices[i][bit]]) mask |= (1 << bit);
            windowMasks[i] = mask;
         }
         return new OwnerProjection(dryPotential, windowMasks);
      }

      @Override public boolean equals(Object other) {
         if (this == other) return true;
         if (!(other instanceof OwnerProjection)) return false;
         OwnerProjection that = (OwnerProjection) other;
         return java.util.Arrays.equals(dryPotential, that.dryPotential)
                 && java.util.Arrays.equals(roadWindowMasks, that.roadWindowMasks);
      }

      @Override public int hashCode() { return hash; }
   }

   private static long packCoordinate(int x, int z) {
      return ((long)x << 32) ^ (z & 0xffffffffL);
   }

   private static final class RectSignature implements Comparable<RectSignature> {
      private final int minX, minZ, maxX, maxZ;

      private RectSignature(int minX, int minZ, int maxX, int maxZ) {
         this.minX = minX;
         this.minZ = minZ;
         this.maxX = maxX;
         this.maxZ = maxZ;
      }

      @Override public int compareTo(RectSignature other) {
         int c = Integer.compare(minX, other.minX);
         if (c != 0) return c;
         c = Integer.compare(minZ, other.minZ);
         if (c != 0) return c;
         c = Integer.compare(maxX, other.maxX);
         return c != 0 ? c : Integer.compare(maxZ, other.maxZ);
      }

      @Override public boolean equals(Object other) {
         if (this == other) return true;
         if (!(other instanceof RectSignature)) return false;
         RectSignature that = (RectSignature) other;
         return minX == that.minX && minZ == that.minZ
                 && maxX == that.maxX && maxZ == that.maxZ;
      }

      @Override public int hashCode() {
         int h = minX;
         h = 31 * h + minZ;
         h = 31 * h + maxX;
         return 31 * h + maxZ;
      }
   }

   /** Exact memo key over the local carve, constraints and observed external owners. */
   static final class MemoKey {
      private final long carveKey;
      private final RequiredSignature required;
      private final OwnerProjection externalOwners;

      MemoKey(long carveKey, RequiredSignature required, OwnerProjection externalOwners) {
         this.carveKey = carveKey;
         this.required = required == null ? RequiredSignature.EMPTY : required;
         this.externalOwners = externalOwners == null ? OwnerProjection.EMPTY : externalOwners;
      }

      @Override public boolean equals(Object other) {
         if (this == other) return true;
         if (!(other instanceof MemoKey)) return false;
         MemoKey that = (MemoKey) other;
         return carveKey == that.carveKey
                 && required.equals(that.required)
                 && externalOwners.equals(that.externalOwners);
      }

      @Override public int hashCode() {
         int h = Long.hashCode(carveKey);
         h = 31 * h + required.hashCode();
         return 31 * h + externalOwners.hashCode();
      }
   }

   private final boolean[][] free;
   private final RoadCapacity capacity;
   private final int guideMode;
   private final RequiredCells requiredCells;
   private RequiredCells activeRequiredCells = new RequiredCells();
   private Sol requiredExternalPlan = Sol.EMPTY;
   private final int originX, originZ, minBlock, maxBlock;
   private final long salt;
   private final boolean[][] street;
    private final int[][] roadCoordinates;
    private final List<WorldLayout.Rect> blocks = new ArrayList<WorldLayout.Rect>();
   private final List<int[]> extraClosed = new ArrayList<int[]>();
   private final Map<MemoKey, Sol> memo = new HashMap<MemoKey, Sol>();
   private int budget = 20000;
   private int candLimit = 6;
   private boolean allowAbsorb = false;
   private int smallestFailArea = -1;
   private String smallestFail = "", failNote = "";
   private int pieceCalls, memoHits, budgetExhaustions;
   private int memoPeakSize;

   private void remember(MemoKey key, Sol solution) {
      this.memo.put(key, solution);
      if (this.memo.size() > this.memoPeakSize) this.memoPeakSize = this.memo.size();
   }
   private int cutsTried, cutsWithRoadCells, cutsThatSplit;
   private int childFailures, compatibilityRejections;
   private int frameRingRejections, rectangularTilingRejections;
   private final boolean avoidRejectedRoadWindows;
private LayoutSearch(boolean[][] free, int originX, int originZ, int minBlock, int maxBlock,
                         Random r, RoadCapacity capacity, int guideMode, RequiredCells requiredCells,
                         boolean avoidRejectedRoadWindows) {
       this.capacity = capacity;
       this.avoidRejectedRoadWindows = avoidRejectedRoadWindows;
      this.guideMode = guideMode;
      this.requiredCells = requiredCells;
      this.free = free;
       this.roadCoordinates = new int[Math.multiplyExact(free.length, free[0].length)][];
       this.originX = originX;
      this.originZ = originZ;
      this.minBlock = minBlock;
      this.maxBlock = maxBlock;
      this.salt = r.nextLong();
      this.street = new boolean[free.length][free[0].length];
    }

    private int[] roadCoordinate(int x, int z) {
       if (x < 0 || z < 0 || x >= free.length || z >= free[0].length) return new int[]{x, z};
       int index = x * free[0].length + z;
       int[] coordinate = roadCoordinates[index];
       if (coordinate == null) {
          coordinate = new int[]{x, z};
          roadCoordinates[index] = coordinate;
       }
       return coordinate;
    }

   private String searchDiagnostics() {
      return "calls=" + pieceCalls
              + " memoHits=" + memoHits
              + " memoSize=" + memo.size()
              + " memoPeak=" + memoPeakSize
              + " budgetExhaustions=" + budgetExhaustions
              + " budgetRemaining=" + budget
              + " cutsTried=" + cutsTried
              + " cutsWithRoadCells=" + cutsWithRoadCells
              + " cutsThatSplit=" + cutsThatSplit
              + " childFailures=" + childFailures
              + " compatibilityRejections=" + compatibilityRejections
              + " frameRingRejections=" + frameRingRejections
              + " rectangularTilingRejections=" + rectangularTilingRejections;
   }

   private boolean run() {
      int W=free.length,H=free[0].length;
      boolean[][] seen=new boolean[W][H];
      int[] componentQueue = new int[Math.multiplyExact(W, H)];
      List<Piece> components=new ArrayList<>();
      List<Sol> solutions=new ArrayList<>();

      for(int x=0;x<W;x++)for(int z=0;z<H;z++) {
         if(!free[x][z] || seen[x][z])continue;
         Piece componentPiece = floodCrop(free, seen, x, z, W, H, componentQueue);
         Sol solution = solveCroppedPiece(
                 componentPiece.mask, componentPiece.offsetX, componentPiece.offsetZ, false);
         if(solution==null) {
            failNote=(budget<0?"search budget exhausted":"no cut found")
                    +" in the piece at "+(originX+x)+","+(originZ+z);
            return false;
         }
         components.add(componentPiece);
         solutions.add(solution);
      }

      Sol domainPlan=combineSolutions(solutions);
      // When final frame allocation rejects a dry cell, use that cell to
      // backtrack the DFS of its own component. Other components remain
      // available as external frame owners, including diagonal corners.
      // Each distinct rejected rectangle is a separate no-good. A small
      // fixed multiplier of component count can stop after only two retries
      // in one complex component, leaving another rejected leaf in the plan.
      // Scale with actual feedback while keeping the repair pass bounded.
      int repairs=0, repairLimit=Math.max(4,Math.min(64,requiredCells.size()+2));
      boolean changed=true;
      while(changed && repairs<repairLimit) {
         changed=false;
         for(int componentIndex=0;componentIndex<components.size();componentIndex++) {
            Sol external=new Sol();
            for(int i=0;i<solutions.size();i++)
               if(i!=componentIndex)external.children.add(solutions.get(i));
            external.freezeExternalPlan();
            Piece componentPiece = components.get(componentIndex);
             RequiredCells local=requiredCells.forComponent(componentPiece.mask,external,
                     componentPiece.offsetX,componentPiece.offsetZ,originX,originZ);
            if(local.isEmpty())continue;
            // If the current component already supplies every required frame,
            // it does not need to be re-solved.
            boolean hasRejectedBlock=local.containsRejectedBlock(
                    solutions.get(componentIndex),originX,originZ);
            if(local.firstMissingPotential(solutions.get(componentIndex),Sol.EMPTY,
                     originX,originZ)==null
                     && (!avoidRejectedRoadWindows || !local.hasRejectedRoadWindow(
                             solutions.get(componentIndex),external,capacity,originX,originZ))
                     && !hasRejectedBlock
                      && !local.containsRejectedRoadCell(solutions.get(componentIndex)))continue;

             activeRequiredCells=local;
             requiredExternalPlan=external;
             memo.clear();
             Sol alternative=solveCroppedPiece(componentPiece.mask,
                     componentPiece.offsetX,componentPiece.offsetZ,true);
            activeRequiredCells=new RequiredCells();
            requiredExternalPlan=Sol.EMPTY;
            if(alternative==null) {
               failNote="no alternate cut can frame rejected dry cells in component "
                       +componentIndex+" [roadCellNoGoods="+local.rejectedRoadCellCount()
                       +", roadWindowNoGoods="+local.roadWindowCount()
                       +", rejectedBlocks="+local.rejectedBlockCount()+"]; "+searchDiagnostics();
               return false;
            }
            solutions.set(componentIndex,alternative);
            domainPlan=combineSolutions(solutions);
            changed=true;
            repairs++;
            if(repairs>=repairLimit)break;
         }
      }

      Long missing=requiredCells.firstMissingPotential(domainPlan,Sol.EMPTY,originX,originZ);
      if(missing!=null) {
         int lx=(int)(missing >> 32),lz=(int)(long)missing;
         failNote="domain-wide required-cell ownership incomplete at "
                 +(originX+lx)+","+(originZ+lz);
         return false;
      }
      domainPlan.apply(this);
      return true;
   }

   private static Sol combineSolutions(List<Sol> solutions) {
      Sol combined=new Sol();
      combined.children.addAll(solutions);
      return combined;
   }

   /**
    * Convert the temporary full-parent flood mask into a compact connected
    * piece. Recursive DFS frames retain their pending sibling components;
    * storing each as W×H caused quadratic peak memory on large three-cluster
    * domains. Cropping is exact and carries the origin back to the parent.
    */
   static Piece cropComponent(boolean[][] component) {
      int minX = component.length, maxX = -1;
      int minZ = component[0].length, maxZ = -1;
      for (int x = 0; x < component.length; x++) {
         for (int z = 0; z < component[x].length; z++) {
            if (!component[x][z]) continue;
            if (x < minX) minX = x;
            if (x > maxX) maxX = x;
            if (z < minZ) minZ = z;
            if (z > maxZ) maxZ = z;
         }
      }
      if (maxX < 0) return new Piece(new boolean[0][0], 0, 0);
      int width = maxX - minX + 1, height = maxZ - minZ + 1;
      // Store the one-cell false border required by LayoutSearch itself.
      // The child can now enter solve() directly without a second copy.
      boolean[][] padded = new boolean[width + 2][height + 2];
      for (int x = 0; x < width; x++) {
         System.arraycopy(component[minX + x], minZ, padded[x + 1], 1, height);
      }
      return new Piece(padded, minX - 1, minZ - 1);
   }

   static Piece floodCrop(boolean[][] src, boolean[][] seen, int sx, int sz,
                           int width, int height, int[] queue) {
      if (sx < 0 || sz < 0 || sx >= width || sz >= height
              || !src[sx][sz] || seen[sx][sz])
         throw new IllegalArgumentException("floodCrop requires an unseen active start cell");
      if (queue.length < Math.multiplyExact(width, height))
         throw new IllegalArgumentException("floodCrop queue is smaller than the source grid");

      // The reusable flat queue is also the complete visited-cell list.
      // This avoids a W×H boolean part mask and a fresh W×H stack allocation
      // for every connected child generated by every candidate cut.
      int head = 0, tail = 0;
      int minX = sx, maxX = sx, minZ = sz, maxZ = sz;
      seen[sx][sz] = true;
      queue[tail++] = sx * height + sz;
      while (head < tail) {
         int coordinate = queue[head++];
         int x = coordinate / height, z = coordinate % height;
         if (x > 0 && src[x - 1][z] && !seen[x - 1][z]) {
            seen[x - 1][z] = true;
            queue[tail++] = (x - 1) * height + z;
            minX = Math.min(minX, x - 1); maxX = Math.max(maxX, x - 1);
         }
         if (x + 1 < width && src[x + 1][z] && !seen[x + 1][z]) {
            seen[x + 1][z] = true;
            queue[tail++] = (x + 1) * height + z;
            minX = Math.min(minX, x + 1); maxX = Math.max(maxX, x + 1);
         }
         if (z > 0 && src[x][z - 1] && !seen[x][z - 1]) {
            seen[x][z - 1] = true;
            queue[tail++] = x * height + z - 1;
            minZ = Math.min(minZ, z - 1); maxZ = Math.max(maxZ, z - 1);
         }
         if (z + 1 < height && src[x][z + 1] && !seen[x][z + 1]) {
            seen[x][z + 1] = true;
            queue[tail++] = x * height + z + 1;
            minZ = Math.min(minZ, z + 1); maxZ = Math.max(maxZ, z + 1);
         }
      }

      int cropWidth = maxX - minX + 1, cropHeight = maxZ - minZ + 1;
      boolean[][] padded = new boolean[cropWidth + 2][cropHeight + 2];
      for (int i = 0; i < tail; i++) {
         int coordinate = queue[i];
         int x = coordinate / height, z = coordinate % height;
         padded[x - minX + 1][z - minZ + 1] = true;
      }
      return new Piece(padded, minX - 1, minZ - 1);
   }

   /** Crops a mask to its bounding box (plus a one-cell border of false) and solves that. */
   private Sol solvePiece(boolean[][] m, int offX, int offZ) {
      return solvePiece(m,offX,offZ,false);
   }

   private Sol solvePiece(boolean[][] m, int offX, int offZ, boolean root) {
       int W = m.length, H = m[0].length;
      int x0 = W, x1 = -1, z0 = H, z1 = -1;
      for (int x = 0; x < W; x++) {
         for (int z = 0; z < H; z++) {
            if (m[x][z]) {
               if (x < x0) x0 = x;
               if (x > x1) x1 = x;
               if (z < z0) z0 = z;
               if (z > z1) z1 = z;
            }
         }
      }
      if (x1 < 0) {
         return Sol.EMPTY;
      }
      boolean[][] c = new boolean[x1 - x0 + 3][z1 - z0 + 3];
      for (int x = x0; x <= x1; x++) {
         System.arraycopy(m[x], z0, c[x - x0 + 1], 1, z1 - z0 + 1);
      }
      Sol solved = solve(c, offX + x0 - 1, offZ + z0 - 1, root);
      // Once a subpiece returns, its candidate tree is immutable. Cache its
      // exact ownership signature now so parent/sibling snapshots can compose
      // it without walking the same completed subtree repeatedly.
      if (solved != null) solved.freezeExternalPlan();
      return solved;
    }

   /**
    * Solve a cropped component that already carries its required one-cell
    * false border. Its offset is the source crop's top-left minus that border,
    * so solve() observes the exact same world coordinates as solvePiece().
    */
   private Sol solveCroppedPiece(boolean[][] padded, int offX, int offZ, boolean root) {
      if (padded.length < 3 || padded[0].length < 3) return Sol.EMPTY;
      Sol solved = solve(padded, offX, offZ, root);
      if (solved != null) solved.freezeExternalPlan();
      return solved;
   }

   /** Carve one connected set of free chunks (a mask over the domain's grid, offset by offX/offZ). */
    private Sol solve(boolean[][] m, int offX, int offZ) {
      return solve(m,offX,offZ,false);
   }

   private Sol solve(boolean[][] m, int offX, int offZ, boolean root) {
       pieceCalls++;
       int W = m.length, H = m[0].length;
      int x0 = W, x1 = -1, z0 = H, z1 = -1, area = 0;
      for (int x = 0; x < W; x++) {
         for (int z = 0; z < H; z++) {
            if (m[x][z]) {
               area++;
               if (x < x0) x0 = x;
               if (x > x1) x1 = x;
               if (z < z0) z0 = z;
               if (z > z1) z1 = z;
            }
         }
      }
      if (area == 0) {
         return Sol.EMPTY;
      }
      int w = x1 - x0 + 1, h = z1 - z0 + 1;
      boolean rect = area == w * h;
      // A piece is solved once: its answer depends only on its own shape and place, so it is remembered, and the
      // random stream it draws from is its own, not whatever the search happened to have drawn before it.
      long key = 0x9E3779B97F4A7C15L * (offX + x0 + 1) ^ 0xC2B2AE3D27D4EB4FL * (offZ + z0 + 1) ^ 0x165667B19E3779F9L * w ^ 0x27D4EB2F165667C5L * h;
       // A constrained subpiece is not interchangeable with the same shape
       // solved for a different set of mandatory frontage cells.
       key = (key ^ activeRequiredCells.fingerprint()) * 0x100000001B3L;
       // External parent/sibling frame owners change which constrained
       // solutions are valid, even when the child shape and local requirements
       // are identical. Their cached structural signature is included below;
       // it is exact without recursively walking the same tree per memo lookup.
       key = (key ^ (root ? 0x51ED2705L : 0L)) * 0x100000001B3L;
       key = (key ^ (allowAbsorb ? 0x2C9277B5L : 0L)) * 0x100000001B3L;
      for (int x = x0; x <= x1; x++) {
         long row = 0;
         for (int z = z0; z <= z1; z++) {
            row = row * 31 + (m[x][z] ? 1 : 0) + 1;
         }
         key = (key ^ row) * 0x100000001B3L + x;
      }
      // The external plan matters only at the coordinates actually queried
      // by RequiredCells: dry-cell potential (road or expanded block) and the
      // four road positions in each rejected 2x2 window. Exact projection
      // equality therefore preserves semantics while allowing unrelated owner
      // geometry to differ between memo-equivalent candidate contexts.
      RequiredSignature requiredContext = activeRequiredCells.signature(originX, originZ);
      OwnerProjection externalContext = activeRequiredCells.needsExternalOwners()
              ? requiredExternalPlan.externalPlanSignature().projection(requiredContext)
              : OwnerProjection.EMPTY;
      MemoKey memoKey = new MemoKey(key, requiredContext, externalContext);
      Sol known = memo.get(memoKey);
       if (known != null) {
          memoHits++;
          return known == Sol.FAILED ? null : known;
       }
       if (--budget < 0) {
          budgetExhaustions++;
          return null;
       }
      final Random r = new Random(key ^ salt);
      if (rect && w >= minBlock && w <= maxBlock && h >= minBlock && h <= maxBlock) {
         Sol one = framedBlock(originX + offX + x0, originZ + offZ + z0,
                 originX + offX + x1, originZ + offZ + z1);
         if (one != null && (!root || rootCandidateOwnsRequired(one))) {
            remember(memoKey, one);
            return one;
         }
         // This shape fits a rectangle, but NOT a road frame.. It is not a
         // subdivision leaf. Try an alternative cut (if room exists), rather
         // than publishing it and expecting a coastal painter to fix it.
      }
      if (w < minBlock || h < minBlock) {
         // This component cannot contain a legal district rectangle, but it
         // may still be the road-frame cells of a neighboring rectangle.
         // Carry it forward as candidate-owned cells instead of rejecting the
         // entire exact carve. CandidateRoadFrames must claim every dry cell
         // as a full side/corner, or reject the candidate before publication.
         Sol frameOnly = new Sol();
         for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
               if (m[x][z]) frameOnly.closed.add(new int[]{offX + x, offZ + z});
            }
         }
         // A narrow child may be claimed by a sibling's road frame; the
          // complete candidate allocator resolves this once all rings are known.
          if (!root || rootCandidateOwnsRequired(frameOnly)) {
             remember(memoKey, frameOnly);
             return frameOnly;
          }
          return null;
      }
      // A rectangular subcomponent need not consume thousands of recursive
      // trial cuts. Partition it exactly with one-cell roads, then require
      // every leaf to claim its external road frame before accepting it.
      // This is an actual construction, not a post-plan hole filler.
      if (rect) {
         Sol tiled = tileRectangularPiece(x0,z0,w,h,offX,offZ);
         if (tiled != null && (!root || rootCandidateOwnsRequired(tiled))) {
              remember(memoKey, tiled);
              return tiled;
           }
          rectangularTilingRejections++;
      }
      // A piece too small to take a street either way (it takes 2 * minBlock + 1 to cut) can only be one block, and
      // if it is not a rectangle no exact tiling exists: its largest block is kept, the rest of it is of no use.
       if (allowAbsorb && w <= 2 * minBlock && h <= 2 * minBlock && !rect) {
          Sol one = absorb(m, x0, z0, x1, z1, offX, offZ);
          if (one != null && (!root || rootCandidateOwnsRequired(one))) {
               remember(memoKey, one);
               return one;
            }
         }
         // candidate cuts: {axis (0 = a vertical street at column c, 1 = horizontal at row c), position}
      List<int[]> cands = new ArrayList<int[]>();
      // R30ea: prioritize a cut whose new road can connect to an existing
      // street at a free component's edge WITHOUT running parallel to an
      // existing street immediately to either side of that proposed cut.
      // The two modes inspect the immediate endpoint and (mode 2) one
      // further row, using the original candidate list and seeded shuffle.
      if (guideMode > 0 && capacity != null) {
         for (int c = x0 + minBlock; c <= x1 - minBlock; c++) {
            int worldX = originX + offX + c;
            int lo = originZ + offZ + z0 - 1;
            int hi = originZ + offZ + z1 + 1;
            boolean aRoad = false, bRoad = false;
            for (int distance = 0; distance <= (guideMode > 1 ? 1 : 0); distance++) {
               int nearZ = lo + distance, farZ = hi - distance;
               aRoad |= capacity.existingRoadAt(worldX, nearZ)
                       && !capacity.existingRoadAt(worldX - 1, nearZ)
                       && !capacity.existingRoadAt(worldX + 1, nearZ);
               bRoad |= capacity.existingRoadAt(worldX, farZ)
                       && !capacity.existingRoadAt(worldX - 1, farZ)
                       && !capacity.existingRoadAt(worldX + 1, farZ);
            }
            if (aRoad || bRoad) cands.add(new int[]{0, c});
         }
         for (int c = z0 + minBlock; c <= z1 - minBlock; c++) {
            int worldZ = originZ + offZ + c;
            int lo = originX + offX + x0 - 1;
            int hi = originX + offX + x1 + 1;
            boolean aRoad = false, bRoad = false;
            for (int distance = 0; distance <= (guideMode > 1 ? 1 : 0); distance++) {
               int nearX = lo + distance, farX = hi - distance;
               aRoad |= capacity.existingRoadAt(nearX, worldZ)
                       && !capacity.existingRoadAt(nearX, worldZ - 1)
                       && !capacity.existingRoadAt(nearX, worldZ + 1);
               bRoad |= capacity.existingRoadAt(farX, worldZ)
                       && !capacity.existingRoadAt(farX, worldZ - 1)
                       && !capacity.existingRoadAt(farX, worldZ + 1);
            }
            if (aRoad || bRoad) cands.add(new int[]{1, c});
         }
         Collections.shuffle(cands, r);
      }
      if (rect) {
         boolean cutX = w > maxBlock && (h <= maxBlock || w >= h);
         int n = cutX ? w : h;
         int mid = (int) Math.round(n / 2.0 + r.nextGaussian() * n / 6.0);
         mid = Math.max(minBlock, Math.min(n - 1 - minBlock, mid));
         for (int dlt = 0; dlt <= n; dlt++) {
            for (int sgn = -1; sgn <= 1; sgn += 2) {
               int c = mid + sgn * dlt;
               if (c >= minBlock && c <= n - 1 - minBlock && !(dlt == 0 && sgn == 1)) {
                  cands.add(new int[]{cutX ? 0 : 1, (cutX ? x0 : z0) + c});
               }
            }
         }
      } else {
         // An irregular piece: first, cuts at the piece's own steps (where the outline steps in or out, a street just
         // beside the step separates a notch or ledge from the body in one move); then strips a block's width in from
         // an edge of the bounding box; then every other position, shuffled.
         boolean[] stepX = new boolean[W + 1];
         boolean[] stepZ = new boolean[H + 1];
         for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
               if (m[x][z] != m[x + 1][z]) {
                  stepX[x] = true;
               }
               if (m[x][z] != m[x][z + 1]) {
                  stepZ[z] = true;
               }
            }
         }
         List<int[]> steps = new ArrayList<int[]>();
         for (int e = x0; e <= x1; e++) {
            if (stepX[e]) {
               for (int dlt = -1; dlt <= 2; dlt++) {
                  int c = e + dlt;
                  if (c >= x0 + minBlock && c <= x1 - minBlock) {
                     steps.add(new int[]{0, c});
                  }
               }
            }
         }
         for (int e = z0; e <= z1; e++) {
            if (stepZ[e]) {
               for (int dlt = -1; dlt <= 2; dlt++) {
                  int c = e + dlt;
                  if (c >= z0 + minBlock && c <= z1 - minBlock) {
                     steps.add(new int[]{1, c});
                  }
               }
            }
         }
         Collections.shuffle(steps, r);
         cands.addAll(steps);
         List<int[]> peel = new ArrayList<int[]>();
         List<int[]> rest = new ArrayList<int[]>();
         for (int c = x0 + minBlock; c <= x1 - minBlock; c++) {
            boolean near = c - x0 <= maxBlock || x1 - c <= maxBlock;
            (near ? peel : rest).add(new int[]{0, c});
         }
         for (int c = z0 + minBlock; c <= z1 - minBlock; c++) {
            boolean near = c - z0 <= maxBlock || z1 - c <= maxBlock;
            (near ? peel : rest).add(new int[]{1, c});
         }
         Collections.shuffle(peel, r);
         Collections.shuffle(rest, r);
         cands.addAll(peel);
         cands.addAll(rest);
      }
      // Step candidates are generated around every outline transition;
      // adjacent transitions can nominate the same separator many times.
      // Deduplicate without changing their seeded priority order, otherwise
      // the per-component search budget is spent retrying identical cuts.
      List<int[]> distinctCuts = new ArrayList<int[]>(cands.size());
      java.util.Set<Long> uniqueCuts = new java.util.HashSet<Long>();
      for (int[] candidate : cands) {
         long signature = ((long) candidate[0] << 32) ^ (candidate[1] & 0xffffffffL);
         if (uniqueCuts.add(signature)) distinctCuts.add(candidate);
      }
      cands = distinctCuts;
      int tried = 0;
      for (int[] cand : cands) {
          if (tried++ > candLimit || budget < 0) {
            break;
         }
         cutsTried++;
          boolean vertical = cand[0] == 0;
          int c = cand[1];
         // A legal separator may cover only the part of this row/column
         // that actually has free land on BOTH sides. The old all-or-nothing
         // test rejected a whole scanline when unrelated one-sided cells
         // elsewhere on it belonged only to one side of the component.
         // This is common at stepped city necks and falsely makes those
         // irregular components impossible to cut.
         boolean[][] cut = m;
         // Count the separator before changing the shared parent mask, so
         // every required scratch allocation completes before the mutation.
         int cells = 0;
         if (vertical) {
            for (int z = z0; z <= z1; z++) {
               if (m[c][z] && m[c - 1][z] && m[c + 1][z]
                       && !activeRequiredCells.isRejectedRoadCellLocal(offX + c, offZ + z)) cells++;
            }
         } else {
            for (int x = x0; x <= x1; x++) {
               if (m[x][c] && m[x][c - 1] && m[x][c + 1]
                       && !activeRequiredCells.isRejectedRoadCellLocal(offX + x, offZ + c)) cells++;
            }
         }
         if (cells == 0) continue;

         int[] removedPositions = new int[vertical ? H : W];
         List<Piece> parts = new ArrayList<Piece>();
         boolean[][] seen = new boolean[W][H];
         int[] floodQueue = new int[Math.multiplyExact(W, H)];
         boolean feasible = true;
         int removedCount = 0;

         // Temporarily mark only the exact legal separator cells as closed.
         if (vertical) {
            for (int z = z0; z <= z1; z++) {
               if (m[c][z] && m[c - 1][z] && m[c + 1][z]
                       && !activeRequiredCells.isRejectedRoadCellLocal(offX + c, offZ + z)) {
                  cut[c][z] = false;
                  removedPositions[removedCount++] = z;
               }
            }
         } else {
            for (int x = x0; x <= x1; x++) {
               if (m[x][c] && m[x][c - 1] && m[x][c + 1]
                       && !activeRequiredCells.isRejectedRoadCellLocal(offX + x, offZ + c)) {
                  cut[x][c] = false;
                  removedPositions[removedCount++] = x;
               }
            }
         }
         if (removedCount != cells)
            throw new IllegalStateException("Candidate separator changed while being materialized");
         try {
              for (int x = 0; x < W && feasible; x++) {
                 for (int z = 0; z < H && feasible; z++) {
                    if (!cut[x][z] || seen[x][z]) continue;
                    // Reuse one flat queue for every child of this cut; retain
                    // only each child's exact padded bounding box for recursion.
                    parts.add(floodCrop(cut, seen, x, z, W, H, floodQueue));
                 }
              }
           } finally {
              // The parent mask is shared with the recursive search. Restore
              // the separator immediately after the child components are copied.
              for (int i = 0; i < removedCount; i++) {
                 int position = removedPositions[i];
                 if (vertical) cut[c][position] = true;
                 else cut[position][c] = true;
              }
           }
           seen = null;
           if (!feasible || parts.size() < 2) {
              cut = null;
              floodQueue = null;
              removedPositions = null;
              // A cut that does not disconnect the free component is not useful
              // here; do not recurse on the same region with an internal road.
              continue;
           }
           cutsThatSplit++;
           Sol res = new Sol();
           for (int i = 0; i < removedCount; i++) {
              int position = removedPositions[i];
              if (vertical)
                 res.streets.add(roadCoordinate(offX + c, offZ + position));
              else
                 res.streets.add(roadCoordinate(offX + position, offZ + c));
           }
           // No full-domain cut copy is retained while descendants are solved.
           cut = null;
           seen = null;
           floodQueue = null;
           removedPositions = null;
           boolean all = true;
         CompatibilityIndex acceptedOwners = new CompatibilityIndex(
                 res, originX, originZ, this.free.length, this.free[0].length);
          for (Piece piece : parts) {
             boolean[][] p = piece.mask;
             int childOffX = offX + piece.offsetX;
             int childOffZ = offZ + piece.offsetZ;
             // Required frontage cells are propagated into the child that
             // contains them. Parent cut streets and already-solved siblings
             // are supplied as external owners, so a child is constrained
             // only for cells those accepted frames cannot already cover.
             Sol previousExternal = requiredExternalPlan;
             Sol childExternal = new Sol();
             childExternal.streets.addAll(res.streets);
             childExternal.children.addAll(res.children);
             // Keep the enclosing domain's other component plans too; one of
             // them may own the far side of a rejected road window or dry cell.
             if(previousExternal!=null && previousExternal!=Sol.EMPTY)
                childExternal.children.add(previousExternal);
             if (activeRequiredCells.needsExternalOwners()) childExternal.freezeExternalPlan();
             RequiredCells childRequired = activeRequiredCells.forComponent(
                     p, childExternal, childOffX, childOffZ, originX, originZ);
             RequiredCells previousRequired = activeRequiredCells;
             activeRequiredCells = childRequired;
             requiredExternalPlan = childExternal;
             Sol sub;
             try {
                sub = solveCroppedPiece(p, childOffX, childOffZ, !childRequired.isEmpty());
             } finally {
                activeRequiredCells = previousRequired;
                requiredExternalPlan = previousExternal;
             }
             if (sub == null) {
                childFailures++;
                all = false;
                break;
             }
             if (!acceptedOwners.tryAdd(sub)) {
                compatibilityRejections++;
                all = false;
                break;
             }
             res.children.add(sub);
          }
          if (all && (!root || rootCandidateOwnsRequired(res))) {
             remember(memoKey, res);
             return res;
          }

          // A failed root ownership check is not memoized: try the next cut.
      }
      // every cut failed: a small stubborn piece is given up, in the later attempts
      if (allowAbsorb && area <= 4 * maxBlock * maxBlock && budget >= 0) {
         Sol one = absorb(m, x0, z0, x1, z1, offX, offZ);
         if (one != null && (!root || rootCandidateOwnsRequired(one))) {
             remember(memoKey, one);
             return one;
          }
       }
       if (budget >= 0 && (smallestFailArea < 0 || area < smallestFailArea)) {
         smallestFailArea = area;
         StringBuilder sb = new StringBuilder("smallest exhausted piece: area=" + area + " bbox x[" + (originX + offX + x0) + ".." + (originX + offX + x1) + "] z[" + (originZ + offZ + z0) + ".." + (originZ + offZ + z1) + "]\n");
         for (int z = z0; z <= z1; z++) {
            for (int x = x0; x <= x1; x++) {
               sb.append(m[x][z] ? '.' : '#');
            }
            sb.append('\n');
         }
         smallestFail = sb.toString();
      }
      remember(memoKey, Sol.FAILED);
      return null;
   }

      /**
    * Ownership check for the completed recursive carve of one connected
    * free component. Leaf rings are already reserved by framedBlock(); any
    * remaining closed cell must therefore be shore-owned, not an interior
    * dry remainder that a later whole-candidate check will reject.
    */

   /** The exact tiler also applies to rectangular SUBPIECES of an irregular
    * coastal domain. Every leaf reserves its 4 road faces while tiling; an
    * unframeable tile returns null and normal cut search keeps looking.
    */
   /** Partition a rectangular component while each leaf is still a
    * candidate. Every tile claims its complete external eight-cell frame
    * now, rather than relying on CandidateRoadFrames to grow/pave/inset it
    * after all subdivision choices have been committed.
    */
   private Sol tileRectangularPiece(int x0, int z0, int w, int h, int offX, int offZ) {
      int[] widths = RectangularTiling.partition(w, minBlock, maxBlock);
      int[] depths = RectangularTiling.partition(h, minBlock, maxBlock);
      if (widths == null || depths == null) return null;
      Sol combined = new Sol();
      int cx = x0;
      for (int i = 0; i < widths.length; i++) {
         int cz = z0;
         for (int j = 0; j < depths.length; j++) {
            int ax = originX + offX + cx, az = originZ + offZ + cz;
            int bx = ax + widths[i] - 1, bz = az + depths[j] - 1;
            Sol framed = framedBlock(ax, az, bx, bz);
            if (framed == null) return null;
            combined.rects.add(framed.rects.get(0));
            combined.streets.addAll(framed.streets);
            cz += depths[j];
            if (j + 1 < depths.length) {
               // The shared separator is the common side road for adjacent
               // blocks; both perimeter reservations may reuse it.
               for (int x = x0; x < x0 + w; x++) {
                  int roadX = offX + x, roadZ = offZ + cz;
                  if (activeRequiredCells.isRejectedRoadCellLocal(roadX, roadZ)) return null;
                  combined.streets.add(roadCoordinate(roadX, roadZ));
               }
               cz++;
            }
         }
         cx += widths[i];
         if (i + 1 < widths.length) {
            for (int z = z0; z < z0 + h; z++) {
               int roadX = offX + cx, roadZ = offZ + z;
               if (activeRequiredCells.isRejectedRoadCellLocal(roadX, roadZ)) return null;
               combined.streets.add(roadCoordinate(roadX, roadZ));
            }
            cx++;
         }
      }
      // Road-square validity is resolved only after the complete candidate has
      // its final zoning contexts and the production Morphomos policy runs.
      return combined;
   }

   /** A cut is legal only if its siblings can own their road frames at
    * the same time. This is a candidate-search veto, not a post-carve repair.
    * A common street may serve both lots; a street can never be a lot cell.
    */
   private static long mixFingerprint(long value) {
      value ^= value >>> 30;
      value *= 0xBF58476D1CE4E5B9L;
      value ^= value >>> 27;
      value *= 0x94D049BB133111EBL;
      return value ^ (value >>> 31);
   }

   /**
    * Incremental, cell-indexed compatibility for one candidate cut's accepted
    * siblings. The previous implementation flattened BOTH complete Sol trees
    * into rectangle lists and Long road sets for every child comparison. Large
    * external plans therefore allocated the same descendant records thousands
    * of times during seed-13 backtracking, eventually exhausting the heap in
    * Long.valueOf().
    *
    * This index is scoped to one parent cut. It is built once from the cut's
    * own separator and then extended only when a child is accepted. Rectangles
    * are at most maxBlock square, so testing their cells is bounded and exact.
    * Roads and block occupancy use identical origin-relative packed keys.
    */
   static final class CompatibilityIndex {
      private final int originX, originZ, width, height;
      // Two primitive bit grids cover the entire solved domain. This avoids
      // boxing one Long per road/block cell and keeps peak memory predictable
      // even when a recursive child accepts a very large sibling plan.
      private final long[] roads;
      private final long[] blocks;

      CompatibilityIndex(Sol accepted, int originX, int originZ, int width, int height) {
         this.originX = originX;
         this.originZ = originZ;
         this.width = width;
         this.height = height;
         int cells = Math.multiplyExact(width, height);
         this.roads = new long[(cells + 63) >>> 6];
         this.blocks = new long[(cells + 63) >>> 6];
         add(accepted);
      }

      private boolean marked(long[] grid, int x, int z) {
         if (x < 0 || z < 0 || x >= width || z >= height) return false;
         int bit = x * height + z;
         return (grid[bit >>> 6] & (1L << (bit & 63))) != 0L;
      }

      private void mark(long[] grid, int x, int z) {
         if (x < 0 || z < 0 || x >= width || z >= height) return;
         int bit = x * height + z;
         grid[bit >>> 6] |= 1L << (bit & 63);
      }

      private static boolean visit(Sol root, java.util.function.Predicate<Sol> visitor) {
         if (root == null) return true;
         java.util.ArrayDeque<Sol> pending = new java.util.ArrayDeque<>();
         pending.push(root);
         while (!pending.isEmpty()) {
            Sol current = pending.pop();
            if (!visitor.test(current)) return false;
            for (int i = current.children.size() - 1; i >= 0; i--) {
               Sol child = current.children.get(i);
               if (child != null) pending.push(child);
            }
         }
         return true;
      }

      private void add(Sol plan) {
         visit(plan, node -> {
            for (int[] road : node.streets) mark(roads, road[0], road[1]);
            for (WorldLayout.Rect rect : node.rects) {
               for (int x = rect.minX; x <= rect.maxX; x++) {
                  int lx = x - originX;
                  for (int z = rect.minZ; z <= rect.maxZ; z++)
                     mark(blocks, lx, z - originZ);
               }
            }
            return true;
         });
      }

      /**
       * Test a candidate against all accepted owners. On success it is added
       * atomically to this index; on failure the index is unchanged.
       */
      boolean tryAdd(Sol candidate) {
         if (candidate == null) return true;
         boolean valid = visit(candidate, node -> {
            for (WorldLayout.Rect rect : node.rects) {
               for (int x = rect.minX; x <= rect.maxX; x++) {
                  int lx = x - originX;
                  for (int z = rect.minZ; z <= rect.maxZ; z++) {
                     int lz = z - originZ;
                     if (marked(roads, lx, lz) || marked(blocks, lx, lz)) return false;
                  }
               }
            }
            for (int[] road : node.streets) {
               if (marked(blocks, road[0], road[1])) return false;
            }
            return true;
         });
         if (!valid) return false;
         add(candidate);
         return true;
      }
   }

   static void flatten(Sol s,List<WorldLayout.Rect> blocks,java.util.Set<Long> roads) {
      if(s==null)return;
      java.util.ArrayDeque<Sol> pending=new java.util.ArrayDeque<>();
      pending.push(s);
      while(!pending.isEmpty()) {
         Sol current=pending.pop();
         blocks.addAll(current.rects);
         for(int[] street:current.streets)
            roads.add(((long)street[0]<<32) ^ (street[1]&0xffffffffL));
         for(int i=current.children.size()-1;i>=0;i--) {
            Sol child=current.children.get(i);
            if(child!=null)pending.push(child);
         }
      }
   }

   /** Validate the rectangle's actual external road budget as a leaf of
    * recursive subdivision. If its boundary is genuinely blocked, donate a
    * strip of its OWN free land as a road before accepting the rectangle.
    * Minimum size is checked AFTER donation. Nothing mutates global plan.
    */
   private boolean rootCandidateOwnsRequired(Sol candidate) {
       if(activeRequiredCells.firstMissingPotential(
               candidate,requiredExternalPlan,originX,originZ)!=null)return false;
       if(activeRequiredCells.containsRejectedBlock(candidate,originX,originZ))return false;
       if(activeRequiredCells.containsRejectedRoadCell(candidate))return false;
       return !avoidRejectedRoadWindows || !activeRequiredCells.hasRejectedRoadWindow(
               candidate,requiredExternalPlan,capacity,originX,originZ);
    }

   /** As in R30ea, the rectangle is recorded without an early per-leaf
    * road-capacity veto. Road-frame validation takes place when the complete
    * candidate is accepted by WorldLayout/CandidateRoadFrames. */
   private Sol framedBlock(int x0, int z0, int x1, int z1) {
      WorldLayout.Rect rect = new WorldLayout.Rect(x0,z0,x1,z1);
      if(activeRequiredCells.isRejectedBlock(rect,originX,originZ))return null;
      Sol candidate = Sol.block(rect);
      if (capacity == null) return candidate;

      // Reserve this leaf's complete road ring while it is still a recursive
      // candidate. Do not postpone ring acquisition until the whole domain is
      // chosen: a late rejection otherwise throws away the cut without
      // letting its parent try a different sibling arrangement.
      for (int x=x0-1;x<=x1+1;x++) {
         for (int z=z0-1;z<=z1+1;z++) {
            if (x!=x0-1 && x!=x1+1 && z!=z0-1 && z!=z1+1) continue;
            if (!capacity.at(x,z)) {
                frameRingRejections++;
                return null;
             }
            if (capacity.existingRoadAt(x,z)) continue;
            int lx=x-originX,lz=z-originZ;
            if (lx>=0 && lz>=0 && lx<free.length && lz<free[0].length) {
               if (activeRequiredCells.isRejectedRoadCellLocal(lx, lz)) return null;
               candidate.streets.add(roadCoordinate(lx, lz));
            }
         }
      }
      // A provisional leaf ring is not judged as a final road graph here.
      // CandidateRoadFrames checks it after production contexts/protections.
      return candidate;
   }

   /** The largest block that fits in the piece; whatever of the piece it leaves is handed back as unusable. Null if none fits. */
   private Sol absorb(boolean[][] m, int x0, int z0, int x1, int z1, int offX, int offZ) {
      Sol best = null;
      WorldLayout.Rect kept = null;
      int bestArea = 0;

      // Prefer the largest rectangle that is actually road-frameable, not
      // merely the largest rectangle-shaped patch. A geometrically larger
      // patch can fail its road/corner requirements while a smaller one is
      // perfectly valid; do not give up before testing those alternatives.
      for (int ax = x0; ax <= x1; ax++) {
         for (int az = z0; az <= z1; az++) {
            for (int cw = minBlock; cw <= maxBlock && ax + cw - 1 <= x1; cw++) {
               for (int ch = minBlock; ch <= maxBlock && az + ch - 1 <= z1; ch++) {
                  boolean all = true;
                  for (int ix = ax; ix < ax + cw && all; ix++) {
                     for (int iz = az; iz < az + ch; iz++) {
                        if (!m[ix][iz]) {
                           all = false;
                           break;
                        }
                     }
                  }
                  if (!all) {
                     break;      // a taller one at this width cannot fit either
                  }
                  int area = cw * ch;
                  if (area <= bestArea) continue;
                  Sol framed = framedBlock(originX + offX + ax, originZ + offZ + az,
                          originX + offX + ax + cw - 1, originZ + offZ + az + ch - 1);
                  if (framed != null) {
                     best = framed;
                     kept = framed.rects.get(0);
                     bestArea = area;
                  }
               }
            }
         }
      }

      if (best == null) {
         // No block fits this component. It may still be a road-frame-only
         // component for a neighboring block in the complete domain. Carry
         // it to CandidateRoadFrames as unowned candidate cells; that final
         // candidate-level check must claim every dry cell as a legal frame
         // or reject the entire carve.
         Sol frameOnly = new Sol();
         for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
               if (m[x][z]) frameOnly.closed.add(new int[]{offX + x, offZ + z});
            }
         }
         return frameOnly;
      }

      java.util.Set<Long> keptStreet = new java.util.HashSet<>();
      for (int[] e : best.streets) keptStreet.add(((long)e[0]<<32) ^ (e[1]&0xffffffffL));
      for (int x = x0; x <= x1; x++) {
         for (int z = z0; z <= z1; z++) {
            int lx = offX + x, lz = offZ + z;
            int wx = originX + lx, wz = originZ + lz;
            if (m[x][z] && !(wx >= kept.minX && wx <= kept.maxX
                    && wz >= kept.minZ && wz <= kept.maxZ)
                    && !keptStreet.contains(((long)lx<<32) ^ (lz&0xffffffffL))) {
               best.closed.add(new int[]{lx, lz});
            }
         }
      }
      return best;
   }

   /** Is every chunk of the part inside some minBlock x minBlock square that lies wholly inside it? */
   /**
    * Check a component in its own bounding box, never the entire parent domain.
    * Flood fills represent small fragments in masks as large as several hundred chunks
    * across. Building the square-coverage prefix/difference grids over all the empty
    * surrounding cells used to be the dominant backtracking allocation cost.
    * This is an exact spatial crop: the predicate and every candidate remain unchanged.
    */
   private boolean coverable(boolean[][] p) {
      int minX = p.length, maxX = -1, minZ = p[0].length, maxZ = -1;
      for (int x = 0; x < p.length; x++) {
         for (int z = 0; z < p[x].length; z++) {
            if (p[x][z]) {
               if (x < minX) minX = x;
               if (x > maxX) maxX = x;
               if (z < minZ) minZ = z;
               if (z > maxZ) maxZ = z;
            }
         }
      }
      if (maxX < 0) return true;
      int width = maxX - minX + 1, height = maxZ - minZ + 1;
      if (width < minBlock || height < minBlock) return false;
      boolean[][] crop = new boolean[width][height];
      for (int x = 0; x < width; x++) {
         System.arraycopy(p[minX + x], minZ, crop[x], 0, height);
      }
      boolean[][] cov = cover(crop, minBlock);
      for (int x = 0; x < width; x++) {
         for (int z = 0; z < height; z++) {
            if (crop[x][z] && !cov[x][z]) return false;
         }
      }
      return true;
   }

   /** Which chunks of the grid lie in some s x s square of true chunks. */
   static boolean[][] cover(boolean[][] f, int s) {
      int w = f.length, h = f[0].length;
      int[][] pre = new int[w + 1][h + 1];
      for (int x = 0; x < w; x++) {
         for (int z = 0; z < h; z++) {
            pre[x + 1][z + 1] = pre[x][z + 1] + pre[x + 1][z] - pre[x][z] + (f[x][z] ? 1 : 0);
         }
      }
      int[][] diff = new int[w + 2][h + 2];
      for (int x = 0; x + s <= w; x++) {
         for (int z = 0; z + s <= h; z++) {
            if (pre[x + s][z + s] - pre[x][z + s] - pre[x + s][z] + pre[x][z] == s * s) {
               diff[x][z]++;
               diff[x + s][z]--;
               diff[x][z + s]--;
               diff[x + s][z + s]++;
            }
         }
      }
      boolean[][] out = new boolean[w][h];
      int[][] cov = new int[w + 1][h + 1];
      for (int x = 0; x < w; x++) {
         for (int z = 0; z < h; z++) {
            cov[x + 1][z + 1] = diff[x][z] + cov[x][z + 1] + cov[x + 1][z] - cov[x][z];
            out[x][z] = cov[x + 1][z + 1] > 0;
         }
      }
      return out;
   }
}
