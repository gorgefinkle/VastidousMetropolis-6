#!/usr/bin/env python3
"""R109 regression audit for bounded, stack-safe candidate-plan memoization."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]


def read(path: str) -> str:
    return (ROOT / path).read_text(encoding="utf-8")


def require(condition: bool, message: str) -> None:
    if not condition:
        raise SystemExit("FAIL R109 layout-search safety audit: " + message)


source = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/layout/LayoutSearch.java")
require("private final Map<MemoKey, Sol> memo" in source,
        "memoization must retain the external-owner context as a typed key")
require("activeRequiredCells.needsExternalOwners()" in source
        and "requiredExternalPlan.externalPlanSignature().projection(requiredContext)" in source,
        "constrained memo entries must project only the exact external-owner facts queried by RequiredCells")
require("planFingerprint(" not in source,
        "recursive whole-tree fingerprinting must not return to each memo-key construction")
require("static final class MemoKey" in source and "OwnerProjection externalOwners" in source
        and "RequiredSignature required" in source
        and "static final class RequiredSignature" in source
        and "static final class OwnerProjection" in source
        and "block.minX - 1" in source
        and "windowMasks[i] = mask" in source,
        "memo key must carry exact required constraints and projected dry-cell/2x2 owner facts")
require("private final Map<RequiredSignature, OwnerProjection> projectionCache" in source
        and "new java.util.LinkedHashMap<RequiredSignature, OwnerProjection>" in source
        and "removeEldestEntry" in source
        and "return size() > 16;" in source
        and "projectionCache = new java.util.HashMap" not in source,
        "each immutable plan must retain only a bounded 16-entry LRU of exact child projections")
require("private static final class Piece" not in source
        and "List<Piece> parts = new ArrayList<Piece>()" in source
        and "static Piece floodCrop(boolean[][] src, boolean[][] seen" in source
        and "int[] floodQueue = new int[Math.multiplyExact(W, H)]" in source
        and "parts.add(floodCrop(cut, seen, x, z, W, H, floodQueue))" in source
        and "int[] componentQueue = new int[Math.multiplyExact(W, H)]" in source
        and "Piece componentPiece = floodCrop(free, seen, x, z, W, H, componentQueue)" in source
        and "int childOffX = offX + piece.offsetX" in source
        and "int childOffZ = offZ + piece.offsetZ" in source
        and "solveCroppedPiece(p, childOffX, childOffZ" in source
        and "boolean[][] part = new boolean[W][H]" not in source,
        "recursive child components must use reusable-queue exact crops and preserve their parent-coordinate offsets")
require("cut = null;" in source and "seen = null;" in source
        and "memoPeak=" in source and "memoSize=" in source,
        "recursive search must release full-parent scratch grids and report memo retention")
require("java.util.Arrays.equals(dryPotential, that.dryPotential)" in source
        and "java.util.Arrays.equals(roadWindowMasks, that.roadWindowMasks)" in source
        and "java.util.Arrays.equals(dryCells, that.dryCells)" in source
        and "java.util.Arrays.equals(rejectedBlocks, that.rejectedBlocks)" in source,
        "memo projection and exact required constraints must compare all observed values, not hashes alone")

flatten_start = source.index("static void flatten(Sol s")
flatten_end = source.index("private boolean rootCandidateOwnsRequired", flatten_start)
flatten = source[flatten_start:flatten_end]
require("ArrayDeque<Sol>" in flatten and "while(!pending.isEmpty())" in flatten,
        "candidate flattening must be iterative")
require("flatten(ch,blocks,roads)" not in flatten,
        "candidate flattening must not recurse through child nodes")
compat_start = source.index("static final class CompatibilityIndex")
compat_end = source.index("static void flatten(Sol s", compat_start)
compat = source[compat_start:compat_end]
require("private final long[] roads" in compat and "private final long[] blocks" in compat
        and "boolean tryAdd(Sol candidate)" in compat
        and "int cells = Math.multiplyExact(width, height);" in compat
        and "grid[bit >>> 6] |= 1L << (bit & 63)" in compat
        and "add(candidate);" in compat,
        "sibling compatibility must use a bounded incremental exact owner-cell index")
require("flatten(accepted" not in source and "flatten(candidate" not in source
        and "acceptedOwners.tryAdd(sub)" in source,
        "recursive compatibility checks must not materialize whole Sol trees as Long sets")

sol_start = source.index("static final class Sol")
sol_end = source.index("static final class MemoKey", sol_start)
sol = source[sol_start:sol_end]
require("void apply(LayoutSearch c)" in sol
        and "ArrayDeque<Sol>" in sol
        and "ch.apply(c)" not in sol,
        "applying a candidate tree must be iterative")

for method, next_marker in (
    ("boolean containsRejectedBlock(Sol solution", "boolean containsRejectedBlock(Result result"),
    ("private static boolean roadInSol", "String firstUnowned"),
    ("private static boolean potentialInSol", "private static final java.util.regex.Pattern"),
):
    start = source.index(method)
    end = source.index(next_marker, start)
    body = source[start:end]
    require("ArrayDeque<Sol>" in body and "while(!pending.isEmpty())" in body,
            method + " must traverse candidates iteratively")

probe = read("QA/R109/LayoutSearchMemoContextProbe.java")
require("Equivalent required-owner projections did not share memo eligibility" in probe
        and "Different required-cell or road-window ownership was conflated" in probe
        and "Different exact required-cell constraints shared a memo entry" in probe
        and "Required-owner projection was not cached" in probe
        and "Deep structurally equal owner trees did not compare equal" in probe
        and "50000" in probe
        and "LayoutSearch.flatten(root, blocks, roads)" in probe,
        "runtime regression must test exact projected owner equivalence, constraint differences and 50,000-level iterative signatures")
require("Recursive component crop changed cell geometry or parent offsets" in probe
        and "Empty component crop should allocate no domain-sized mask" in probe
        and "LayoutSearch.cropComponent(parentMask)" in probe,
        "runtime regression must verify exact cropped-piece geometry/offset semantics and empty-mask handling")

crash_audit = read("QA/R107/RoadNetworkSelfAudit.java")
require("-7703867191914166154L" in crash_audit
        and '"R109-watchdog-crash-seed"' in crash_audit,
        "the exact world seed from the R109 watchdog crash must remain in the audit")
require("PITCH = 99" in crash_audit
        and "WorldLayouts.forSeed(test.seed)" in crash_audit
        and "HighwayNetworks.forSeed(test.seed)" in crash_audit,
        "the exact-seed case must use the production pitch/lattice, water and highway factories")
require("new ContextProviderSimplex(test.seed, loadUploadedContextConfig())" in crash_audit
        and "DistrictContextAssigner assigner = zoning.getDistrictAssigner()" in crash_audit
        and "assigner.assign(bx, bz, sx, sz, minX, minZ, maxX, maxZ, noPriorTile, null).contexts" in crash_audit,
        "the exact-seed case must use production DistrictContextAssigner with the uploaded context settings")
context_fixture = read("QA/R109/contexts-provided.json")
require('"scale": 1.0' in context_fixture
        and '"scatterScale": 0.05' in context_fixture
        and '"recurseScale": 5.0' in context_fixture
        and '"contextType": "FOREST"' in context_fixture
        and '"contextType": "FARM"' in context_fixture,
        "crash-seed zoning fixture must retain the uploaded contexts(2).json weights/scales and forest/farm tier")
require('Path.of("QA/R109/contexts-provided.json")' in crash_audit
        and "new Gson().fromJson(Files.readString(path, StandardCharsets.UTF_8), ContextConfig.class)" in crash_audit,
        "the crash-seed test must actually load the committed uploaded context fixture")
require("PlanRegions morphomos = shapes.regions()" in crash_audit
        and "morphomos.dissolvedAt(x, z)" in crash_audit
        and "morphomos.regionFor(x, z)" in crash_audit,
        "the exact-seed case must exercise UrbanGrid's Morphomos dissolve/region traversal")
require("long caseTimeoutMillis =" in crash_audit
        and '"R109-watchdog-crash-seed".equals(test.name)' in crash_audit
        and "? 180_000L : 720_000L" in crash_audit
        and "runWithTimeout(test, caseTimeoutMillis)" in crash_audit
        and "future.get(timeoutMillis, java.util.concurrent.TimeUnit.MILLISECONDS)" in crash_audit
        and "worker.setDaemon(true)" in crash_audit
        and ' " + test.name + " exceeded "' in crash_audit,
        "the exact crash seed must retain its strict 180-second deadline and every broad case must have a named bounded deadline")
require('"  timingMs setup="' in crash_audit
        and '" productionCritical="' in crash_audit
        and "m.morphomosElapsedMs" in crash_audit
        and "m.preflightMs" in crash_audit,
        "the crash-seed report must retain phase timings for the production critical path")

print("PASS R115 layout-search audit: exact required-owner projection, cropped child components with bounded LRU projections and bounded iterative candidate traversal.")
