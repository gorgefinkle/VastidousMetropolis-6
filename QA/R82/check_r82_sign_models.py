#!/usr/bin/env python3
"""R82 validates the updated one-block road sign geometry and text placement."""
import json
from pathlib import Path
ROOT=Path(__file__).resolve().parents[2]
MODEL=ROOT/"src/main/resources/craftengine/metropolis_signs/assets/metropolis/models/item/road_sign.json"
SOURCE=ROOT/"src/main/resources/craftengine/metropolis_signs/model/blockbench_sign_geometry.json"
JAVA=(ROOT/"src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/MunicipalSignPlacer.java").read_text(encoding="utf-8")
def require(ok,msg):
    if not ok: raise SystemExit("FAIL R82 sign geometry audit: "+msg)
model=json.loads(MODEL.read_text(encoding="utf-8"))
source=json.loads(SOURCE.read_text(encoding="utf-8"))
require(model.get("parent")=="minecraft:block/block","road sign must remain a native item-display model")
require(len(model.get("elements",[]))==29,"road sign must use the updated 29-cuboid Blockbench model")
mins=[min(e["from"][i] for e in model["elements"]) for i in range(3)]
maxs=[max(e["to"][i] for e in model["elements"]) for i in range(3)]
require(mins==[6.5,0,-16] and maxs==[9.5,16,32],f"new road sign bounds mismatch: {mins}..{maxs}")
require(model["elements"][0]["from"]==[8.5,4,-13]
        and model["elements"][0]["to"]==[8.5,12.25,29],"positive text face plane must match the new source")
require(model["elements"][1]["from"]==[7.49,4,-13]
        and model["elements"][1]["to"]==[7.49,12.25,29],"negative text face plane must match the new source")
panel=model["elements"][10]
require(panel["from"]==[7.5,3,-12] and panel["to"]==[8.5,13.75,28],
        "green panel must be the new smaller, mast-centred cuboid")
panel_center_x=(panel["from"][0]+panel["to"][0])/2
panel_center_y=(panel["from"][1]+panel["to"][1])/2
panel_width=panel["to"][2]-panel["from"][2]
panel_height=panel["to"][1]-panel["from"][1]
require(panel_center_x==8 and panel_center_y==8.375 and panel_width==40 and panel_height==10.75,
        "concrete panel must remain centred over the iron-bar mast")
face_width=model["elements"][0]["to"][2]-model["elements"][0]["from"][2]
face_height=model["elements"][0]["to"][1]-model["elements"][0]["from"][1]
require(face_width==42 and face_height==8.25,
        "opposing text planes must match the new 42x8.25 usable face")
require(model["textures"]["face"]=="minecraft:block/green_concrete"
        and model["textures"]["frame"]=="minecraft:block/iron_block",
        "updated model must retain green concrete and iron frame textures")
require(source["source_group_names"]=={"sign_faces":"Sign faces","concrete_face":"green concrete","iron_frame":"iron block"},
        "Blockbench source groups must preserve the user's new three-group design")
require(source["model_bounds"]=={"from":[6.5,0,-16],"to":[9.5,16,32],"center":[8,8,8]},
        "source geometry metadata must use the new Blockbench bounds and centre")
require(source["elements"][0]["material_group"]=="sign_faces"
        and source["elements"][1]["material_group"]=="sign_faces"
        and source["elements"][10]["material_group"]=="concrete_face"
        and source["elements"][11]["material_group"]=="iron_frame",
        "source group-to-texture mapping is inconsistent")
require("TEXT_SCALE = 0.40f" in JAVA
        and "STREET_FACE_WIDTH_MODEL_UNITS = 42.0d" in JAVA
        and "STREET_FACE_HEIGHT_MODEL_UNITS = 8.25d" in JAVA
        and "STREET_TEXT_LINE_WIDTH" in JAVA
        and "8.125d / MODEL_UNITS_PER_BLOCK" in JAVA,
        "TextDisplay must be resized and vertically centred to fit the updated 42x8.25 face")
require("double backOffset = LABEL_FACE_OFFSET;" in JAVA
        and "STREET_FACE_THICKNESS_MODEL_UNITS" not in JAVA,
        "both near-symmetric text faces must use the same clearance")
require("mast.setBlock(Material.IRON_BARS.createBlockData())" in JAVA,
        "automatic post must be vertical iron bars")
require("frontYaw, routeText, assembly" in JAVA and "backYaw, routeText, assembly" in JAVA
        and "labelFrontTextKey, PersistentDataType.STRING, identicalFaceText" in JAVA
        and "labelBackTextKey, PersistentDataType.STRING, identicalFaceText" in JAVA,
        "both visible sign faces must show the same route text")
print("PASS R82 sign model audit: 29 updated cuboids, mast-centred saddle, shorter panel and identical opposing text.")
