#!/bin/sh
set -eu
SOURCE=src/main/java/ch/k42/metropolis/generator/MetropolisGenerator.java
REQUEST=$(sed -n '/private boolean requestDeferredChunkLoad/,/private void retryDeferredChunk/p' "$SOURCE")
RETRY=$(sed -n '/private void retryDeferredChunk/,/private final class DeferredPopulationWork/p' "$SOURCE")
WORK=$(sed -n '/private final class DeferredPopulationWork/,/private final class/p' "$SOURCE")

contains() {
  printf '%s\n' "$1" | grep -Fq -- "$2"
}

grep -Fq 'getChunkAtAsync(chunkX, chunkZ, false, false)' "$SOURCE"
grep -Fq 'ASYNC_CHUNK_LOAD_TIMEOUT_TICKS = 600L' "$SOURCE"
contains "$REQUEST" 'Async disk staging exceeded '
contains "$REQUEST" 'Bukkit.getScheduler().runTaskLater'
contains "$REQUEST" 'future.whenComplete((loaded, loadFailure) ->'
contains "$REQUEST" 'PlacementWorkQueue.dependencyCompleted(this.owner, chunkX, chunkZ)'
contains "$RETRY" 'this.deferred.retry(chunkX, chunkZ, 5000L)'
contains "$RETRY" 'PlacementWorkQueue.waitFor(handle, Set.of(), 100L)'
contains "$WORK" 'return PlacementWorkQueue.Result.waitingFor(Set.of(key))'
if contains "$REQUEST" 'getChunkAt('; then
  echo "FAIL: async disk-staging request still performs a synchronous getChunkAt" >&2
  exit 1
fi
echo "DeferredPopulationAsyncLoadProbe PASS: 30-second async staging timeout, dependency wake, and durable WAITING retry"
