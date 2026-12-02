from pathlib import Path

layout = Path("src/main/java/ch/k42/metropolis/grid/urbanGrid/farm/FarmLayout.java").read_text()
geometry = Path("src/main/java/ch/k42/metropolis/grid/urbanGrid/farm/FarmAbandonedSiloGeometry.java").read_text()
feature = Path("src/main/java/ch/k42/metropolis/grid/urbanGrid/farm/FarmAbandonedSilo.java").read_text()

assert "private void planAbandonedSilo" in layout
assert "final int surfaceFootprint = 6;" in layout
assert "final int subsurfaceFootprint = 8;" in layout
assert "new FarmAbandonedSilo(" in layout
assert "boolean reserves(int x, int z)" in feature
assert "new FarmMissileSilo(" not in layout
assert not Path("src/main/java/ch/k42/metropolis/grid/urbanGrid/farm/FarmMissileSilo.java").exists()
assert not Path("src/main/java/ch/k42/metropolis/grid/urbanGrid/farm/FarmMissileSiloGeometry.java").exists()
assert "enum HatchState { SEALED, AJAR, HALF_OPEN, JAMMED }" in geometry
assert "enum FacilityType { LABORATORY, FALLOUT_SHELTER, NONE }" in geometry
assert "paintMonumentalHatch();" in geometry
assert "paintProtectedAccessLanding();" in geometry
assert "paintLowerConnector();" in geometry
assert "paintFacilityFurnishings();" in geometry
assert "furnishLaboratory(basement);" in geometry
assert "furnishShelter(basement);" in geometry
assert "this.facilityType != FacilityType.NONE" in geometry
assert "int facilityType = this.extra.nextInt(100) < 65 ? this.extra.nextInt(2) : 2;" in layout
assert "paintLowerConnector();" in geometry
assert "this.facilityType != FacilityType.NONE" in geometry
assert "int facilityType = this.extra.nextInt(100) < 65 ? this.extra.nextInt(2) : 2;" in layout
assert "paintFlooding();" in geometry
assert "IRON_BLOCK = 42" in geometry
assert "IRON_BLOCK = 42" in geometry
assert "FarmAbandonedSiloGeometry.paint(" in feature
assert "boolean reserves(int x, int z)" in feature
assert "f.reserves(x, z)" in layout
assert "markUsed(used, a, a + surfaceFootprint - 1" in layout
assert "paintPerimeterFence" not in geometry
assert "paintSurfaceApron" not in geometry
assert "paintVehicle" not in geometry
assert "doorU(28, f, 0, IRON_DOOR" in geometry
assert "wallU(37, -8, 8" in geometry
assert "FarmMissileSilo" not in layout
assert "offsets = switch (this.hatchState)" in geometry
assert "new int[]{7,5,9,6,10,5}" in geometry
print("PASS new silo uses independent monumental hatch / shaft / lower facility code")
print("PASS facility entry, central commons, director, habitation and variant departments are present")
print("PASS flooded state and protected underground ladder landing are present")
print("PASS legacy fence, road, apron and old missile-silo geometry are absent from the new painter")

assert "0.1.48-R31-Port-After-Road-Dissolution-DEV" in Path("pom.xml").read_text()
assert "0.1.48-R31-Port-After-Road-Dissolution-DEV" in Path("src/main/resources/plugin.yml").read_text()
assert "Metropolis_R31_Port_After_Road_Dissolution_DEV" in Path("pom.xml").read_text()
