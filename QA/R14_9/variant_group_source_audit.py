from pathlib import Path

cfg = Path("src/main/java/ch/k42/metropolis/grid/urbanGrid/config/SchematicConfig.java").read_text()
district = Path("src/main/java/ch/k42/metropolis/grid/urbanGrid/districts/District.java").read_text()
urban = Path("src/main/java/ch/k42/metropolis/grid/urbanGrid/UrbanGrid.java").read_text()
weights = district[district.index("private List<Integer> getWeights("):district.index("/**", district.index("private List<Integer> getWeights("))]

def require(condition, message):
    print(("PASS" if condition else "FAIL") + ": " + message)
    if not condition:
        raise SystemExit(1)

dense_start = cfg.index("public String getDenseResidentialFamilyKey()")
dense_end = cfg.index("\n   public int getOddsOfAppearance()", dense_start)
dense_method = cfg[dense_start:dense_end]

require("getCloneRadiusVariantKey()" in cfg and "CloneRadiusIdentity.variantGroupKey(this.variantGroup)" in cfg,
        "CONFIG variantGroup becomes a normalized hard-clone identity")
require("variantGroup" not in dense_method,
        "variantGroup no longer changes Dense Residential family locking")
require("hasHardCloneNeighbour(neighbours, clip)" in district
        and "CloneRadiusIdentity.sameFamily(" in district,
        "normal BUILD hard clone-radius check compares exact files and explicit families")
require("cloneVariantKey.equals(c.getConfig().getCloneRadiusVariantKey())" in district,
        "rejecting a family member removes every rotation/config candidate in that family")
require("nearbyCloneKeys.contains(c.getConfig().getCloneRadiusVariantKey())" in urban
        and "nearbyLandmarkCloneKeys.contains(c.getConfig().getCloneRadiusVariantKey())" in urban,
        "landmarks enforce family identity in local and persistent clone-radius indexes")
require("getPlacementWeights(" in weights and "variantGroup" not in weights,
        "selection weighting remains independent of variantGroup")
print("VariantGroupHardCloneRadiusSourceAudit PASS")
