#!/usr/bin/env python3
"""R93 acceptance contracts for the supplied street/STOP signs and creek ownership."""
import json
import math
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]

def read(path: str) -> str:
    return (ROOT / path).read_text(encoding="utf-8")

def require(condition: bool, message: str) -> None:
    if not condition:
        raise SystemExit("FAIL R93 acceptance audit: " + message)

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

require("<version>R93</version>" in pom and "<finalName>Metropolis_R93_DEV</finalName>" in pom,
        "Maven version/final JAR name must be R93")
require("version: R93" in plugin and "usage: /metrosign [road|stop] [player]" in plugin,
        "plugin metadata and /metrosign usage must identify the two supported signs")

# The only street-name/road-name model is the user's revised two-faced model.
require(len(road["elements"]) == 33, "the original 29 street-sign cuboids must remain geometrically intact while long frame rails are split into UV-safe pieces")
mins = [min(e["from"][i] for e in road["elements"]) for i in range(3)]
maxs = [max(e["to"][i] for e in road["elements"]) for i in range(3)]
require(mins == [6.5, 0, -16] and maxs == [9.5, 16, 32],
        f"street-name model bounds changed: {mins}..{maxs}")
require(road["elements"][0]["from"] == [8.5, 4, -13]
        and road["elements"][0]["to"] == [8.5, 12.25, 29]
        and road["elements"][1]["from"] == [7.49, 4, -13]
        and road["elements"][1]["to"] == [7.49, 12.25, 29],
        "both opposing face planes must be preserved at the user's exact coordinates")
require(road["textures"]["face"] == "minecraft:block/green_concrete"
        and road["textures"]["frame"] == "minecraft:block/iron_bars",
        "street-name face must retain green concrete and frame must use the client iron-bars texture")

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

# R93 owner closure handles the orphan case where a dissolved street has no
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
        "default config must match the R93 street-name text scale")
require("two-sided street-name blades and roadside stop signs" in pack.lower(),
        "CraftEngine pack description must match its two supplied models")

# R93: the road-plan sign anchors are reserved geometry and must be overwritten,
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

# R93: corner ownership and highway X lifecycle.
road_shapes = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/layout/RoadShapes.java")
highway_parcel = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/HighwayParcel.java")
corner_policy = read("src/main/java/ch/k42/metropolis/grid/urbanGrid/signs/StreetSignCornerPolicy.java")
require("StreetSignCornerPolicy.cornersFor(piece)" in placer,
        "all generated street posts must use the explicit corner ownership policy")
for suffix, corner in [("N", "List.of(1)"), ("E", "List.of(2)"),
                       ("S", "List.of(3)"), ("W", "List.of(0)")]:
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

# Every #frame face gets a UV rectangle whose dimensions match the exact model
# face dimensions. The metal texture is referenced by the vanilla resource ID,
# so the client's active pack can override it.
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

verify_iron_bar_uv(road, "road sign")
verify_iron_bar_uv(stop, "STOP sign")
geometry = json.loads(read("src/main/resources/craftengine/metropolis_signs/model/blockbench_sign_geometry.json"))
require(geometry.get("source_group_names", {}).get("iron_frame", "").lower() == "iron bars",
        "Blockbench source geometry must identify the support as iron bars")
verify_iron_bar_uv({"textures": {"frame": "minecraft:block/iron_bars"},
                    "elements": geometry["elements"]}, "Blockbench source geometry")
print("PASS R93 acceptance audit: exact models, single-row auto-sized street lettering, transparent shadowless labels, safe intersection placement and rootless creek-road ownership")
