from pathlib import Path
import re

ROOT = Path("src/main/java/ch/k42/metropolis")
wild = (ROOT / "grid/urbanGrid/wild/WildernessFeatures.java").read_text()
water = (ROOT / "grid/urbanGrid/layout/WaterField.java").read_text()
urban = (ROOT / "grid/urbanGrid/UrbanGrid.java").read_text()
sites = (ROOT / "grid/urbanGrid/river/BoundedRiverSites.java").read_text()
river = (ROOT / "grid/urbanGrid/parcel/RiverParcel.java").read_text()
ocean = (ROOT / "grid/urbanGrid/parcel/OceanParcel.java").read_text()
biomes = (ROOT / "grid/urbanGrid/wild/WaterwayBiomePainter.java").read_text()
plugin = (ROOT / "plugin/MetropolisPlugin.java").read_text()
plugin_yml = Path("src/main/resources/plugin.yml").read_text()
pom = Path("pom.xml").read_text()

def require(condition, message):
    print(("PASS" if condition else "FAIL") + ": " + message)
    if not condition:
        raise SystemExit(1)

build_start = wild.index("private FeatureCell buildCell(")
build_end = wild.index("private static int[] candidateOffset", build_start)
active_cell_builder = wild[build_start:build_end]

sample_start = wild.index("public HydrologySample sampleAt(")
sample_end = wild.index("@Override\n   public boolean lakeOrBankAt", sample_start)
active_sample = wild[sample_start:sample_end]

require("if (kind >= MOUNTAIN_THRESHOLD) return FeatureCell.EMPTY;" in active_cell_builder,
        "active wilderness feature-cell planner rejects all lake candidates")
require("findNearbyBasins(" not in active_cell_builder and "buildOutlet(" not in active_cell_builder,
        "active feature-cell planning performs no lake basin search or outlet routing")
require("public LakeSite lakeAt(int chunkX, int chunkZ) { return null; }" in wild
        and "public LakeSite nearestLake(int blockX, int blockZ) { return null; }" in wild,
        "lake lookup and nearest-lake discovery are disabled")
require("HydrologySample.Feature.LAKE" not in active_sample
        and "HydrologySample.Feature.STREAM" not in active_sample,
        "per-column hydrology samples no longer assign lake or stream ownership")
require("public boolean lakeOrBankAt(int chunkX, int chunkZ) { return false; }" in wild
        and "public boolean streamOrBankAt(int chunkX, int chunkZ) { return false; }" in wild
        and "public RiverProvider streamCarrierAt(int chunkX, int chunkZ) { return null; }" in wild,
        "lake/stream mask and carrier lookups are always empty")
require("LakeParcel" not in urban and "placeStreamAt(" not in urban
        and "WaterField.Kind.LAKE" not in urban and "WaterField.Kind.STREAM" not in urban,
        "UrbanGrid no longer dispatches lake or wilderness-stream parcels")
require("streamCarrierAt(" not in urban and "streamCarrierAt(" not in ocean,
        "parcel ownership, creek-bank queries and ocean carving no longer probe stream carriers")
require("WildernessStreamCourse" not in river
        and "WildernessStreamCourse" not in ocean,
        "river and ocean painters no longer contain tributary-stream special cases")
require("case LAKE:" not in biomes and "case STREAM:" not in biomes
        and "case CREEK:" in biomes and "case RIVER:" in biomes and "case OCEAN:" in biomes,
        "aquatic biome painting is limited to ocean, river and creek owners")

# CreekOrigin schematic invocations are a separate feature path and must remain live.
require("ClipboardParcel.hasCreekOrigin(cp)" in sites
        and "ClipboardParcel.creekOriginsFor(" in sites
        and "new BoundedRiverSegment(" in sites,
        "CreekOrigin schematics still create bounded river-invocation carriers")
require("this.registerCreeks();" in urban
        and "this.registerBoundedRivers();" in urban
        and "this.creekCarriers.add(river);" in urban
        and "private void placeCreekAt(" in urban,
        "accepted CreekOrigin river carriers are still registered and placed")
require("new RiverParcel(this, new Cartesian2D(chunkX, chunkZ), creek)" in urban
        and "private void placeCreekAt(" in urban
        and "this.creekCarriers.add(river);" in urban
        and "interface CreekSource" in water
        and "WorldLayouts.waterFor(seed).setCreeks(new WaterField.CreekSource()" in urban
        and "creekSource.carrierAt(chunkX,chunkZ)" in wild,
        "CreekOrigin remains an independent bounded-river/CreekSource feature, not part of the removed lake-waterway planner")
require('getCommand("lake")' not in plugin and "\n  lake:\n" not in plugin_yml,
        "retired /lake command is no longer registered or advertised")
maven_version = next((line.strip()[9:-10] for line in pom.splitlines()
                      if line.strip().startswith("<version>") and line.strip().endswith("</version>")), None)
embedded_version = next((line.split(":", 1)[1].strip() for line in plugin_yml.splitlines()
                         if line.strip().startswith("version:")), None)
require(maven_version is not None and embedded_version is not None
        and maven_version == embedded_version,
        "Maven and embedded plugin versions agree")

print("R15NoLakesWaterwaysSourceAudit PASS")
