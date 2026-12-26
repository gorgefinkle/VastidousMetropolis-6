#!/usr/bin/env python3
"""R121 audit: watchdog and repeated registration paths must preserve scheduler state."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]

def read(path: str) -> str:
    return (ROOT / path).read_text(encoding="utf-8")

def method_body(source: str, signature: str) -> str:
    start = source.index(signature)
    brace = source.index("{", start)
    depth = 0
    for i in range(brace, len(source)):
        if source[i] == "{":
            depth += 1
        elif source[i] == "}":
            depth -= 1
            if depth == 0:
                return source[brace + 1:i]
    raise AssertionError(f"unterminated method: {signature}")

queue = read("src/main/java/ch/k42/metropolis/generator/PlacementWorkQueue.java")
signs = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/MunicipalSignPlacer.java")
parcels = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/PlacedParcels.java")
generator = read("src/main/java/ch/k42/metropolis/generator/MetropolisGenerator.java")
metadata = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/clipboard/DeferredSchematicMetadata.java")
overflow = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/SchematicOverflowDrain.java")
branch = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/provider/BranchGrowthDrain.java")
policy = read("src/main/java/ch/k42/metropolis/generator/ChunkyBackpressurePolicy.java")
pom = read("pom.xml")
descriptor = read("src/main/resources/plugin.yml")

# The shared recovery API creates absent jobs, reconciles only real dependency
# waits, and does not mutate empty-dependency retry or wait-for-signal records.
ensure = method_body(queue, "public static synchronized Handle ensure(")
assert "scope.reconcileDependencyReadiness(existing, required, satisfied)" in ensure
assert "scope.ensureTicker()" in ensure
reconcile = method_body(queue, "void reconcileDependencyReadiness(")
assert "handle.state != State.WAITING" in reconcile
assert "shouldActivateExistingDependencyWait(true, handle.dependencies, unresolved)" in reconcile
assert "handle.dependencies.isEmpty()" in reconcile
assert "retry deadlines or explicit" in reconcile
predicate = method_body(queue, "static boolean shouldActivateExistingDependencyWait(")
assert "waiting" in predicate
assert "existingDependencies != null && !existingDependencies.isEmpty()" in predicate
assert "unresolvedRequiredDependencies.isEmpty()" in predicate

# Municipal-sign initial enqueue, overlap re-enqueue and watchdog scan all use
# the same safe handle reconciliation. Only true readiness events call wake().
assert "PlacementWorkQueue.submit(" not in signs
assert "boolean initiallyActive" not in signs
sign_enqueue = method_body(signs, "private void enqueuePendingPlacementWork(")
assert "ensurePendingPlacementWork(kind, key, world)" in sign_enqueue
sign_ensure = method_body(signs, "private void ensurePendingPlacementWork(")
assert "PlacementWorkQueue.ensure(" in sign_ensure
sign_resume = method_body(signs, "public void resumePendingPlacementWork()")
assert "ensurePendingPlacementWork(" in sign_resume
assert "enqueuePendingPlacementWork(" not in sign_resume
wake_all = method_body(signs, "private void wakeAllPendingPlacementWork()")
assert "resumePendingPlacementWork()" in wake_all
assert "wakePendingPlacementWork(" in wake_all

# Parcel event registration and watchdog scans both reconcile dependencies.
# No duplicate callback may reactivate a retry-delayed job with submit/activate.
assert "PlacementWorkQueue.submit(" not in parcels
assert "PlacementWorkQueue.activate(" not in parcels
assert "PlacementWorkQueue.waitFor(" not in parcels
parcel_resume = method_body(parcels, "public void resumePendingPlacementWork(")
assert "ensurePortWork(work)" in parcel_resume
assert "ensureCutoutWork(work)" in parcel_resume
assert "PlacementWorkQueue.ensure(" in method_body(parcels, "private void ensurePortWork(")
assert "PlacementWorkQueue.ensure(" in method_body(parcels, "private void ensureCutoutWork(")
assert "ensurePortWork(existing == null ? work : existing)" in parcels
assert "ensureCutoutWork(existing == null ? work : existing)" in parcels

# Durable population scans preserve current handles; only explicit durable
# state transitions may intentionally move an existing population job.
scan = method_body(generator, "private void scanDeferredRecords()")
assert "retryMillis <= 0L, retryTicks, false" in scan
track = method_body(generator, "private void trackDeferredPopulation(")
assert "else if (forceTransition)" in track

# Metadata records are deduplicated before scheduling; overflow recovery only
# submits the durable ledger once, after the ledger was read successfully.
metadata_register = method_body(metadata, "synchronized void register(Path path)")
assert "registered.add(path)" in metadata_register
overflow_restore = method_body(overflow, "synchronized void restorePending()")
assert "diskLoaded) return" in overflow_restore
assert "for (Job job : jobs.values()) submit(job)" in overflow_restore

# Branch work parked for its owner signal remains event-driven.
assert "PlacementWorkQueue.Result.waitForSignal()" in branch
assert "PlacementWorkQueue.waitFor(handle, Set.of(), Long.MAX_VALUE);" in branch

# WAITING work never blocks Chunky; resume requires ACTIVE=0.
assert "public static final int QUEUE_RESUME = 0;" in policy
assert "return Math.max(0, activeQueue) == 0;" in policy

# Exactly one new Java 25 release identity.
assert "<version>R121</version>" in pom
assert "<finalName>Metropolis_R121_DEV</finalName>" in pom
assert "<maven.compiler.release>25</maven.compiler.release>" in pom
assert "version: R121" in descriptor

print("R121 placement watchdog, enqueue, and persistence-recovery audit: PASS")
