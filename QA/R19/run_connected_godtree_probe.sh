#!/bin/sh
set -eu
mkdir -p target/qa-r19-connected-tree
javac -d target/qa-r19-connected-tree \
  src/main/java/ch/k42/metropolis/grid/urbanGrid/forest/MotherWillowGeometry.java \
  src/main/java/ch/k42/metropolis/grid/urbanGrid/forest/MotherWillowBlockState.java \
  QA/R19/MotherWillowConnectedGodTreeProbe.java
java -Xmx3g -cp target/qa-r19-connected-tree ch.k42.metropolis.grid.urbanGrid.forest.MotherWillowConnectedGodTreeProbe
