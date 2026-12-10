#!/usr/bin/env python3
"""R101 acceptance checks for the user's exact highway support and supplied sign model."""
from __future__ import annotations
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
def read(path: str) -> str:
    return (ROOT / path).read_text(encoding="utf-8")
def require(condition: bool, message: str) -> None:
    if not condition:
        raise SystemExit("FAIL R101 highway signpost audit: " + message)

model_path = ROOT / "src/main/resources/craftengine/metropolis_signs/assets/metropolis/models/item/highway_sign.json"
model = json.loads(model_path.read_text(encoding="utf-8"))
require(len(model.get("elements", [])) == 30, "retain all 30 Blockbench cuboids")
mins = [min(element["from"][axis] for element in model["elements"]) for axis in range(3)]
maxs = [max(element["to"][axis] for element in model["elements"]) for axis in range(3)]
require(mins == [12, 2, -16] and maxs == [15, 14.25, 32],
        f"source geometry bounds changed: {mins}..{maxs}")
require(model["textures"]["face"] == "minecraft:block/yellow_concrete_powder"
        and model["textures"]["frame"] == "minecraft:block/iron_bars",
        "use the supplied yellow face and iron-bar frame textures")
require(all(face.get("texture") in ("#face", "#frame")
            for element in model["elements"] for face in element["faces"].values()),
        "all original model faces remain mapped")

config = read("src/main/resources/craftengine/metropolis_signs/configuration/blocks/municipal_signs.yml")
contribution = read("src/main/java/ch/k42/metropolis/plugin/CraftEngineContribution.java")
placer = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/HighwayOverheadSignPlacer.java")
policy = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/HighwayOverheadSignPolicy.java")
highway_parcel = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/HighwayParcel.java")
road_parcel = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/RoadParcel.java")

require("metropolis:highway_sign:" in config and "model: metropolis:item/highway_sign" in config,
        "register the dedicated highway sign item")
require("resourcepack/assets/metropolis/models/item/highway_sign.json" in contribution,
        "install the exact highway model through CraftEngineContribution")
require("ItemDisplay" in placer and "CraftEngineItems.byId(ITEM_ID)" in placer,
        "render the supplied model as two separate model attachments")
require("← " in placer and " →" in placer,
        "both sign blades display directional arrows")
require("streetName + \" →\"" in placer,
        "the right highway blade can name a road turn-off while remaining a highway sign")
require("POLISHED_TUFF_WALL" in placer and "SMOOTH_QUARTZ" in placer
        and "IRON_TRAPDOOR" in placer and "SMOOTH_STONE_SLAB" in placer,
        "place the user's actual multiblock materials")
require("incomingTrafficDirection(piece, axis)" in placer
        and "facingDirection(incomingTrafficDirection)" in placer
        and "HighwaySignpostLayout.map(incomingDirection" in placer,
        "the sign is built inside the incoming directional lane chunk and faces its approaching traffic")
require("case 'E' -> 0" in policy and "case 'W' -> 2" in policy
        and "case 'N' -> 3" in policy and "case 'S' -> 1" in policy,
        "T lane direction is resolved from the adjoining-side lane, not treated as the sign's facing direction")
require("shape == HighwayNetwork.Shape.X" in policy,
        "T sign placement is not duplicated in both C quadrants of a T core")
require("canonicalT(mask" not in placer and "canonicalStreetLane(mask" not in placer,
        "do not collapse all incoming approaches to one canonical signpost")
require("HighwayOverheadSignPlacer.placeIfJunction" in highway_parcel,
        "highway post-population still invokes highway signpost placement")
require("populateHighwayTIntersection" in highway_parcel
        and "highwayTSignPlans" in read("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/MunicipalSignPlacer.java")
        and 'return name.startsWith("HIGHWAY_T_")' in read("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/MunicipalSignPlacer.java"),
        "both signs are owned by the one HIGHWAY_T lane chunk, not its parallel TIN chunk")
require("streetHighwayApproaches.length > 0" in read("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/MunicipalSignPlacer.java"),
        "the adjoining RoadParcel does not create a duplicate incoming-road sign")
require("signs.populateIntersection(chunk, this.grid.roadShapes()" in road_parcel,
        "ordinary road intersections/adjoinments retain normal street signposts")
require(".setType(Material.GREEN_CONCRETE" not in placer
        and ".setType(Material.WHITE_CONCRETE" not in placer
        and "buildPanel(" not in placer and "buildStructure(" not in placer,
        "new placement must not build the old improvised green/white gantry")
require("metropolis_highway_overhead_sign" in placer and "removeLegacyOverheadAssemblies" in placer,
        "migration cleanup must be limited to the explicitly tagged legacy overhead assembly")
print("PASS R101 highway signpost audit: exact model, dedicated highway item, arrow destinations, user's support materials, separate road sign path.")
