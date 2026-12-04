#!/bin/sh
set -eu
mkdir -p target/qa-mother-willow-godtree
javac -d target/qa-mother-willow-godtree src/main/java/ch/k42/metropolis/grid/urbanGrid/forest/MotherWillowGeometry.java QA/R17/MotherWillowGodTreeProbe.java
java -Xmx768m -cp target/qa-mother-willow-godtree ch.k42.metropolis.grid.urbanGrid.forest.MotherWillowGodTreeProbe
