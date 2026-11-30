#!/bin/sh
set -eu
mkdir -p target/qa-mother-willow-godtree-r18
javac -d target/qa-mother-willow-godtree-r18 src/main/java/ch/k42/metropolis/grid/urbanGrid/forest/MotherWillowGeometry.java QA/R18/MotherWillowGodTreeFormProbe.java
java -Xmx1024m -cp target/qa-mother-willow-godtree-r18 ch.k42.metropolis.grid.urbanGrid.forest.MotherWillowGodTreeFormProbe
