#!/usr/bin/env python3
"""R115 memory-safety and diagnostic audit for the exact recursive layout solver."""
from pathlib import Path

LAYOUT = Path("src/main/java/ch/k42/metropolis/grid/urbanGrid/layout/LayoutSearch.java").read_text(encoding="utf-8")
WORLD = Path("src/main/java/ch/k42/metropolis/grid/urbanGrid/layout/WorldLayout.java").read_text(encoding="utf-8")
REGIONS = Path("src/main/java/ch/k42/metropolis/grid/urbanGrid/layout/PlanRegions.java").read_text(encoding="utf-8")
SHAPES = Path("src/main/java/ch/k42/metropolis/grid/urbanGrid/layout/RoadShapes.java").read_text(encoding="utf-8")
ASSIGNER = Path("src/main/java/ch/k42/metropolis/grid/urbanGrid/context/DistrictContextAssigner.java").read_text(encoding="utf-8")
CONTEXT_PROBE = Path("QA/R115/DistrictContextAssignerSpatialProbe.java").read_text(encoding="utf-8")

def require(condition: bool, message: str) -> None:
    if not condition:
        raise SystemExit("FAIL R115 search-memory audit: " + message)

require("static final class Piece" in LAYOUT
        and "static Piece cropComponent(boolean[][] component)" in LAYOUT
        and "return new Piece(padded, minX - 1, minZ - 1)" in LAYOUT
        and "padded[x + 1], 1, height" in LAYOUT,
        "connected components must retain an exact cropped mask and the source offsets")
require("static Piece floodCrop(boolean[][] src, boolean[][] seen" in LAYOUT
        and "queue[tail++] = sx * height + sz" in LAYOUT
        and "padded[x - minX + 1][z - minZ + 1] = true" in LAYOUT
        and "int[] componentQueue = new int[Math.multiplyExact(W, H)]" in LAYOUT
        and "Piece componentPiece = floodCrop(free, seen, x, z, W, H, componentQueue)" in LAYOUT
        and "List<Piece> parts = new ArrayList<Piece>()" in LAYOUT
        and "int[] floodQueue = new int[Math.multiplyExact(W, H)]" in LAYOUT
        and "parts.add(floodCrop(cut, seen, x, z, W, H, floodQueue))" in LAYOUT
        and "boolean[][] part = new boolean[W][H]" not in LAYOUT
        and "flood(cut, part, seen" not in LAYOUT
        and "int childOffX = offX + piece.offsetX" in LAYOUT
        and "int childOffZ = offZ + piece.offsetZ" in LAYOUT
        and "solveCroppedPiece(componentPiece.mask" in LAYOUT,
        "top-level and recursive floods must directly create exact cropped pieces using reusable queues, without per-component W×H masks")
require("activeRequiredCells.forComponent(" in LAYOUT
        and "p, childExternal, childOffX, childOffZ" in LAYOUT
        and "solveCroppedPiece(p, childOffX, childOffZ" in LAYOUT
        and "Sol solved = solve(padded, offX, offZ, root);" in LAYOUT,
        "required-cell projection and recursive solving must use identical adjusted child origins")
require("cut = null;" in LAYOUT and "seen = null;" in LAYOUT
        and LAYOUT.index("cut = null;") < LAYOUT.index("solveCroppedPiece(p, childOffX, childOffZ"),
        "full-parent cut and flood scratch arrays must be released before recursive descent")
require("memoPeak=" in LAYOUT and "memoSize=" in LAYOUT
        and "this.memo.size() > this.memoPeakSize" in LAYOUT,
        "the exact search must report peak memo retention for the large seed regression")
require("private final Map<RequiredSignature, OwnerProjection> projectionCache" in LAYOUT
        and "new java.util.LinkedHashMap<RequiredSignature, OwnerProjection>" in LAYOUT
        and "removeEldestEntry" in LAYOUT
        and "return size() > 16;" in LAYOUT
        and "projectionCache = new java.util.HashMap" not in LAYOUT,
        "per-plan projection retention must stay bounded to sixteen exact LRU entries")
require("ownerRecordCount >= 32" in LAYOUT
        and "potentiallyOwns(lx,lz,wx,wz,originX,originZ)" in LAYOUT
        and "size() > 128" in LAYOUT
        and "OwnerQuery" in LAYOUT
        and "PlanSignature child" in LAYOUT
        and "potentialInSol(external,lx,lz,wx,wz)" in LAYOUT,
        "large recursive owner queries must use exact origin-aware cached subtree lookups with a bounded 128-entry LRU and retain the small-plan fallback")

require("boundedCellCache(final int limit)" in REGIONS
        and "removeEldestEntry" in REGIONS
        and "kindAtCache = boundedCellCache(16384)" in REGIONS
        and "blockAtCache = boundedCellCache(8192)" in REGIONS
        and "domainAtCache = boundedCellCache(4096)" in REGIONS
        and "this.kindAtCache.clear()" in REGIONS
        and "this.blockAtCache.clear()" in REGIONS
        and "this.domainAtCache.clear()" in REGIONS
        and "this.waterCache.clear()" in REGIONS,
        "Morphomos local owner lookups must be bounded and invalidated at each plan revision")
require("lanePieceCache" in SHAPES
        and "roadPieceCache" in SHAPES
        and "PIECE_CACHE_LIMIT = 8192" in SHAPES
        and "LANE_CACHE_LIMIT = 4096" in SHAPES
        and "pieceCacheRevision" in SHAPES
        and "lanePieceCache.clear()" in SHAPES
        and "around.at(bx, bz) ? HighwayNetwork.pieceOrFallback(around, bx, bz) : null" in SHAPES
        and "network.snapshot(bx - 3" not in SHAPES,
        "road-piece reuse must stay bounded, revision-safe, and avoid duplicate partner-lane snapshots")
require("kindAtCache = boundedCellCache(16384)" in REGIONS
        and "blockAtCache = boundedCellCache(8192)" in REGIONS
        and "domainAtCache = boundedCellCache(4096)" in REGIONS
        and "removeEldestEntry" in REGIONS
        and "long revision = this.cachedPlanRevision" in REGIONS
        and "long revision = this.refreshPlanRevision()" in REGIONS
        and "this.kindAtCache.clear()" in REGIONS
        and "this.blockAtCache.clear()" in REGIONS
        and "this.domainAtCache.clear()" in REGIONS
        and "this.waterCache.clear()" in REGIONS,
        "Morphomos query caches must be bounded, use the active operation revision, and clear before retrying a changed plan")
require("private final int[][] roadCoordinates" in LAYOUT
        and "roadCoordinates[index]" in LAYOUT
        and "candidate.streets.add(roadCoordinate(lx, lz))" in LAYOUT
        and "static final class CompatibilityIndex" in LAYOUT
        and "private final long[] roads" in LAYOUT
        and "private final long[] blocks" in LAYOUT
        and "boolean tryAdd(Sol candidate)" in LAYOUT
        and "acceptedOwners.tryAdd(sub)" in LAYOUT
        and "flatten(accepted" not in LAYOUT
        and "flatten(candidate" not in LAYOUT,
        "recursive sibling compatibility must use an incremental exact owner index rather than flattening complete trees")

diagnostic_start = WORLD.index("private String morphomosWindowCellDiagnostic")
diagnostic_end = WORLD.index("private void solveOnce", diagnostic_start)
diagnostic = WORLD[diagnostic_start:diagnostic_end]
for field in ("original=", "context=", "morphomos=", "urban=", "rural=",
              "provisional=", "creekOutlet=", "fixed=", "shore=", "noRing=", "water="):
    require(field in diagnostic, "2x2 rejection diagnostics must include " + field)
require("window[0]-1" in diagnostic and "window[0]+2" in diagnostic
        and "window[1]-1" in diagnostic and "window[1]+2" in diagnostic,
        "2x2 diagnostics must include its complete 4x4 neighbourhood")
require("post-Morphomos plan retains a 2x2 road window at " in WORLD
        and "Boolean.getBoolean(\"metropolis.debugmorphomoswindow\")" in WORLD
        and "+ \" neighborhood=\" + detail" in WORLD,
        "detailed rejected-window ownership evidence must be opt-in and absent from the normal timing path")
require("final boolean tracePreview = Boolean.getBoolean(\"metropolis.debugr115preview\")" in WORLD
        and "R115 MORPH PREVIEW domain=" in WORLD
        and "zoneMs=" in WORLD and "zoningPolicyMs=" in WORLD and "morphQueryMs=" in WORLD
        and "R115 ROAD CANDIDATE domain=" in WORLD
        and "R115 DOMAIN SEARCH domain=" in WORLD
        and "if(tracePreview)" in WORLD,
        "R105 solver timing diagnostics must separate zoning, policy, Morphomos, candidate validation, and guided search, and stay debug-only")
require("rejectedWindowFrontageBlock(d,candidateBlocks,window,savedKind)" in WORLD
        and "district rectangle overlaps another block or street at retained urban frontage [" in WORLD
        and "originalKind[lx][lz]==STREET || originalKind[lx][lz]==LANE" in WORLD
        and "rejected new road cell at " in WORLD
        and "Rect frontageNoGood=rejectedWindowFrontageBlock" in WORLD
        and "liesOnBlockFrame(frontageNoGood,roadX,roadZ)" in WORLD
        and "immutableLaneCells==2 && newStreetCells==2" in WORLD
        and "frontageStreetCells==2" in WORLD
        and "frontageStreetCells==1 && d.superCells>6" in WORLD
        and "selectedRoadX" in WORLD
        and "selectedRoadX" in WORLD
        and "rejectedRoadCells" in LAYOUT
        and "complete one-cell frame envelope" in LAYOUT
        and "rememberRejectedRoadCells(required,rejection,originX,originZ)" in LAYOUT
        and "isRejectedRoadCellLocal(" in LAYOUT,
        "only the exact two-lane/two-frontage-street 2x2 may add one local no-road constraint")

require("static List<int[]> buildNeighborPairs(" in ASSIGNER
        and "byMinX" in ASSIGNER and "byMaxX" in ASSIGNER
        and "byMinZ" in ASSIGNER and "byMaxZ" in ASSIGNER
        and "addHorizontalCandidates" in ASSIGNER
        and "addVerticalCandidates" in ASSIGNER
        and "Collections.sort(neighbours)" in ASSIGNER
        and "buildNeighborPairs(bx, bz, sx, sz, this.roadGap)" in ASSIGNER
        and "for (int j = i + 1; j < n; j++)" not in ASSIGNER,
        "district zoning must use deterministic spatial edge buckets, not an all-pairs rectangle scan")
require("private static List<int[]> reference(" in CONTEXT_PROBE
        and "DistrictContextAssigner.buildNeighborPairs" in CONTEXT_PROBE
        and "randomCases=" in CONTEXT_PROBE
        and "largeRectangles=" in CONTEXT_PROBE
        and "expectedEdges = 2 * side * (side - 1)" in CONTEXT_PROBE,
        "spatial zoning must retain exact all-pairs equivalence on randomized rectangles and large-grid edge counts")

require("LayoutSearchFloodCropProbe.java" in read(".github/workflows/r115-cropped-search-components.yml")
        and "LayoutSearchFloodCropProbe" in read(".github/workflows/r115-cropped-search-components.yml"),
        "the exact cropped flood must run its randomized component equivalence probe")
print("PASS R115 search-memory audit: reusable-queue cropped components, pooled road coordinates, bounded projection retention, and 2x2 geometry no-goods.")
