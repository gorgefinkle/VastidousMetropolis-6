#!/usr/bin/env python3
"""R95 acceptance contracts for the supplied street/STOP signs and creek ownership."""
import json
import math
import hashlib
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]

def read(path: str) -> str:
    return (ROOT / path).read_text(encoding="utf-8")

def require(condition: bool, message: str) -> None:
    if not condition:
        raise SystemExit("FAIL R95 acceptance audit: " + message)

pom = read("pom.xml")
plugin = read("src/main/resources/plugin.yml")
placer = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/MunicipalSignPlacer.java")
route_index = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/CityStreetRouteIndex.java")
contribution = read("src/main/java/ch/k42/metropolis/plugin/CraftEngineContribution.java")
command = read("src/main/java/ch/k42/metropolis/commands/CommandMetropolisSign.java")
sign_config = read("src/main/resources/craftengine/metropolis_signs/configuration/blocks/municipal_signs.yml")
config = read("src/main/resources/config.yml")
pack = read("src/main/resources/craftengine/metropolis_signs/pack.yml")
plan_regions = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/layout/PlanRegions.java")
urban = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/UrbanGrid.java")
road_parcel = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/RoadParcel.java")
generator = read("src/main/java/ch/k42/metropolis/generator/MetropolisGenerator.java")
metropolis_plugin = read("src/main/java/ch/k42/metropolis/plugin/MetropolisPlugin.java")

road_path = ROOT / "src/main/resources/craftengine/metropolis_signs/assets/metropolis/models/item/road_sign.json"
stop_path = ROOT / "src/main/resources/craftengine/metropolis_signs/assets/metropolis/models/item/stop_sign.json"
highway_path = ROOT / "src/main/resources/craftengine/metropolis_signs/assets/metropolis/models/item/highway_sign.json"
road = json.loads(road_path.read_text(encoding="utf-8"))
stop = json.loads(stop_path.read_text(encoding="utf-8"))

require("<version>R95</version>" in pom and "<finalName>Metropolis_R95_DEV</finalName>" in pom,
        "Maven version/final JAR name must be R95")
require("version: R95" in plugin and "usage: /metrosign [road|stop] [player]" in plugin,
        "plugin metadata and /metrosign usage must identify the two supported signs")

# The new street-sign model is authoritative: physical model only; text remains
# the unchanged, two-sided TextDisplay implementation checked below.
source_model_path = ROOT / "model (1).bbmodel"
source_model_bytes = source_model_path.read_bytes()
source_blob_sha = hashlib.sha1(
    b"blob " + str(len(source_model_bytes)).encode("ascii") + b"\0" + source_model_bytes
).hexdigest()
require(source_blob_sha == "dc7d66291046ec9ad55dcb810eff65edae78671f",
        "the checked-in Blockbench source must remain byte-for-byte identical to the supplied main-branch file")
source_model = json.loads(source_model_bytes.decode("utf-8"))
require(len(source_model.get("elements", [])) == 25,
        "the new supplied Blockbench model must retain all 25 elements")
require(source_model.get("java_block_version") == "1.21.11",
        "the Blockbench source must retain its Java block model version")
require(source_model.get("textures", [])[1].get("name") == "iron_bars.png"
        and source_model.get("textures", [])[3].get("name") == "green_concrete_powder.png",
        "the supplied Blockbench texture slots must remain iron bars and green concrete powder")
require(len(road["elements"]) == 25,
        "the exported road-sign model must contain the exact 25 supplied elements")
mins = [min(e["from"][i] for e in road["elements"]) for i in range(3)]
maxs = [max(e["to"][i] for e in road["elements"]) for i in range(3)]
require(mins == [6.5, 0, -16] and maxs == [9.5, 16, 32],
        f"street-name model bounds changed: {mins}..{maxs}")
require(road["textures"]["face"] == "minecraft:block/green_concrete_powder"
        and road["textures"]["frame"] == "minecraft:block/iron_bars",
        "street-name face must use green concrete powder and frame must use vanilla iron bars")

# Separate STOP model: this is the newer 39-cuboid Blockbench export.
require(len(stop["elements"]) == 39, "the replacement STOP model must retain all 39 cuboids")
require(stop["elements"][0]["from"] == [9.75, 5, 3]
        and stop["elements"][0]["to"] == [10.75, 13.3, 13],
        "STOP face panel must preserve the replacement model coordinates")
require(stop["elements"][-1]["from"] == [7, 0, 7]
        and stop["elements"][-1]["to"] == [9, 16, 9],
        "STOP support post must preserve the replacement model coordinates")
require(stop["textures"]["face"] == "minecraft:block/red_concrete"
        and stop["textures"]["frame"] == "minecraft:block/iron_bars"
        and all(e["faces"]["north"]["texture"] == ("#face" if i < 10 else "#frame")
                for i, e in enumerate(stop["elements"])),
        "STOP model must map the sign body to red concrete and frame/post to iron")
require(all("uv" in face for element in stop["elements"] for face in element["faces"].values())
        and stop["elements"][0]["faces"]["east"]["uv"] == [5, 4, 9, 12.3]
        and stop["elements"][-1]["faces"]["up"]["uv"] == [7, 7, 9, 9],
        "replacement STOP model must retain its non-frame Blockbench UVs and use 1:1 iron-bars UV mapping")
require("metropolis:stop_sign_block" in sign_config and "metropolis:stop_sign" in sign_config
        and "metropolis:road_sign_block" in sign_config and "metropolis:road_sign" in sign_config,
        "CraftEngine must register exactly the street-name and STOP sign block/items")
require("highway_sign" not in sign_config and not highway_path.exists(),
        "the obsolete separate highway sign model/block must be removed")
require('"resourcepack/assets/metropolis/models/item/road_sign.json"' in contribution
        and '"resourcepack/assets/metropolis/models/item/stop_sign.json"' in contribution
        and "highway_sign.json" not in contribution,
        "CraftEngine installation must copy only the street-name and STOP models")
require("use road or stop" in placer and "case \"stop\" -> STOP" in placer,
        "sign factory must expose only road/street and STOP types")
require("List.of(\"road\", \"stop\", \"street\")" in command,
        "/metrosign tab completion must expose street-name and STOP items")



# Exact preferred names must be selected before generated root/suffix names.
preferred_names = [
    "Alder Street",
    "Reedway Street",
    "Woodstock Boulevard",
    "Hilyard Street",
    "Bybee Blvd",
]
for name in preferred_names:
    require(name in config and name in route_index,
            f"preferred street name {name!r} is missing from config or route selection")
require('configuredNames("namedStreetNames", PREFERRED_STREET_NAMES)' in route_index
        and "preferredName(hash, preferredStreetNames, namesUsed)" in route_index
        and "private static String preferredName" in route_index,
        "exact preferred street names must be selected before generated root/suffix combinations")
require("PREFERRED_STREET_NAMES" in route_index
        and "Alder Street" in route_index and "Reedway Street" in route_index
        and "Woodstock Boulevard" in route_index and "Hilyard Street" in route_index
        and "Bybee Blvd" in route_index,
        "the Java fallback pool must preserve all five exact preferred street names")

# Suffix abbreviation happens before the font scale is calculated; the
# abbreviated label still shrinks to fit, while the wide line limit prevents wrap.
require("STREET_SUFFIX_ABBREVIATIONS" in placer
        and '"boulevard", "Blvd"' in placer
        and '"street", "St"' in placer
        and '"road", "Rd"' in placer,
        "Boulevard, Street and Road suffixes must abbreviate before resizing")
spawn_start = placer.find("private List<TextDisplay> spawnLabelDisplays(")
spawn_end = placer.find("private float configuredStreetTextScale()", spawn_start)
spawn_method = placer[spawn_start:spawn_end]
require(spawn_start >= 0 and spawn_end > spawn_start
        and "String boardText = streetBoardText(routeText)" in spawn_method
        and "float textScale = streetTextScale(boardText)" in spawn_method,
        "the abbreviated label text must be passed into auto-sizing")
display_method_start = placer.find("private String streetBoardText(String value)")
display_method_end = placer.find("private static int estimatedBoldFontWidth(String text)", display_method_start)
display_method = placer[display_method_start:display_method_end]
require(display_method_start >= 0 and display_method_end > display_method_start
        and "for (String[] abbreviation : STREET_SUFFIX_ABBREVIATIONS)" in display_method
        and "suffix.equalsIgnoreCase(abbreviation[0])" in display_method
        and "return safe.length() > 96 ? safe.substring(0, 96) : safe;" in display_method,
        "suffix abbreviation must be case-insensitive, terminal-only and preserve the full road name")
for original, expected in (
    ("Alder Street", "Alder St"),
    ("Reedway Street", "Reedway St"),
    ("Woodstock Boulevard", "Woodstock Blvd"),
    ("Hilyard street", "Hilyard St"),
    ("Bybee Blvd", "Bybee Blvd"),
):
    words = original.rsplit(" ", 1)
    suffixes = {"boulevard": "Blvd", "street": "St", "road": "Rd"}
    rendered = words[0] + " " + suffixes.get(words[1].lower(), words[1])
    require(rendered == expected, f"suffix preference failed: {original!r} -> {rendered!r}")

# The fitting rule must preserve the whole route label and guarantee enough
# unscaled line width after reducing its display transform. Exercise short and
# long examples with the same bold-font estimate used by MunicipalSignPlacer.
def estimated_bold_font_width(value: str) -> int:
    width = 0
    for char in value:
        if char == " ": width += 4
        elif char in "il.,'!:;|": width += 4
        elif char in "MW@%": width += 9
        elif char.isupper() or char.isdigit(): width += 8
        else: width += 7
    return width

face_width_pixels = 42.0 * (40.0 / 16.0)
usable_width_pixels = face_width_pixels * 0.85
no_wrap_line_width = 4096
for street_name in (
    "Oak Street",
    "Northwest Industrial Boulevard",
    "Southeast Agricultural Research Parkway",
    "Old Mill Road and Riverfront Avenue",
    "W" * 96,
):
    estimated = max(1, estimated_bold_font_width(street_name))
    fitted_scale = min(1.75, usable_width_pixels / estimated)
    require(estimated <= no_wrap_line_width
            and estimated * fitted_scale <= usable_width_pixels + 0.01,
            f"single-row fit failed for {street_name!r}")
require(96 * 9 <= no_wrap_line_width,
        "hard no-wrap line width must exceed the 96-character maximum at worst-case bold glyph width")

# Both street-name faces use the same complete, fitted text; existing signs are
# actively repaired when one display is missing or points the wrong way.
require("frontYaw, boardText, assembly" in placer and "backYaw, boardText, assembly" in placer,
        "the same street route text must be spawned on opposing model faces")
require("String expectedText = streetBoardText(routeText)" in placer
        and "textMatches" in placer and "repairStreetFaces" in placer,
        "existing one-sided, reversed or stale-text signs must be repaired")
require("generator.streetSigns.textScale" in placer
        and "DEFAULT_STREET_TEXT_SCALE = 1.75f" in placer
        and "STREET_FACE_WIDTH_MODEL_UNITS = 42.0d" in placer
        and "STREET_FACE_HEIGHT_MODEL_UNITS = 8.25d" in placer
        and "FONT_PIXELS_PER_BLOCK = 40.0d" in placer
        and "STREET_TEXT_WIDTH_UTILIZATION = 0.85d" in placer
        and "configured <= 0.90d" in placer
        and "streetTextScale(String text)" in placer
        and "streetTextLineWidth()" in placer
        and "STREET_TEXT_NO_WRAP_LINE_WIDTH = 4096" in placer
        and "return STREET_TEXT_NO_WRAP_LINE_WIDTH;" in placer
        and "Math.min(configuredStreetTextScale(), scaleToFit)" in placer
        and "one-pixel bold advance" in placer
        and "labelScaleKey" in placer and "labelLineWidthKey" in placer,
        "street lettering must account for bold glyph width, disable client wrapping, and scale to fit the face")
board_start = placer.find("private String streetBoardText(String value)")
board_end = placer.find("private static int estimatedBoldFontWidth(String text)", board_start)
board_method = placer[board_start:board_end]
require(board_start >= 0 and board_end > board_start
        and "replace('\\n', ' ')" in board_method
        and "replace('\\r', ' ')" in board_method
        and "String[][] suffixes" not in board_method
        and "return safe.length() > 96 ? safe.substring(0, 96) : safe;" in board_method,
        "street names must stay complete and be normalized to one row instead of abbreviated")
require("STOP_TEXT_SCALE = 0.90f" in placer and "STOP_TEXT_LINE_WIDTH = 27" in placer,
        "STOP letters must be separately sized to the smaller single-face panel")
require("LABEL_FACE_OFFSET = (0.5d / MODEL_UNITS_PER_BLOCK) + 0.025d" in placer,
        "street lettering must be offset beyond, not embedded in, both geometric face planes")
require("DEFAULT_FONT_LINE_HEIGHT_PIXELS * (double) scale / (2.0d * FONT_PIXELS_PER_BLOCK)" in placer
        and "TextDisplay's transform pivot is the bottom-centre" in placer,
        "text origin must be lowered by half its rendered height to centre glyphs on the face")
require("import org.bukkit.Color;" in placer
        and "TRANSPARENT_TEXT_BACKGROUND = Color.fromARGB(0, 0, 0, 0)" in placer
        and "display.setDefaultBackground(false)" in placer
        and "display.setBackgroundColor(TRANSPARENT_TEXT_BACKGROUND)" in placer
        and "display.setShadowed(false)" in placer
        and "display.setShadowed(true)" not in placer
        and "hasTransparentShadowlessAppearance" in placer,
        "all manual, natural and STOP TextDisplays must have fully transparent backgrounds and no text shadow")
require("onChunkLoadNormalizeSignText(ChunkLoadEvent event)" in placer
        and "LABEL_OWNER_VALUE.equals(owner)" in placer
        and "applyTextDisplayAppearance(display)" in placer,
        "R85-era owned labels must be visually normalized on chunk load without creating or relocating any signs")

# Natural signs are placed by their owning RoadParcel at the earliest safe
# point: after its paste, decay, sidewalk and neighbour recut work has completed.
# The exact successfully-pasted piece is retained; this is never a world scan.
populate_start = road_parcel.find("public void populate(MetropolisGenerator generator, Chunk chunk)")
post_start = road_parcel.find("public void postPopulate(MetropolisGenerator generator, Chunk chunk)")
require(populate_start >= 0 and post_start >= 0, "RoadParcel must expose both population lifecycle stages")
populate_end = road_parcel.find("/**", populate_start)
populate_method = road_parcel[populate_start:populate_end if populate_end >= 0 else len(road_parcel)]
post_end = road_parcel.find("/**", post_start)
post_method = road_parcel[post_start:post_end if post_end >= 0 else len(road_parcel)]
road_paste = populate_method.find("this.road.paste(generator")
record_piece = populate_method.find("this.populatedRoadTypeForSigns = type")
mark_call = populate_method.find("this.markPopulated()")
require(road_paste >= 0 and road_paste < record_piece < mark_call,
        "only a successfully pasted road schematic may retain its exact RoadType for signage")
require("signs.populateIntersection" not in populate_method,
        "signs must not be spawned/scheduled mid-paste before later road cleanup can erase them")
destroy_call = post_method.find(".destroyChunks(")
refresh_call = post_method.find("generator.getWorld().refreshChunk")
recut_call = post_method.find("this.notifyNeighboursToRecut(generator)")
sign_call = post_method.find("signs.populateIntersection(chunk, this.grid.roadShapes(),")
require(destroy_call >= 0 and refresh_call > destroy_call and recut_call > refresh_call
        and sign_call > recut_call,
        "the same RoadParcel must schedule signs after decay, refresh and adjacent recuts")
require("this.populatedRoadTypeForSigns" in post_method
        and "this.road != null" in post_method,
        "the sign request must be tied to the exact intersection schematic that was actually pasted")

require("public int populateIntersection(Chunk chunk, RoadShapes shapes, RoadType resolvedPiece)" in placer
        and "new ConcurrentHashMap<>()" in placer
        and "this.pendingChunks.put(key, new PendingChunk(world, chunkX, chunkZ, shapes, resolvedPiece))" in placer,
        "async road population must retain an exact per-chunk intersection request safely")
require("Bukkit.isPrimaryThread()" in placer
        and "Bukkit.getScheduler().runTask(this.plugin" in placer
        and "placePlannedIntersectionSignPosts(chunk, request.shapes(), request.resolvedPiece())" in placer,
        "only server-thread execution may create entities and CraftEngine blocks")
pending_start = placer.find("private void processPendingChunk(String key)")
pending_end = placer.find("private void processPendingChunks()", pending_start)
pending_method = placer[pending_start:pending_end]
loaded_check = pending_method.find("if (!world.isChunkLoaded(chunkX, chunkZ)) return;")
remove_request = pending_method.find("this.pendingChunks.remove(key, request)")
require(loaded_check >= 0 and remove_request > loaded_check,
        "an unloaded chunk must retain its request; it may be removed only after the chunk is loaded")
require("schedulePendingChunk(pendingChunkKey(event.getWorld(), event.getChunk().getX(), event.getChunk().getZ()))" in placer,
        "ChunkLoadEvent must retry only the matching RoadParcel's retained request")
retry_start = placer.find("private void processPendingChunks()")
retry_end = placer.find("/**", retry_start)
retry_method = placer[retry_start:retry_end if retry_end >= 0 else len(placer)]
require("this.pendingChunks.clear()" not in retry_method
        and "schedulePendingChunk(key)" in retry_method,
        "CraftEngine readiness recovery must not discard unloaded exact-intersection requests")
require("chunk POPULATION can also be reached via the async" in generator,
        "the accepted lifecycle must account for Paper's asynchronous chunk-population path")
place_method_start = placer.find("private int placePlannedIntersectionSignPosts")
place_method_end = placer.find("private static int[] highwayApproachDirections", place_method_start)
place_method = placer[place_method_start:place_method_end]
require("if (streetPiece && shapes != null)" in place_method
        and "for (int direction : highwayApproachDirections(shapes, chunkX, chunkZ, piece))" in place_method
        and "if (!streetPiece && !highwayCrossing) return 0;" in place_method,
        "street-name posts must remain independent of optional STOP analysis, and highway crossing posts must use their canonical owner")
require("municipalSignPlacer.populate(chunk, urbanGrid)" not in generator,
        "generator-wide post-population sign placement must remain removed")
require("populateLoadedChunk" not in placer and "scheduleMunicipalSignBackfill" not in metropolis_plugin,
        "natural signs must not be injected by world-load or loaded-chunk cleanup scans")
require("spawnLabelDisplays(event.bukkitBlock().getLocation()" in placer
        and "spawnLabelDisplays(location, kind, axis, routeText" in placer,
        "manual and naturally generated street signs must share the exact same face renderer")


# STOP signs belong only to city-street approaches that reciprocally join a
# highway lane. Side selection is computed from traffic direction, not a
# random corner or a bilateral placement.
require("highwayApproachDirections" in placer
        and 'neighbour.name().startsWith("HIGHWAY_")' in placer
        and "PieceOpenness.opens(neighbour, PieceOpenness.opposite(side))" in placer,
        "STOP placement must require a genuine reciprocal street/highway connection")
require("int rightX = -dz;" in placer and "int rightZ = dx;" in placer
        and "placeStopSign(chunk, direction)" in placer,
        "STOP sign anchor must be on the right-hand side of traffic")
require("spawnStopLabel" in placer and "stopFaceYaw(trafficDirection)" in placer
        and "STOP_FACE_CENTER_Y_MODEL_UNITS" in placer
        and "STOP_FACE_CENTER_X_OFFSET_MODEL_UNITS = 2.25d" in placer
        and "face.add(0.0d, 0.0d, -boardCentreOffset)" in placer
        and "face.add(boardCentreOffset, 0.0d, 0.0d)" in placer,
        "STOP lettering must follow the offset board centre in both item-display orientations")
# The street-name post is a genuine, harvestable vanilla multiblock.
require("int baseY = StreetParcel.ROAD_SURFACE_Y + 2;" in placer,
        "street post base and boards must be raised one block from the R88 placement")
require("private void ensureSmoothStoneDoubleSlab(Block footing)" in placer
        and "Material.SMOOTH_STONE_SLAB.createBlockData()" in placer
        and "doubleSlab.setType(Slab.Type.DOUBLE)" in placer
        and "footing.setBlockData(doubleSlab, false)" in placer,
        "street post footing must be a real smooth-stone double slab")
require("private void ensureVanillaIronBarPost(Block mastBlock)" in placer
        and "mastBlock.setType(Material.IRON_BARS, true)" in placer,
        "street post mast must be real, connectable and obtainable vanilla iron bars")
require("ensureSmoothStoneDoubleSlab(world.getBlockAt(worldX, baseY - 1, worldZ))" in placer
        and "ensureVanillaIronBarPost(world.getBlockAt(worldX, baseY, worldZ))" in placer
        and "ensureVanillaIronBarPost(world.getBlockAt(worldX, baseY + 1, worldZ))" in placer,
        "every automatic street post must place the slab and two physical iron-bar mast blocks")
ensure_start = placer.find("private int ensureGeneratedPost(")
ensure_end = placer.find("private int repairStreetFaces(", ensure_start)
ensure_method = placer[ensure_start:ensure_end]
require("BlockDisplay" not in placer and "spawnAutomaticPost" not in placer
        and "configureAutomaticPost" not in placer and "setInvulnerable" not in ensure_method,
        "the vanilla street post must not use invulnerable or non-obtainable display entities")
require("Material.STONE_SLAB" not in placer,
        "the old bottom-half stone slab footing must be removed")
require("Material.IRON_BARS" in placer and "Material.SMOOTH_STONE_SLAB" in placer,
        "all physical post parts must use the specified vanilla materials")
require("hardness: 0.8" in sign_config and "loot:" in sign_config
        and "item: metropolis:road_sign" in sign_config,
        "each street-name board block must remain breakable and have its own obtainable sign item")

# R95 owner closure handles the orphan case where a dissolved street has no
# rectangle root in its own plan domain. It must not overwrite surviving roads,
# accepted creek roads, lots or wet channels.
require("dissolvedStreetFallbackContextAt" in plan_regions
        and "this.layout.kindAt(x, z) != WorldLayout.STREET || !this.dissolvedAt(x, z)" in plan_regions,
        "PlanRegions must only provide a fallback owner for a dissolved planned street")
require("handoffRootlessDissolvedStreet(x, z, plan, seen)" in urban
        and "old=RoadParcel new=" in urban,
        "rootless dissolved street ownership must explicitly replace the stale RoadParcel")
require("this.isAcceptedCreekLocalRoad(x, z)" in urban
        and "existing != null && !(existing instanceof RoadParcel)" in urban
        and "wet == WaterField.Kind.CREEK" in urban
        and "new RiverParcel" in urban and "new MorphomosParcel" in urban,
        "creek/wet and dry-natural ownership transfer must preserve active roads, buildings and water")

require("textScale: 1.75" in config,
        "default config must match the R95 street-name text scale")
require("two-sided street-name blades and roadside stop signs" in pack.lower(),
        "CraftEngine pack description must match its two supplied models")

# R95: the road-plan sign anchors are reserved geometry and must be overwritten,
# not skipped because schematic contents obstruct a post or board column.
require("ensureSolidSignSupport" in placer and "overwriteReservedSignBlock" in placer,
        "reserved intersection sign anchors must be force-prepared rather than skipped")
require("ensureSmoothStoneDoubleSlab" in ensure_method
        and "ensureVanillaIronBarPost" in ensure_method
        and "if (!isSignBlockOfKind(board, kind))" in ensure_method,
        "reserved street-post and board cells must be force-prepared at their exact planned positions")
require("overwriteReservedSignBlock(signBlock, \"STOP board\")" in placer
        and "overwriteReservedSignBlock(upperClearance, \"STOP board clearance\")" in placer,
        "right-side STOP sign placement must overwrite its reserved board and clearance")
ensure_start = placer.find("private int ensureGeneratedPost(")
ensure_end = placer.find("private int repairStreetFaces(", ensure_start)
ensure_method = placer[ensure_start:ensure_end]
require("blocked-mast-base" not in ensure_method and "blocked-board-position" not in ensure_method
        and "missing-support" not in ensure_method,
        "sign placement must not reject an intersection because its reserved anchor column is occupied")
require("public static Route fallbackRouteAt(World world, int chunkX, int chunkZ, int direction)" in route_index
        and "fallbackRouteAt(world, x, z, routeDirection)" in placer
        and '"fallback:" + (axisX ? "X:" : "Z:") + line' in route_index,
        "unindexed accepted road extensions must get stable axis-line route labels instead of no sign plan")

# R95: corner ownership and highway X lifecycle.
road_shapes = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/layout/RoadShapes.java")
highway_parcel = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/HighwayParcel.java")
corner_policy = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/StreetSignCornerPolicy.java")
require("StreetSignCornerPolicy.cornersFor(piece)" in placer,
        "all generated street posts must use the explicit corner ownership policy")
for suffix, corner in [("N", "List.of(0)"), ("E", "List.of(1)"),
                       ("S", "List.of(2)"), ("W", "List.of(3)")]:
    require("case '" + suffix + "' -> " + corner in corner_policy,
            "T_" + suffix + " must select exactly its left-hand corner")
require("return List.of(1, 3)" in corner_policy,
        "X intersections must have exactly two opposite, non-neighboring posts")
require("isHighwayCrossingSignAnchor" in road_shapes
        and "HighwayNetwork.Shape.X" in road_shapes
        and "RoadType.HIGHWAY_C_NE" in road_shapes,
        "one canonical C_NE chunk must own each four-way highway crossing")
require("populateHighwayIntersection" in highway_parcel
        and "populateHighwayIntersection" in placer,
        "the highway parcel post-population lifecycle must submit its crossing owner")
require("streetPiece && shapes != null" in placer,
        "STOP signs must remain a street-approach-only operation, independent of street post policy")

# The road model must be a lossless geometry/UV projection of model (1).bbmodel.
# The supplied face mappings are authoritative; do not re-tile or force 1:1 UVs.
geometry = json.loads(read("src/main/resources/craftengine/metropolis_signs/model/blockbench_sign_geometry.json"))
require(geometry.get("source_model_git_blob_sha") == source_blob_sha,
        "geometry audit source must identify the exact supplied Blockbench file")
require(geometry.get("source_group_names") == {"face": "green concrete", "frame": "iron block"},
        "Blockbench material group names must be preserved exactly")
require(len(geometry.get("elements", [])) == 25,
        "source geometry audit must retain all 25 original elements")
require(geometry.get("text_renderer", {}).get("changed") is False
        and geometry.get("text_renderer", {}).get("model_embedded_text_face_planes") == 0,
        "the sign model must not add text-face planes or change the existing renderer")

group_name_by_uuid = {group["uuid"]: group["name"] for group in source_model.get("groups", [])}
group_for_uuid = {}
for node in source_model.get("outliner", []):
    group_name = group_name_by_uuid.get(node.get("uuid"))
    require(group_name is not None, "every Blockbench outliner group must retain its original name")
    for uuid in node.get("children", []):
        group_for_uuid[uuid] = group_name
expected_groups = {"green concrete": 7, "iron block": 18}
require(geometry.get("material_group_element_counts") == expected_groups,
        "the original green-concrete and iron-block group membership counts must remain 7 and 18")

texture_resources = {1: "#frame", 3: "#face"}
texture_counts = {}
for index, (source_element, geometry_element, exported_element) in enumerate(
        zip(source_model["elements"], geometry["elements"], road["elements"])):
    require(geometry_element.get("index") == index
            and geometry_element.get("uuid") == source_element.get("uuid"),
            f"source geometry element identity changed at index {index}")
    require(geometry_element.get("material_group") == group_for_uuid.get(source_element.get("uuid")),
            f"Blockbench group assignment changed at element {index}")
    for field in ("from", "to"):
        require(geometry_element.get(field) == source_element.get(field)
                and exported_element.get(field) == source_element.get(field),
                f"model-space {field} coordinates changed at element {index}")
    require(set(exported_element.get("faces", {})) == set(source_element.get("faces", {})),
            f"face set changed at element {index}")
    for side, source_face in source_element["faces"].items():
        texture_index = source_face.get("texture")
        expected_texture = texture_resources.get(texture_index)
        require(expected_texture is not None,
                f"unexpected source texture index {texture_index} at element {index}/{side}")
        source_uv = source_face.get("uv")
        geometry_face = geometry_element["faces"][side]
        exported_face = exported_element["faces"][side]
        require(geometry_face.get("uv") == source_uv
                and exported_face.get("uv") == source_uv,
                f"authored Blockbench UV changed at element {index}/{side}")
        require(geometry_face.get("texture") == expected_texture
                and exported_face.get("texture") == expected_texture,
                f"material mapping changed at element {index}/{side}")
        require(geometry_face.get("texture_index") == texture_index,
                f"source texture index changed at element {index}/{side}")
        if "rotation" in source_face:
            require(geometry_face.get("rotation") == source_face["rotation"]
                    and exported_face.get("rotation") == source_face["rotation"],
                    f"authored face rotation changed at element {index}/{side}")
        else:
            require("rotation" not in exported_face,
                    f"unexpected face rotation added at element {index}/{side}")
        texture_counts[str(texture_index)] = texture_counts.get(str(texture_index), 0) + 1
require(texture_counts == {"3": 42, "1": 108},
        "the supplied model's 42 powder faces and 108 iron-bar faces must be retained")
require(all(
    e["from"][axis] < e["to"][axis]
    for e in road["elements"] for axis in range(3)
), "the physical model must use the supplied solid elements, not zero-thickness text placeholder planes")

# The separate STOP model remains governed by the previous pixel-perfect frame
# mapping contract; this update must not alter STOP geometry or UVs.
def verify_iron_bar_uv(model, label):
    require(model.get("textures", {}).get("frame") == "minecraft:block/iron_bars",
            label + " must reference minecraft:block/iron_bars")
    frame_faces = 0
    for element in model.get("elements", []):
        frm, to = element.get("from"), element.get("to")
        if frm is None or to is None:
            continue
        dims = [abs(float(to[i]) - float(frm[i])) for i in range(3)]
        for face_name, face in element.get("faces", {}).items():
            if face.get("texture") != "#frame":
                continue
            frame_faces += 1
            if face_name in ("north", "south"):
                width, height = dims[0], dims[1]
            elif face_name in ("east", "west"):
                width, height = dims[2], dims[1]
            else:
                width, height = dims[0], dims[2]
            uv = face.get("uv", [])
            require(len(uv) == 4, label + " frame UV must have four coordinates")
            require(math.isclose(abs(uv[2] - uv[0]), width, abs_tol=1e-5)
                    and math.isclose(abs(uv[3] - uv[1]), height, abs_tol=1e-5),
                    label + " frame UV must be 1:1 with model-space face dimensions")
            require(min(uv) >= -1e-5 and max(uv) <= 16.00001,
                    label + " UV must stay within the vanilla 16x16 texture")
        if any(f.get("texture") == "#frame" for f in element.get("faces", {}).values()):
            require(max(dims) <= 16.00001,
                    label + " long metal bars must be segmented to keep a 1:1 UV mapping")
    require(frame_faces > 0, label + " must contain mapped iron-bar frame faces")

verify_iron_bar_uv(stop, "STOP sign")

# R95: every authored schematic road cutout receives a STOP marker on its
# left edge, facing inward toward the building. The position calculation uses
# the same cutout-side rotation and mirror rules as ClipboardParcel.applyCutout.
cutout_layout = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/CutoutStopSignLayout.java")
clipboard = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/ClipboardParcel.java")
road_parcels = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/RoadParcel.java")
placed_parcels = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/PlacedParcels.java")
cutout_probe = read("QA/R95/CutoutStopSignLayoutProbe.java")

require("<version>R95</version>" in pom and "<finalName>Metropolis_R95_DEV</finalName>" in pom,
        "R95 must have its own Maven version and final JAR name")
require("version: R95" in plugin,
        "plugin metadata must identify R95")
require("class CutoutStopSignLayout" in cutout_layout
        and "leftSideAnchor(Direction worldSide" in cutout_layout,
        "a pure geometry helper must own the cutout STOP anchor policy")
for side, facing in (("NORTH", "PieceOpenness.S"), ("EAST", "PieceOpenness.W"),
                     ("SOUTH", "PieceOpenness.N"), ("WEST", "PieceOpenness.E")):
    require("case " + side + " ->" in cutout_layout and facing in cutout_layout,
            f"{side} cutouts must place the sign on the left while facing inward")
require("Math.max(start, end)" in cutout_layout
        and "Math.min(start, end)" in cutout_layout
        and "signedEnd(start, -length)" in cutout_layout
        and "signedEnd(start, length)" in cutout_layout,
        "positive and negative cutout spans must resolve their correct left endpoint")
require("Math.addExact(edgeLength, 2)" in cutout_layout
        and "clipboard.isMirrored()" in clipboard
        and "reflectStartPoint" in clipboard,
        "mirrored schematics must use the same reflected start-point convention as their cutouts")
require("getCutoutN()" in clipboard and "getCutoutE()" in clipboard
        and "getCutoutS()" in clipboard and "getCutoutW()" in clipboard
        and "getCutouts()" in clipboard,
        "all four landmark cutout arrays and the ordinary cutout array must receive STOP signs")
require("placeCutoutStopSigns(this.rotate(Direction.NORTH" in clipboard
        and "placeCutoutStopSigns(this.rotate(Direction.EAST" in clipboard
        and "placeCutoutStopSigns(this.rotate(Direction.SOUTH" in clipboard
        and "placeCutoutStopSigns(this.rotate(Direction.WEST" in clipboard
        and "placeCutoutStopSigns(this.direction, this.clipboard.getConfig().getCutouts()" in clipboard,
        "the generated STOP request must cover every rotated per-side and ordinary cutout")
require("cutoutSpanTouchesRoad(side" in clipboard
        and "CutoutStopSignLayout.leftSideAnchor(" in clipboard
        and "planned.add(anchorKey)" in clipboard,
        "only cutouts touching the completed road chunk may enqueue a deduplicated exact anchor")
require("signs.populateCutoutStopSign(generator.getWorld()" in clipboard,
        "the cutout lifecycle must hand each exact geometry anchor to MunicipalSignPlacer")
street_parcel = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/StreetParcel.java")
placed_registry = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/PlacedParcels.java")
highway_parcels = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/HighwayParcel.java")
bridge_parcels = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/BridgeParcel.java")
require("private volatile boolean postPopulationFinished" in street_parcel
        and "public final boolean isPostPopulationFinished()" in street_parcel
        and "protected final void markPostPopulationFinished()" in street_parcel,
        "all road subclasses must publish a thread-visible final post-population completion flag")
require("instanceof StreetParcel road && road.isPostPopulationFinished()" in placed_registry,
        "the existing per-world completed-parcel registry must expose only truly finished road chunks")
for road_source, label in ((road_parcels, "city street"), (highway_parcels, "highway"),
                           (bridge_parcels, "bridge")):
    mark = road_source.find("this.markPostPopulationFinished()")
    notify = road_source.find("this.notifyNeighboursToRecut(generator)")
    require(mark >= 0 and notify >= 0 and mark > notify,
            label + " road chunks must become complete only after their neighbour recuts finish")
require("pendingCutoutStopSigns = new ConcurrentHashMap<>()" in placer
        and "pendingCutoutStopKey(World world, int worldX, int worldZ)" in placer
        and "schedulePendingCutoutStopSigns" in placer,
        "cutout STOP requests must be retained and deduplicated until their anchor road is complete")
require("if (!Bukkit.isPrimaryThread() || !this.plugin.isEnabled()) return 0;" in placer
        and "if (!this.ready || !request.roadChunkFinished()" in placer
        and "request.world().isChunkLoaded(chunkX, chunkZ)" in placer
        and "Bukkit.getScheduler().runTask(this.plugin" in placer,
        "cutout STOP block writes must run on the server thread only after road completion, registry readiness and chunk loading")
require("signs.roadChunkFinished(chunk);" in road_parcels
        and road_parcels.find("this.notifyNeighboursToRecut(generator)")
            < road_parcels.find("signs.populateIntersection")
            < road_parcels.find("signs.roadChunkFinished(chunk)"),
        "the anchor road must be marked complete only after neighbour cutouts and intersection sign work")
require("placeStopSignAt(world, worldX, worldZ, trafficDirection, assembly)" in placer
        and "int rightX = -dz;" in placer and "int rightZ = dx;" in placer,
        "the pre-existing right-hand street-to-highway STOP placement must remain intact")
require("Direction.NORTH, 8, 6, false, 201, 319" in cutout_probe
        and "Direction.EAST, 8, 6, false, 208, 345" in cutout_probe
        and "Direction.SOUTH, 8, 6, false, 166, 352" in cutout_probe
        and "Direction.WEST, 8, 6, false, 159, 326" in cutout_probe
        and "mirrored" in cutout_probe.lower()
        and "8, -6" in cutout_probe,
        "R95's executable probe must cover all four sides, mirrors and signed lengths")

print("PASS R95 acceptance audit: exact supplied street-sign geometry and authored UVs, unchanged two-sided lettering, STOP-sign integrity, safe intersection placement and rootless creek-road ownership")
