from pathlib import Path

layout = Path("src/main/java/ch/k42/metropolis/grid/urbanGrid/farm/FarmLayout.java").read_text()
geometry = Path("src/main/java/ch/k42/metropolis/grid/urbanGrid/farm/FarmAbandonedSiloGeometry.java").read_text()
feature = Path("src/main/java/ch/k42/metropolis/grid/urbanGrid/farm/FarmAbandonedSilo.java").read_text()

assert "private void planAbandonedSilo" in layout
assert "static final int EXTENT = 35;" in geometry
assert "final int surfaceFootprint = 6;" in layout
assert "new FarmAbandonedSilo(" in layout
assert "facilityType" not in layout
assert "facilityType" not in feature
assert "FacilityType" not in geometry
for obsolete in ("paintFacilityShell", "paintFacilityPartitions", "paintFacilityFurnishings",
                 "furnishLaboratory", "furnishShelter", "paintLowerConnector",
                 "clearFacility", "facilityBase"):
    assert obsolete not in geometry, obsolete
assert "paintMonumentalHatch();" in geometry
assert "paintProtectedAccessLanding();" in geometry
assert "paintFlooding();" in geometry
assert "TNT = 46" in geometry
assert "TIER_TOP" in geometry
assert "chest(0, bottom + 2, 0, 2, 7319, TIER_TOP);" in geometry
assert "painter.chestGuaranteed(x, y, z, facing, salt, tier);" in feature
painter = Path("src/main/java/ch/k42/metropolis/grid/urbanGrid/farm/FarmPainter.java").read_text()
assert "void chestGuaranteed(" in painter
guaranteed = painter.split("void chestGuaranteed(", 1)[1]
assert "isChestRenaming" not in guaranteed
assert "put(p[0], bottom + 2, p[1], TNT, 0);" in geometry
assert "radius > 5.2" in geometry
assert "0.1.49-R33-Silo-Rocket-Loot-DEV" in Path("pom.xml").read_text()
plugin_yml = Path("src/main/resources/plugin.yml").read_text()
assert "0.1.49-R33-Silo-Rocket-Loot-DEV" in plugin_yml
assert "R33 rocket cargo, no underground silo facility" in plugin_yml
assert "R32 grounded greenhouse decorations" not in plugin_yml
assert "Metropolis_R33_Silo_Rocket_Loot_DEV" in Path("pom.xml").read_text()
print("PASS underground facilities removed from planner, feature and geometry")
print("PASS hollow rocket has top-tier chest and TNT cargo protected from flooding")
print("PASS surface hatch, shaft, landing and flood variants retained")
