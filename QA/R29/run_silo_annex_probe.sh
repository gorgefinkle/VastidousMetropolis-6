#!/usr/bin/env sh
set -eu
ROOT="$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)"
OUT="$ROOT/target/qa-r29-silo-annex"
mkdir -p "$OUT"
javac -Xlint:all -d "$OUT" \
  "$ROOT/src/main/java/ch/k42/metropolis/grid/urbanGrid/farm/FarmRandom.java" \
  "$ROOT/src/main/java/ch/k42/metropolis/grid/urbanGrid/farm/FarmSiloAnnexGeometry.java" \
  "$ROOT/QA/R29/SiloAnnexGeometryProbe.java"
java -cp "$OUT" ch.k42.metropolis.grid.urbanGrid.farm.SiloAnnexGeometryProbe
python3 "$ROOT/QA/R29/check_silo_annex_integration.py"
