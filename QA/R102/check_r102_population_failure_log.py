#!/usr/bin/env python3
"""Population lifecycle failure-report and false-success regression checks."""
from __future__ import annotations

from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]


def read(path: str) -> str:
    return (ROOT / path).read_text(encoding="utf-8")


def require(ok: bool, message: str) -> None:
    if not ok:
        raise SystemExit("FAIL population failure log audit: " + message)


report = read("src/main/java/ch/k42/metropolis/generator/PopulationFailureLog.java")
generator = read("src/main/java/ch/k42/metropolis/generator/MetropolisGenerator.java")
overflow = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/SchematicOverflowDrain.java")
river = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/RiverParcel.java")
boat = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/OceanBoatParcel.java")
boat_tail = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/OceanBoatTailParcel.java")
port = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/OceanPortParcel.java")
port_tail = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/OceanPortTailParcel.java")
port_inland = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/OceanPortInlandParcel.java")
empty = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/EmptyParcel.java")
ocean = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/OceanParcel.java")
morphomos = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/MorphomosParcel.java")
urban = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/UrbanGrid.java")
plugin = read("src/main/java/ch/k42/metropolis/plugin/MetropolisPlugin.java")

# The uploaded file is separate from the shared console, append-only, bounded,
# stack-rich, and contains enough ownership information to diagnose the parcel.
for value, label in (
    ('resolve("population-failures.log")', "dedicated uploadable filename"),
    ('resolve("population-failures.previous.log")', "rotated prior file"),
    ("MAX_LOG_BYTES", "bounded file size"),
    ("REPEAT_REPORT_INTERVAL", "repeat-failure throttling"),
    ("Instant.now()", "timestamp"),
    ("Thread.currentThread().getName()", "origin thread"),
    ("world-uuid:", "world identity"),
    ("world-seed:", "seed"),
    ('"stage: "', "population stage"),
    ('"chunk: ["', "chunk coordinates"),
    ('"parcel-class: "', "owning parcel class"),
    ('"parcel-anchor: ["', "parcel anchor"),
    ('"parcel-footprint-chunks: "', "parcel footprint"),
    ('"parcel-context: "', "parcel context"),
    ('"schematic-group: "', "schematic group"),
    ('"root-cause: "', "root exception"),
    ('"stack-trace:', "full stack trace"),
    ("StandardOpenOption.APPEND", "append-only write"),
    ("catch (Throwable formattingFailure)", "logger fallback must not mask an original population failure"),
    ('"diagnostic-format-failure: "', "partial diagnostic-format fallback"),
):
    require(value in report, label + " must be present in the separate failure report")

require("PopulationFailureLog.initialize(this)" in plugin
        and "No population failures have been recorded in this session yet." in report
        and "PopulationFailureLog.recordFailure" in generator
        and "PopulationFailureLog.recordFailure" in overflow
        and "PopulationFailureLog.recordFailure" in river
        and "PopulationFailureLog.recordWarning" in boat,
        "the log must exist from startup and receive ordinary, overflow, delayed river and ancillary boat failures")
require("Grid grid = null;" in generator
        and "Parcel parcel = null;" in generator
        and "parcel = urbanGrid.getParcel(chunk.getX(), chunk.getZ());" in generator
        and "stage, grid, parcel, failure" in generator
        and 'parcel == null ? "<unresolved>" : parcel.getClass().getSimpleName()' in generator,
        "the primary catcher must retain and report the exact owning parcel and current stage")
require('"nested-population deferral"' in generator,
        "a nested-populate disk enqueue failure must be reported separately")
require('"deferred chunk async disk staging timeout"' in generator
        and '"deferred chunk disk load"' in generator
        and '"deferred population disk staging"' in generator
        and '"deferred population completion / queue acknowledgement"' in generator,
        "deferred queue load, staging and retry acknowledgement failures must be recorded")

# A failed overflow slice may not be dropped: report it while retaining/requeueing the job.
require("PopulationFailureLog.recordFailure" in overflow
        and '"schematic overflow slice"' in overflow
        and '"schematic overflow owner resolution"' in overflow
        and "PopulationFailureLog.recordWarning" in overflow
        and '"schematic overflow queue record parsing"' in overflow
        and "jobs.addLast(job);" in overflow
        and "persistQueueQuietly();" in overflow,
        "overflow paste, unresolved-owner and malformed-queue failures must reach the report while jobs stay retained")

# Previously swallowed boat failure: a failed paste must bubble to populateComplete().
require("Ocean boat schematic paste failed" in boat
        and "throw new IllegalStateException" in boat
        and "catch (Exception e)" in boat,
        "boat schematic paste failures must escape to the primary population failure handler")
require("Ocean boat tail reservation missing" in boat
        and "tail.carveForBoat(generator);" in boat,
        "a missing boat-tail parcel must fail visibly instead of silently skipping its water carve")
require(boat_tail.index("carveChunk(generator, chunk);") < boat_tail.index("this.carved = true;"),
        "boat tail must set its carved flag only after terrain carving succeeds")

# Previously swallowed port reservation failures: missing owner/tail work must fail.
require("Ocean port tail reservation missing" in port
        and "Ocean port inland reservation missing" in port
        and "tail.carveForPort(generator);" in port
        and "inland.carveForPort(generator);" in port,
        "missing port tails and inland reservations must throw with the failed coordinates")
require(port_tail.index("super.carveChunk(generator, chunk);") < port_tail.index("carved = true;")
        and port_inland.index("super.carveChunk(generator, chunk);") < port_inland.index("carved = true;"),
        "port tail carved flags must be set only after successful carving")

# Delayed river wall tasks run after the main population hook; failures must
# therefore explicitly enter the same report rather than being lost to console-only output.
require("PopulationFailureLog.recordFailure" in river
        and '"delayed river highway wall / drain repair"' in river
        and "catch (Throwable failure)" in river,
        "the delayed highway wall/drain task must report exceptions after populate() returns")

# A deliberate empty parcel is still a successful no-op and must release
# neighbour growth dependencies instead of remaining permanently unpopulated.
require("this.markPopulated();" in empty,
        "EmptyParcel must acknowledge its intentional no-op population")
require("Ocean parcel has no initialized world" in ocean
        and "if (world == null)" in ocean
        and "throw new IllegalStateException" in ocean,
        "ordinary OceanParcel must not silently return and let the wrapper accept an uncarved chunk")
require("Morphomos parcel has no initialized world" in morphomos
        and "generator.getWorld() == null" in morphomos
        and "throw new IllegalStateException" in morphomos,
        "Morphomos forest/farm parcel must not acknowledge population without a world")
require("p.populate(this.generator, chunk);" in urban
        and "p.postPopulate(this.generator, chunk);" in urban,
        "the top-level wrapper must still invoke both parcel phases")

print("PASS population report and lifecycle audit: stage/parcel attribution, stack capture, retries, boat/port false-success paths and delayed repair failures.")
