#!/usr/bin/env python3
"""R121 audit: watchdog recovery cannot reset shared placement scheduling state."""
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

# Queue API: watchdog ensure is distinct from submit/activate and preserves
# retry timers (empty dependency sets) and explicit wait-for-signal states.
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

# Municipal sign periodic recovery uses ensure; an actual CraftEngine-ready
# event explicitly wakes the retained work after registration.
sign_resume = method_body(signs, "public void resumePendingPlacementWork()")
assert "ensurePendingPlacementWork(" in sign_resume
assert "enqueuePendingPlacementWork(" not in sign_resume
sign_ensure = method_body(signs, "private void ensurePendingPlacementWork(")
assert "PlacementWorkQueue.ensure(" in sign_ensure
wake_all = method_body(signs, "private void wakeAllPendingPlacementWork()")
assert "resumePendingPlacementWork()" in wake_all
assert "wakePendingPlacementWork(" in wake_all

# Parcel watchdog no longer calls event-registration helpers that overwrite
# state. Those event paths remain available for genuine chunk/load signals.
parcel_resume = method_body(parcels, "public void resumePendingPlacementWork(")
assert "ensurePortWork(work)" in parcel_resume
assert "ensureCutoutWork(work)" in parcel_resume
assert "registerPortWork(work" not in parcel_resume
assert "registerCutoutWork(work)" not in parcel_resume
assert "PlacementWorkQueue.ensure(" in method_body(parcels, "private void ensurePortWork(")
assert "PlacementWorkQueue.ensure(" in method_body(parcels, "private void ensureCutoutWork(")
assert "PlacementWorkQueue.activate(handle)" in method_body(parcels, "private void registerPortWork(")
assert "PlacementWorkQueue.waitFor(handle" in method_body(parcels, "private void registerCutoutWork(")

# Other recovery adapters must retain their existing safeguards:
# deferred-population disk scans don't force a transition on existing handles;
# metadata registration is deduplicated; overflow restoration is one-shot.
scan = method_body(generator, "private void scanDeferredRecords()")
assert "retryMillis <= 0L, retryTicks, false" in scan
track = method_body(generator, "private void trackDeferredPopulation(")
assert "else if (forceTransition)" in track
metadata_register = method_body(metadata, "synchronized void register(Path path)")
assert "registered.add(path)" in metadata_register
overflow_restore = method_body(overflow, "synchronized void restorePending()")
assert "diskLoaded) return" in overflow_restore
assert "for (Job job : jobs.values()) submit(job)" in overflow_restore
assert "PlacementWorkQueue.Result.waitForSignal()" in branch

# Chunky continues to ignore WAITING and only resumes with an empty ACTIVE queue.
assert "public static final int QUEUE_RESUME = 0;" in policy
assert "return Math.max(0, activeQueue) == 0;" in policy

# One release identity, Java 25.
assert "<version>R121</version>" in pom
assert "<finalName>Metropolis_R121_DEV</finalName>" in pom
assert "<maven.compiler.release>25</maven.compiler.release>" in pom
assert "version: R121" in descriptor

print("R121 placement watchdog and related recovery source audit: PASS")
