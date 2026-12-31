#!/usr/bin/env python3
"""R127 source-level invariants for exact planning reuse and durable population retries."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]

def read(path):
    return (ROOT / path).read_text(encoding="utf-8")

def method(source, signature):
    start=source.index(signature)
    brace=source.index("{",start)
    depth=0
    for i in range(brace,len(source)):
        if source[i]=="{":
            depth+=1
        elif source[i]=="}":
            depth-=1
            if depth==0:
                return source[brace+1:i]
    raise AssertionError("unterminated method: "+signature)

sites=read("src/main/java/ch/k42/metropolis/grid/urbanGrid/river/BoundedRiverSites.java")
search=read("src/main/java/ch/k42/metropolis/grid/urbanGrid/river/CreekBankSpatialSearch.java")
axis=read("src/main/java/ch/k42/metropolis/grid/urbanGrid/river/BoundedHighwayAxis.java")
urban=read("src/main/java/ch/k42/metropolis/grid/urbanGrid/UrbanGrid.java")
layers=read("src/main/java/ch/k42/metropolis/grid/urbanGrid/wild/WildLayers.java")
forest=read("src/main/java/ch/k42/metropolis/grid/urbanGrid/forest/ForestGenerator.java")
ledger=read("src/main/java/ch/k42/metropolis/generator/DiskDeferredChunkQueue.java")
generator=read("src/main/java/ch/k42/metropolis/generator/MetropolisGenerator.java")
pom=read("pom.xml")
plugin=read("src/main/resources/plugin.yml")

derive=method(sites,"private Site deriveCandidate(")
assert "rules.beginCandidateTile(tx,tz)" in derive
assert "rules.beginCandidateRoute(river)" in derive
assert "fullCheckBudget" in derive and "rawProposalBudget" in derive
nearest=method(sites,"public synchronized double nearestBankDistanceBlocks(")
assert "CreekBankSpatialSearch.tilesWithinRadius" in nearest
assert "distanceToChunkEnvelope" in nearest
assert "river.distanceFromCenterBlock" in nearest and "river.widthAtBlock" in nearest
assert "KARST_WATER_SCAN_RADIUS" in read("src/main/java/ch/k42/metropolis/grid/urbanGrid/wild/WildGeography.java")
assert "KARST_WATER_NODE = 256" in read("src/main/java/ch/k42/metropolis/grid/urbanGrid/wild/WildGeography.java")

# The broad lane snapshot is bounded and per host tile. Candidate checks read
# that exact mask; the route rectangle list is cached once per origin tile.
assert "creekSiteHighwaySnapshots" in urban
assert "size()>128" in urban
assert "private HighwayNetwork.Snapshot siteSnapshot(" in urban
assert "candidateTileSnapshot=siteSnapshot(tileX,tileZ)" in urban
assert "HighwayNetwork.Snapshot lanes = candidateLanes();" in urban
assert "HighwayNetwork.Snapshot lanes=candidateLanes();" in urban
assert "highway.snapshot(bx-3,bz-3,bx+w+3,bz+h+3)" not in urban
assert "highway.snapshot(bx-2,bz-2,maxX+2,maxZ+2)" not in urban
assert "candidateRouteRectangles" in urban and "routeRectangles(river)" in urban
assert "BoundedHighwayAxis.completeCrossing(rectangles,river,x,z)" in urban
cross=method(axis,"public static boolean completeCrossing(Iterable<HighwayNetwork.Rect>")
assert "classify(rectangles" in cross and "river.isRiver" in cross

# CDF data is rebuilt at calibration updates. Per-cell start no longer loops
# over all prior biome shares; the output is tested against the original scan.
start=method(layers,"private int start(")
start_compact="".join(start.split())
assert "returnselectCommonBiome(unit,this.commonTotal,this.commonCumulative,this.commonFallback);" in start_compact
assert "for(intk=0;k<this.n;k++)" not in start_compact
calibrate=method(layers,"private void calibrate(")
assert calibrate.count("rebuildCommonStartDistribution()")>=2
assert "final int samples = 4096;" in calibrate and "it < 16" in calibrate

# This was only a diagnostic survey. Keep exact sampling logic callable from QA
# but never run it as a side-effect of first chunk decoration.
constructor=method(forest,"private WildField(long seed, boolean reportToServerLog, MetropolisGenerator generator)")
assert "sampleFinalPicker(" not in constructor
assert "int[] sampleFinalPicker(long seed, int sampleSide, int sampleStep)" in forest
assert "final int sampleSide = 96" not in constructor

# Existing markers are idempotently fsynced and counts reconciled on an empty
# counter. Placement cannot proceed until a durable marker is confirmed.
assert "public synchronized boolean contains(int x, int z)" in ledger
assert "reconcileCountsIfEmpty()" in ledger
enqueue=method(ledger,"public synchronized boolean enqueue(")
assert "forceFile(record)" in enqueue and "forceDirectory(record.getParent())" in enqueue
failure=method(generator,"private boolean populateComplete(")
assert "DURABLE-WRITE-FAILED" in failure
assert "trackDeferredPopulation(this.chunkX" not in failure
worker=method(generator,"public PlacementWorkQueue.Result drain()")
assert "deferred.contains(this.chunkX, this.chunkZ)" in worker
assert "deferred.enqueue(this.chunkX, this.chunkZ)" in worker
assert "no chunk placement attempted until marker fsync succeeds" in worker
assert any(f"<version>R{revision}</version>" in pom for revision in (127, 128, 129, 130, 131, 132, 133, 134))
assert any(f"<finalName>Metropolis_R{revision}_DEV</finalName>" in pom for revision in (127, 128, 129, 130, 131, 132, 133, 134))
assert any(f"version: R{revision}" in plugin for revision in (127, 128, 129, 130, 131, 132, 133, 134))

print("R127 hot-path and durable-population source audit: PASS")
