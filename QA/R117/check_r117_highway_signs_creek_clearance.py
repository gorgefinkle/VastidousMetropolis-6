#!/usr/bin/env python3
"""R117 source-level acceptance checks for bend signage, sign facing and creek spacing."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]

def read(path):
    return (ROOT / path).read_text(encoding="utf-8")

def require(condition, message):
    if not condition:
        raise SystemExit("FAIL R117 highway/creek audit: " + message)

policy = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/HighwayOverheadSignPolicy.java")
placer = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/HighwayOverheadSignPlacer.java")
road_shapes = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/layout/RoadShapes.java")
municipal = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/MunicipalSignPlacer.java")
sites = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/river/BoundedRiverSites.java")
clearance = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/river/CreekHighwayClearancePolicy.java")
urban_grid = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/UrbanGrid.java")
river_config = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/river/RiverConfig.java")
plugin_config = read("src/main/java/ch/k42/metropolis/plugin/PluginConfig.java")
config = read("src/main/resources/config.yml")
legacy_probe = read("QA/R99/HighwayOverheadSignPolicyProbe.java")

# The proven straight-through T branch must retain its existing ownership,
# direction calculation and order. Bend handling is a separate branch.
require('if (name.startsWith("HIGHWAY_T_")) return true;' in policy,
        "straight-T incoming lane eligibility changed")
require("incomingTrafficDirections(" in policy and "streetJoins &&" in policy,
        "straight-T through-plus-road approach policy changed")
require("HighwayNetwork.bendInfo(mask, chunkX, chunkZ)" in placer
        and "bendApproaches(" in placer,
        "placer must resolve a bend as a four-cell junction")
require("roadShapes.highwayBendStreetJoinMaskAt(" in placer,
        "bend approaches must obtain the same supported side-road joins as the schematic")
require("public boolean highwayBendStreetJoinMaskAt(int x, int z, int[] bend)" in road_shapes
        and "streetJoinsAt(x, z, DX[side], DZ[side])" in road_shapes
        and "outwardA" in road_shapes and "outwardB" in road_shapes,
        "RoadShapes must limit bend street joins to the exact outward sides used by HighwayPieces.resolveBend")
require("public boolean isStreetJoinAt(int x, int z, int direction)" in road_shapes,
        "RoadShapes physical street-join query is missing")
require("BEND_STRAIGHT" in policy and "BEND_OUTER" in policy and "BEND_INNER" in policy,
        "all bend roles must have explicit sign ownership")
candidate_policy = policy[policy.index("static boolean isCandidate("):policy.index("static List<Approach> bendApproaches(")]
require("HIGHWAY_TIN_" not in candidate_policy,
        "a TIN schematic alone must not trigger phantom bend signage")
require("bend without" not in legacy_probe.lower()
        and "exactly three separate approach gantries" in legacy_probe,
        "bend probe must include the three-approach corner case")
require("requireNoApproachOverlap(bendStraight" in legacy_probe
        and "requireNoApproachOverlap(outerTurn" in legacy_probe,
        "bend sign supports and boards need overlap regressions")

# Board facing is the source of truth for the front-panel TextDisplay anchor.
process = municipal[municipal.index("private int processPendingHighwaySign(String key) {"):
                    municipal.index("private int processPendingHighwaySigns() {")]
require("existing || CraftEngineBlocks.place" not in process,
        "existing highway blocks must not short-circuit facing updates")
require("if (!isHighwaySignBlockFacing(board, wantedFacing))" in process,
        "existing generated highway blocks must be rewritten when their facing is stale")
require("isSignBlockOfKind(board, SignKind.HIGHWAY)"
        " && isHighwaySignBlockFacing(board, wantedFacing)" in process,
        "text must not be placed until the board's requested facing is verified")
require("private static boolean isHighwaySignBlockFacing(Block block, Direction expected)" in municipal
        and "state.get(facing) == expected" in municipal,
        "facing verification helper is missing")
labels = municipal[municipal.index("private int spawnHighwayLabelDisplays(Block block, int faceDirection,"):
                   municipal.index("private static int highwayDirectionFromProperties")]
require("double faceOffset = 0.518d;" in labels,
        "text must sit 0.018 blocks beyond the model's visible front plane")
require("positionMatches && scaleMatches" in labels and "wrapDegrees(actual.getYaw() - frontYaw)" in labels,
        "stale highway text position and rotation must be repaired")

# The origin search prefers the requested separation but falls back to the
# best otherwise-valid candidate; no creek is rejected only for being nearby.
require("default int highwayClearanceChunks(" in sites,
        "Rules must expose measured highway clearance")
require("bestClearance" in sites and "bestSite" in sites
        and "clearance>=preferredClearance" in sites,
        "valid creek origin candidates must be ranked by highway clearance")
require("ownership.audit()" in sites,
        "creek ownership audit must still gate every candidate")
require("nearestClearanceChunks" in urban_grid
        and "creekOriginHighwayClearanceChunks" in river_config
        and "pathCreekOriginHighwayClearanceChunks" in plugin_config,
        "creek highway-clearance preference must be wired through runtime config")
require("creekOriginHighwayClearanceChunks: 3" in config,
        "default preferred clearance must be three chunks")
require("creekOriginSpacingChunks: 120" in config,
        "existing 120-chunk creek-origin spacing must remain unchanged")
require("Chebyshev chunk distance" in clearance
        and "return radius + 1;" in clearance,
        "clearance geometry must handle diagonal and no-nearby-highway cases")
require("park-plus-perimeter-road rectangle" in clearance,
        "clearance must include the origin park's perimeter road")

print("PASS R117 highway bend ownership, straight-T preservation, board-facing text anchor and creek-origin highway clearance.")
