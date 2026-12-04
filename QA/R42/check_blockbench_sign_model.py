#!/usr/bin/env python3
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
model_path = ROOT / "src/main/resources/street-sign-pack/assets/metropolis/models/item/street_sign_board.json"
model = json.loads(model_path.read_text(encoding="utf-8"))

assert model["textures"]["face"] == "minecraft:block/lime_concrete"
assert model["textures"]["frame"] == "minecraft:block/iron_block"
assert model["textures"]["particle"] == "minecraft:block/lime_concrete"
elements = model["elements"]
assert len(elements) == 23, f"expected all Blockbench cuboids, got {len(elements)}"

for index, element in enumerate(elements):
    texture = "#face" if index <= 6 else "#frame"
    assert set(element["faces"]) == {"north", "east", "south", "west", "up", "down"}
    for face in element["faces"].values():
        assert face["texture"] == texture, (index, face)
        assert len(face["uv"]) == 4

mins = [min(e["from"][axis] for e in elements) for axis in range(3)]
maxs = [max(e["to"][axis] for e in elements) for axis in range(3)]
assert mins == [-16, -2, 6.5], mins
assert maxs == [32, 18, 9.5], maxs
assert maxs[0] - mins[0] == 48 and maxs[2] - mins[2] == 3

# The Blockbench Z-long source is rotated into the renderer's X-long local model.
# Each board then gets its own yaw from its route axis, including separately stacked cross-street boards.
placer = (ROOT / "src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/MunicipalSignPlacer.java").read_text(encoding="utf-8")
assert "float signYaw = label.axisX ? 0f : 90f;" in placer
assert "spawnBoardAndHitboxes(created, anchor, boardY + 0.5f, assembly, label, signYaw)" in placer
assert "spawnTextFaces(created, anchor, boardY + 0.5f, signYaw," in placer
assert "facingYaw(label.direction)" not in placer
assert "private static float facingYaw(" not in placer
assert "hitbox.setInteractionHeight(1.25f)" in placer
assert "expandMunicipalSignHitboxes" in placer
assert "always-visible-vanilla-blockdisplay-mast-lime-panel-iron-frame-v8" in placer
assert "BlockDisplay.class" in placer and "Material.LIME_CONCRETE" in placer
assert "Material.IRON_BLOCK" in placer and "display.setVisibleByDefault(true)" in placer
assert "ItemDisplay" not in placer and "setItemModel" not in placer
assert "ResourcePackContribution" not in placer and "PlayerResourcePackStatusEvent" not in placer

# Confirm that Metropolis references the client's vanilla textures rather than bundling overrides.
vanilla_textures = ROOT / "src/main/resources/street-sign-pack/assets/minecraft/textures/block"
assert not vanilla_textures.exists()
rsp = (ROOT / "src/main/java/ch/k42/metropolis/plugin/ResourcePackContribution.java").read_text(encoding="utf-8")
assert "R41_DEFAULT_ITEM_MODEL" in rsp and "knownPluginDefault" in rsp
assert "administrator-edited assets" in rsp

print("PASS R42 Blockbench sign model: 23 cuboids, lime-concrete face, client iron-block frame, per-board road-axis yaw and matching lettering")
