#!/usr/bin/env python3
"""R48 municipal-sign regression: visible without a client pack or pack manager."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]

def read(path: str) -> str:
    return (ROOT / path).read_text(encoding="utf-8")

pom = read("pom.xml")
plugin_yml = read("src/main/resources/plugin.yml")
placer = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/MunicipalSignPlacer.java")
generator = read("src/main/java/ch/k42/metropolis/generator/MetropolisGenerator.java")
plugin = read("src/main/java/ch/k42/metropolis/plugin/MetropolisPlugin.java")

def must(condition: bool, message: str) -> None:
    if not condition:
        raise AssertionError(message)

version = "0.1.65-R49-Population-Failure-Recovery"
must(f"version: {version}" in plugin_yml and f"<version>{version}</version>" in pom,
     "plugin.yml and Maven must identify R48")
must("load: startup" in plugin_yml and "softdepend: [WorldEdit, LodServerSupport]" in plugin_yml,
     "startup and only the still-required compatibility dependencies must remain")
must("ResourcePackManager" not in plugin_yml and "ResourcePackContribution.install(this)" not in plugin,
     "the obsolete municipal-sign model pack must no longer be registered or required")

# The renderer must not use resource-pack status to decide whether any sign part is sent.
for forbidden in ("ResourcePackContribution", "PlayerResourcePackStatusEvent", "PlayerChunkLoadEvent",
                  "showToResourcePackReadyPlayers", "ItemDisplay", "setItemModel",
                  "setVisibleByDefault(false)"):
    must(forbidden not in placer, f"sign rendering still depends on or hides behind old renderer: {forbidden}")
must("display.setVisibleByDefault(true)" in placer and "hitbox.setVisibleByDefault(true)" in placer,
     "all current display geometry must be visible to every client")
must("BlockDisplay.class" in placer and "TextDisplay.class" in placer,
     "board and lettering must use vanilla display entities")
must("Material.STONE_SLAB" in placer and "Material.IRON_BLOCK" in placer
     and "Material.LIME_CONCRETE" in placer,
     "visible assembly must have a base, metal mast, lime board and metal edging")
must("spawnPostStructure" in placer and "spawnBoardAndHitboxes" in placer
     and "spawnTextFaces" in placer,
     "the full physical-looking assembly must be built, not just text or hitboxes")
must("for (int face = 0; face < 2; face++)" in placer
     and "textDisplay.setRotation(faceYaw, 0f)" in placer,
     "road lettering must render on both faces")
must("3 + labels.size() * 15" in placer and "board-frame-" in placer and "frames != 8" in placer,
     "the integrity check must account for the mast, panel, frame, hitboxes and both text faces")
must("frameCenterZ = side * (thickness / 2f + frameDepth / 2f + 0.001f)" in placer,
     "iron borders must sit proud of both panel faces rather than z-fighting with the panel")
must("float normalOffset = 0.1875f / 2f + 0.012f" in placer,
     "both text faces must sit in front of the vanilla board geometry")
must("baseY + 2.5f + i * 1.5f" in placer
     and "Math.max(0, boardCount - 1) * 1.5f" in placer,
     "two route boards at intersections must be separated vertically without overlap")

ensure = placer[placer.index("private boolean ensureAssembly("):placer.index("private String revisionSignature(")]
must("this.spawnPostStructure" in ensure and "this.spawnBoardAndHitboxes" in ensure
     and ensure.index("this.spawnPostStructure") < ensure.index("for (Entity entity : owned) entity.remove()"),
     "the replacement assembly must be complete before old Metropolis-owned parts are removed")
must("previous owned assembly was retained" in ensure,
     "a failed replacement must preserve the previous owned assembly")
must("postSpaceClear" in ensure and "sidewalk.getType().isSolid()" in ensure,
     "the sign may not overwrite authored blocks or float without solid footing")

must("Material.IRON_CHAIN" in placer and "postSpaceClear" in placer,
     "R45 chain segments must be accepted during upgrade and covered by the new mast")
must("removeLegacyNoteBlockCarriers" in placer and '"NOTE_BLOCK".equals(board.getType().name())' in placer,
     "only recorded old Metropolis note-block carriers may be removed")
must("onMunicipalSignWingAttack" in placer and "PrePlayerAttackEntityEvent" in placer
     and "onMunicipalSignWingInteract" in placer and "PlayerInteractEntityEvent" in placer,
     "board interaction and manual removal must still work")
must("event.isNewChunk()" in placer and "generator.getGridProvider().getGrid(chunkX, chunkZ)" in placer
     and "this.populate(loaded, urban)" in placer,
     "existing generated chunks must be repaired on load")

post_populate = generator.index("grid.postPopulate(chunk);")
place_signs = generator.index("getMunicipalSignPlacer().populate(chunk, urbanGrid);")
willow = generator.index("BiomeEcology.decorateMotherWillowChunk(chunk, MetropolisGenerator.this);")
must(post_populate < place_signs < willow,
     "new chunks must place signs after the road's post-populate pass")

print("PASS R48 municipal signs: vanilla block-display panels and mast, two-sided lettering, pack-independent visibility, atomic replacement and existing-chunk repair")
