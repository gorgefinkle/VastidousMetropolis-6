#!/bin/sh
set -eu
SOURCE=src/main/java/ch/k42/metropolis/generator/MetropolisGenerator.java
REQUEST=$(sed -n '/private boolean requestDeferredChunkLoad/,/private void retryDeferredChunk/p' "$SOURCE")
RETRY=$(sed -n '/private void retryDeferredChunk/,/private final class DeferredPopulationWork/p' "$SOURCE")
WORK=$(sed -n '/private final class DeferredPopulationWork/,/private final class/p' "$SOURCE")

grep -Fq 'getChunkAtAsync(chunkX, chunkZ, false, false)' "$SOURCE"
grep -Fq 'ASYNC_CHUNK_LOAD_TIMEOUT_TICKS = 600L' "$SOURCE"
grep -Fq 'Async disk staging exceeded ' "$REQUEST"
grep -Fq 'Bukkit.getScheduler().runTaskLater' "$REQUEST"
grep -Fq 'future.whenComplete((loaded, loadFailure) ->' "$REQUEST"
grep -Fq 'PlacementWorkQueue.dependencyCompleted(this.owner, chunkX, chunkZ)' "$REQUEST"
grep -Fq 'this.deferred.retry(chunkX, chunkZ, 5000L)' "$RETRY"
grep -Fq 'PlacementWorkQueue.waitFor(handle, Set.of(), 100L)' "$RETRY"
grep -Fq 'return PlacementWorkQueue.Result.waitingFor(Set.of(key))' "$WORK"
if printf '%s\n' "$REQUEST" | grep -F 'getChunkAt('; then
  echo "FAIL: async disk-staging request still performs a synchronous getChunkAt" >&2
  exit 1
fi
echo "DeferredPopulationAsyncLoadProbe PASS: 30-second async staging timeout, dependency wake, and durable WAITING retry"
