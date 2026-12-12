#!/usr/bin/env python3
"""R106 highway intersection ownership and one-sided sign geometry checks."""
import json
from pathlib import Path
ROOT=Path(__file__).resolve().parents[2]
def read(path): return (ROOT/path).read_text(encoding="utf-8")
def require(ok,message):
    if not ok: raise SystemExit("FAIL R106 sign audit: "+message)
model=json.loads(read("src/main/resources/craftengine/metropolis_signs/assets/metropolis/models/item/highway_sign.json"))
require(len(model.get("elements",[]))==30,"retain original Blockbench cuboids")
mins=[min(e["from"][a] for e in model["elements"]) for a in range(3)]
maxs=[max(e["to"][a] for e in model["elements"]) for a in range(3)]
require(mins==[12,2,-16] and maxs==[15,14.25,32],"source model geometry changed")
placer=read("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/HighwayOverheadSignPlacer.java")
municipal=read("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/MunicipalSignPlacer.java")
layout=read("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/HighwaySignpostLayout.java")
road=read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/RoadParcel.java")
highway=read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/HighwayParcel.java")
blocks=read("src/main/resources/craftengine/metropolis_signs/configuration/blocks/municipal_signs.yml")
require("placeStreetApproachHalf" not in road and "placeStreetApproachHalf" not in placer,"street half-post must be absent")
require("populateHighwayTIntersection" in highway,"HighwayParcel T lanes use normal sign placement")
require("populateHighwayIntersection" in highway and "placeGeneratedHighwaySign" in placer,"canonical X and highway sign pipeline remain")
require("rightHalfCells()" not in placer and "approachLabel" not in placer,"obsolete street-only geometry is absent")
process=municipal[municipal.index("private int processPendingHighwaySign(String key) {"):
                  municipal.index("private int processPendingHighwaySigns() {")]
require("Block mount =" in process and "Block board =" in process,"quartz mount and model target must differ")
require("boardX = request.worldX() + dx" in process and "boardZ = request.worldZ() + dz" in process,"board moves one block forward")
require("mount.getType() != Material.SMOOTH_QUARTZ" in process,"quartz mount remains")
require("!existing && !board.getType().isAir()" in process and "refusing to overwrite it" in process,"occupied target must not be overwritten")
require("CraftEngineBlocks.place(board.getLocation(), state, false, false)" in process,"model block goes to offset target")
require("mount.setType(Material.SMOOTH_QUARTZ, false)" in process,"legacy quartz mount is restored")
require("assembly, true" in process,"generated label uses 16px reverse correction")
labels=municipal[municipal.index("private int spawnHighwayLabelDisplays(Block block, int faceDirection,"):
                 municipal.index("private static int highwayDirectionFromProperties")]
require("generatedBoard ? -0.482d : 0.518d" in labels,"generated text moves back 16px")
require(labels.count("spawnLabel(")==1 and "owned.size() == 1" in labels,"one front-facing display only")
require("frontYaw + 180.0f" not in labels and "center.clone().subtract" not in labels,"no opposing back face")
require("spawnHighwayLabelDisplays(event.bukkitBlock(), faceDirection, front, assembly) != 1" in municipal,"manual place/re-place uses one label")
require("findLabelText(block, assembly)" in municipal,"break/re-place retains route text")
require("SUPPORT_DEPTH = 1" in layout and "SIGN_ROW = 8" in layout,"retain support footprint and mount row")
for facing,position,rotation in (
 ("facing_north","position: 0.5,0.5,0.421875","rotation: 0,90,0"),
 ("facing_east","position: 0.578125,0.5,0.5",None),
 ("facing_south","position: 0.5,0.5,0.578125","rotation: 0,270,0"),
 ("facing_west","position: 0.421875,0.5,0.5","rotation: 0,180,0")):
    start=blocks.index(f"        {facing}:")
    end=blocks.find("\n        facing_",start+10)
    section=blocks[start:] if end<0 else blocks[start:end]
    require(position in section,f"{facing} model offset changed")
    if rotation: require(rotation in section,f"{facing} model rotation changed")
require("type: horizontal_direction" in blocks and "facing=west:" in blocks,"four cardinal facing retained")
print("PASS R106 signs: highway T and canonical X ownership, quartz mount, forward model and one front display.")
