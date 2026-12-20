#!/usr/bin/env python3
"""Source contract for the R107 full road-network self-audit."""
from pathlib import Path
import re

ROOT = Path(__file__).resolve().parents[2]
def read(path): return (ROOT / path).read_text(encoding="utf-8")
def require(ok, message):
    if not ok: raise SystemExit("FAIL R107 road self-audit contract: " + message)

rural = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/layout/RuralBoundaryLinks.java")
probe = read("src/test/java/ch/k42/metropolis/grid/urbanGrid/layout/RuralBoundaryLinksProbe.java")
audit = read("QA/R107/RoadNetworkSelfAudit.java")
workflow = read(".github/workflows/r109-build.yml")
require("isCreekPlanningOnlyDryAt" in rural
        and "physicalWaterZone(water.at(x, z), planningOnlyDry)" in rural,
        "rural-boundary ownership must distinguish physical water from dry creek reservations")
require("physicalWaterZone(true, true)" in probe and "physicalWaterZone(true, false)" in probe,
        "the real-water/dry-envelope truth table must be covered")
for term in (
    "new TestCase(3924616395535647661L, 0, 150, 768",
    "new TestCase(4199295574049237295L",
    "new TestCase(13L",
    "new TestCase(1L",
    "layout.setBlockSlack(BLOCK_SLACK)",
    "private static final int MIN_BLOCK = 7, MAX_BLOCK = 14, BLOCK_SLACK = 3, PITCH = 99;",
    "MIN_ALLOWED_BLOCK = Math.max(2, MIN_BLOCK - BLOCK_SLACK)",
    "MAX_ALLOWED_BLOCK = MAX_BLOCK + BLOCK_SLACK",
    "block.width() < MIN_ALLOWED_BLOCK || block.width() > MAX_ALLOWED_BLOCK",
    'new TestCase(-7703867191914166154L, 32, 32, 64, false, "R109-watchdog-crash-seed")',
    "WorldLayouts.forSeed(test.seed)",
    "HighwayNetworks.forSeed(test.seed)",
    "new ContextProviderSimplex(test.seed, loadUploadedContextConfig())",
    "DistrictContextAssigner assigner = zoning.getDistrictAssigner()",
    "assigner.assign(bx, bz, sx, sz, minX, minZ, maxX, maxZ, noPriorTile, null).contexts",
    'Path.of("QA/R109/contexts-provided.json")',
    "new Gson().fromJson(Files.readString(path, StandardCharsets.UTF_8), ContextConfig.class)",
    "PlanRegions morphomos = shapes.regions()",
    "morphomos.dissolvedAt(x, z)",
    "morphomos.regionFor(x, z)",
    "WildernessFeatures.install(test.seed)",
    "WildernessFeatures.prepareForTile(test.seed, x0, z0)",
    "layout.requireCompleteArea(x0, z0, x1, z1)",
    'setPluginConfig("forestGenerate", true)',
    'System.setProperty("metropolis.auditContinueOnFailedDomain", "true")',
    "layout.setZoner",
    "new RoadShapes(layout, highway)",
    "PieceOpenness.sides",
    "nonReciprocalOpenEdges",
    "finalDoubleWindows",
    "finalParallelBesideHighway",
    "incompleteFrameCells",
    "uncoveredBlockCells",
):
    require(term in audit, "full audit is missing " + term)
context_fixture = read("QA/R109/contexts-provided.json")
for term in ('"scale": 1.0', '"scatterScale": 0.05', '"recurseScale": 5.0',
             '"contextType": "FOREST"', '"contextType": "FARM"'):
    require(term in context_fixture, "uploaded contexts fixture must retain " + term)
config = read("src/main/resources/config.yml")
for key, expected in (("blockSize", 14), ("blockSizeMin", 7), ("blockSizeSlack", 3)):
    require(re.search(rf"(?m)^\s*{key}:\s*{expected}(?:\s|$)", config) is not None,
            f"production config {key} must remain {expected} for this audit")
require("runWithTimeout(test, caseTimeoutMillis)" in audit
        and '"R109-watchdog-crash-seed".equals(test.name)' in audit
        and "? 180_000L : 720_000L" in audit
        and '"Road-network audit case " + test.name + " exceeded "' in audit
        and "Thread worker = workerThread.get()" in audit
        and "worker.getStackTrace()" in audit
        and "AUDIT WORKER STACK BEGIN" in audit
        and "AUDIT WORKER STACK END" in audit,
        "every broad stress seed must have a named deadline and a captured worker stack on timeout")
require("RoadNetworkSelfAudit.java" in workflow
        and "Metropolis_R109_Crash_Seed_Audit.txt" in workflow
        and "Metropolis_R109_Road_Network_Self_Audit.txt" in workflow,
        "the isolated crash-seed audit and broader multi-seed audit must both run and publish reports")
require("--crash-seed-only" in workflow and "--skip-crash-seed" in workflow,
        "the exact watchdog seed must run separately from the broad stress cases")
require(workflow.count("RoadNetworkSelfAudit") >= 3, "both audit invocations must compile and execute")
require("int roadFailures()" in audit and "int coverageWarnings()" in audit,
        "surviving-road failures must be separate from coverage warnings")
road_failures = audit[audit.index("int roadFailures()"):audit.index("int coverageWarnings()")]
require("failedDomains" in road_failures
        and "rawDoubleWindows" not in road_failures
        and "rawParallelBesideHighway" not in road_failures,
        "every exact-carve fallback domain must fail acceptance, while raw patterns retired before rendering stay separate")
coverage_warnings = audit[audit.index("int coverageWarnings()"):audit.index("public static void main")]
require("failedDomains" not in coverage_warnings
        and "rawDoubleWindows" in coverage_warnings
        and "rawParallelBesideHighway" in coverage_warnings,
        "coverage warnings must exclude failed exact-carve domains and report only retired raw patterns")
require("m.roadFailures()" in audit and "m.coverageWarnings()" in audit
        and "TOTAL ROAD GRAPH" in audit
        and "SEPARATE COVERAGE WARNINGS" in audit,
        "the report must explicitly expose road failures and independent coverage warnings")
print("PASS R107 full road-network self-audit source contract.")
