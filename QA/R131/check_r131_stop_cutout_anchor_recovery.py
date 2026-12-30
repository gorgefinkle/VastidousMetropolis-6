#!/usr/bin/env python3
"""R131 source gate for generated-but-unloaded cutout STOP anchor recovery."""
from pathlib import Path
ROOT=Path(__file__).resolve().parents[2]
def read(path): return (ROOT/path).read_text(encoding="utf-8")
def method(source,signature):
    start=source.index(signature); brace=source.index("{",start); depth=0
    for i in range(brace,len(source)):
        if source[i]=="{": depth+=1
        elif source[i]=="}":
            depth-=1
            if depth==0:return source[brace+1:i]
    raise AssertionError("unterminated method: "+signature)

signs=read("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/MunicipalSignPlacer.java")
flags=read("src/main/java/ch/k42/metropolis/grid/urbanGrid/provider/ChunkPopulationFlags.java")
policy=read("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/CutoutStopChunkReadiness.java")
assert "import ch.k42.metropolis.grid.urbanGrid.provider.ChunkPopulationFlags;" in signs
ensure=method(signs,"private void ensurePendingPlacementWork(")
cutout=ensure[ensure.index("case CUTOUT_STOP ->"):ensure.index("case LEGACY_STOP_REPAIR ->")]
assert "world.isChunkGenerated(" in cutout
assert "ChunkPopulationFlags.isComplete(" in cutout
assert "CutoutStopChunkReadiness.mayActivateDependency(" in cutout
assert "roadKey.equals(anchorKey)" in cutout

drain=method(signs,"private PlacementWorkQueue.Result drainCutoutStop()")
assert "ensureCutoutChunkPopulationComplete(" in drain
assert "roadChunkFinished()" in drain
assert "CutoutStopChunkReadiness.dependenciesSatisfied(" in drain
assert "STOP_CUTOUT_WAITING" in drain
assert "anchorGenerated=" in drain and "anchorComplete=" in drain
assert "return roadKey == anchorKey" not in drain

loader=method(signs,"private boolean ensureCutoutChunkPopulationComplete(")
assert "world.isChunkGenerated(" in loader
assert "world.getChunkAt(" in loader
assert "ChunkPopulationFlags.isComplete(" in loader
assert "PlacementWorkQueue.dependencyCompleted(chunk.getWorld(), chunk.getX(), chunk.getZ());" in flags
assert "chunk.getPersistentDataContainer().set(key, PersistentDataType.BYTE, complete ? (byte) 1 : (byte) 0);" in flags
assert "mayActivateDependency" in policy and "dependenciesSatisfied" in policy
print("R131 generated-but-unloaded STOP anchor recovery source gate: PASS")
