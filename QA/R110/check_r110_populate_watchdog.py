#!/usr/bin/env python3
"""R110 regression audit: population diagnostics must not trigger lazy world-layout solves."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]


def read(path: str) -> str:
    return (ROOT / path).read_text(encoding="utf-8")


def require(condition: bool, message: str) -> None:
    if not condition:
        raise SystemExit("FAIL R110 populate-watchdog audit: " + message)


forest = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/forest/ForestGenerator.java")
ctor_start = forest.index("private WildField(long seed, boolean reportToServerLog, MetropolisGenerator generator)")
ctor_end = forest.index("private void applyLowBiomeWaterSetback", ctor_start)
constructor = forest[ctor_start:ctor_end]

require("final int sampleSide = 96" not in constructor
        and "this.pick(x, z, roll)" not in constructor,
        "WildField construction must not run a global sample through the production picker")
require("this.biomes.realisedShares()" in constructor,
        "the inexpensive calibrated biome-share report must remain available")
require("new CityDistance(layout, cap)" in constructor,
        "normal city/farm keep-away must remain configured for real terrain requests")
kept_start = forest.index("private double[] kept(int x, int z)")
kept_end = forest.index("double[] sharp(int x, int z)", kept_start)
require("this.civil.at(x,z)" in forest[kept_start:kept_end],
        "normal per-column biome selection must continue applying CityDistance")
require("this.waterSetbackReady = this.generatorRef != null;" in constructor,
        "live Bloomlands water clearance must still be enabled after construction")

generator = read("src/main/java/ch/k42/metropolis/generator/MetropolisGenerator.java")
require("private static final int MAX_NESTED_POPULATES = 3;" in generator
        and "if (level >= MAX_NESTED_POPULATES)" in generator
        and "this.defer(chunk);" in generator,
        "the durable nested-population deferral guard must remain intact")

print("PASS R110 populate-watchdog audit: constructor diagnostics no longer trigger lazy layout solves; live keep-away and queue guards remain.")
