from pathlib import Path

source = Path("src/main/java/ch/k42/metropolis/grid/urbanGrid/UrbanGrid.java").read_text(encoding="utf-8")

def require(fragment, message):
    if fragment not in source:
        raise SystemExit("FAIL: " + message)

require("final Set<Long> morphomosDissolveCandidates = new HashSet<>();",
        "crossing rollback must retain an exact candidate set")
require("for (int[] point : negative) rollback.morphomosDissolveCandidates.add",
        "negative route must be captured")
require("for (int[] point : positive) rollback.morphomosDissolveCandidates.add",
        "positive route must be captured")
require("rejectedMorphomosCells.addAll(rollback.morphomosDissolveCandidates)",
        "only rejected transactions may contribute candidates")
require("rejectedMorphomosCells.removeAll(stillAcceptedCrossingCells)",
        "shared accepted crossing routes must be protected")
require("this.dissolveRejectedCrossingMorphomosCells(rejectedMorphomosCells)",
        "rollback must invoke the bespoke second dissolve")
require("for (long key : candidates)",
        "second dissolve must iterate the exact candidate set")
require("plan.dissolvedAt(x, z)", "second dissolve must use the immutable street decision")
require("plan.regionFor(x, z)", "second dissolve must use the immutable Morphomos region")
require("this.creekPerimeterCells.remove(key)", "stale perimeter ownership must be released")
require("this.creekApproachCells.remove(key)", "stale approach ownership must be released")

method_start = source.index("private int dissolveRejectedCrossingMorphomosCells")
method_end = source.index("Does the road at (x, z)", method_start)
method = source[method_start:method_end]
for forbidden in ("for (int x = this.root.X", "for (int z = this.root.Y",
                  "convertRoadsToBridges(", "placeFromPlan("):
    if forbidden in method:
        raise SystemExit("FAIL: bespoke dissolve contains broad scan or bridge logic: " + forbidden)

print("R44 rejected-crossing Morphomos dissolve source audit PASS")
