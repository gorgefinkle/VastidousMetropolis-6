#!/bin/sh
set -eu
LAYOUT=src/main/java/ch/k42/metropolis/grid/urbanGrid/farm/FarmLayout.java
HOUSE=src/main/java/ch/k42/metropolis/grid/urbanGrid/farm/FarmHouse.java
BUNKER=src/main/java/ch/k42/metropolis/grid/urbanGrid/farm/FarmBunker.java
PAINTER=src/main/java/ch/k42/metropolis/grid/urbanGrid/farm/FarmPainter.java

grep -Fq 'boolean cellar = this.extra.nextInt(100) < 42;' "$LAYOUT"
grep -Fq 'new FarmHouse(home[0] + 3, home[1] + 3, h, this.seed,' "$LAYOUT"
grep -Fq 'this.planHiddenBunker(gy, used);' "$LAYOUT"
grep -Fq 'this.planMissileSilo(gy, used);' "$LAYOUT"
grep -Fq 'new FarmBunker(cx, cz, gy[a][c], this.seed' "$LAYOUT"
grep -Fq 'new FarmMissileSilo(' "$LAYOUT"
grep -Fq 'this.markUsed(used,a,a+1,c,c+1);' "$LAYOUT"
grep -Fq 'this.markUsed(used, a, a + surfaceFootprint - 1,' "$LAYOUT"
grep -Fq 'findSpot(this.extra, 16, 16, 3,' "$LAYOUT"

grep -Fq 'if(this.cellar) paintCellar(p);' "$HOUSE"
grep -Fq 'private void paintCellar(FarmPainter p)' "$HOUSE"
grep -Fq 'cellarSet(p,cx,cz,3,y,1,FarmPainter.LADDER,4);' "$HOUSE"
grep -Fq 'flush closed pantry-floor hatch' "$HOUSE"

grep -Fq 'int width=this.variant==0?9:this.variant==1?15:19;' "$BUNKER"
grep -Fq 'int length=this.variant==0?9:this.variant==1?11:15;' "$BUNKER"
grep -Fq 'int depth=this.variant==0?6:this.variant==1?8:11;' "$BUNKER"
grep -Fq 'p.set(hatchX+1,y,hatchZ,wall,0);' "$BUNKER"
grep -Fq 'p.set(hatchX,y,hatchZ,FarmPainter.LADDER,4);' "$BUNKER"
grep -Fq 'p.set(hatchX,this.h+1,hatchZ,FarmPainter.HAY,0);' "$BUNKER"

grep -Fq 'this.minY = chunk.getWorld().getMinHeight();' "$PAINTER"
grep -Fq 'this.deepPaneScan > 0' "$PAINTER"

# The missile-silo implementation is intentionally shipped as the exact R57
# source overlay and compiled by Maven; audit the archive and its geometry.
python3 QA/R81/check_r81_minimal_silo.py
echo "FarmUndergroundSitesProbe PASS: optional root cellars, concealed bunkers, and archived underground missile silo"
