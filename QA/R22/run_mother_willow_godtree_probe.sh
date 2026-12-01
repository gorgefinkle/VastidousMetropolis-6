#!/usr/bin/env sh
set -eu
OUT="${1:-target/qa-r22-willow}"
mkdir -p "$OUT"
javac -encoding UTF-8 -d "$OUT" \
  src/main/java/ch/k42/metropolis/grid/urbanGrid/forest/MotherWillowGeometry.java \
  src/main/java/ch/k42/metropolis/grid/urbanGrid/forest/MotherWillowBlockState.java \
  QA/R22/ch/k42/metropolis/grid/urbanGrid/forest/MotherWillowGodTreeProbe.java
java -Xmx4g -cp "$OUT" ch.k42.metropolis.grid.urbanGrid.forest.MotherWillowGodTreeProbe
