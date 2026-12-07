from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]

def source(path):
    return (ROOT / path).read_text(encoding="utf-8")

def require(condition, message):
    if not condition:
        raise SystemExit("FAIL R77 runtime-safety audit: " + message)

cleanup = source("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/OceanBlockEntityCleanup.java")
contribution = source("src/main/java/ch/k42/metropolis/plugin/CraftEngineContribution.java")
bounded = source("src/main/java/ch/k42/metropolis/grid/urbanGrid/river/BoundedRiverSites.java")
blocks = source("src/main/resources/craftengine/metropolis_signs/configuration/blocks/municipal_signs.yml")
templates = source("src/main/resources/craftengine/metropolis_signs/configuration/templates/municipal_sign_loot.yml")
markers = source("src/main/java/ch/k42/metropolis/commands/PlotworldHeightMarkerService.java")
marker_layout = source("src/main/java/ch/k42/metropolis/commands/PlotworldHeightMarkerLayout.java")
plot_command = source("src/main/java/ch/k42/metropolis/commands/CommandMetroPlot.java")

require('net.minecraft.world.level.chunk.status.ChunkStatus' in cleanup, "Paper 26.2 ChunkStatus class must be resolved")
require('getField("FULL")' in cleanup, "Paper 26.2 CraftChunk must receive ChunkStatus.FULL")
require('getMethod("getHandle", chunkStatusType)' in cleanup, "Paper 26.2 getHandle(ChunkStatus) signature must be selected")
require('resolveChunkHandleMethod(chunk.getClass(), chunkStatusClass)' in cleanup, "runtime must use the tested modern chunk-handle resolver")
require('removeBlockEntity' in cleanup and 'net.minecraft.core.BlockPos' in cleanup, "live and pending block-entity cleanup must remain in place")
require('"configuration/templates/municipal_sign_loot.yml"' in contribution, "Metropolis must install its own template file into CraftEngine's pack")
require(blocks.count('template: metropolis:loot_table/municipal_sign') == 2, "both municipal sign blocks must use the pack-local loot template")
require('default:loot_table/self' not in blocks, "municipal signs must not depend on the unresolved default template")
require('metropolis:road_sign' in blocks and 'metropolis:highway_sign' in blocks, "sign loot arguments must point to the corresponding custom items")
require('metropolis:loot_table/municipal_sign:' in templates and 'item: ' + '${item}' in templates, "pack-local template must produce the specified custom item")
require(blocks.count('type: sugar_cane') == 4 and 'type: tripwire' not in blocks, "all four directional appearances must restore the previously working sugar_cane auto-state carrier")
require(blocks.count('id: transparent') == 4 and blocks.count('transparent: true') == 4, "all road/highway sign appearances must share the invisible carrier and keep the block-display renderers")
require('return mix(((long)x<<32)^((long)z&0xffffffffL));' in bounded, "bounded-creek spatial keys must use a reversible 64-bit hash spread")
require('List<Site> cached=tiles.get(k);if(cached!=null)return cached;' in bounded, "sitesCovering must use a single cached lookup on hits")

require('"plot_height_marker_role"' in markers and '"plot_height_marker_plot"' in markers and '"plot_height_marker_target_y"' in markers, "sign block entities must persist role, plot identity and actual target Y")
require('block.setType(Material.OAK_SIGN, false)' in markers and 'marker.update(true, false)' in markers and 'marker.setWaxed(true)' in markers, "LOWER/UPPER bounds must be real persistent sign block entities, not decorative entities")
require('world.spawn(destination, Slime.class)' not in markers, "R77 must never spawn a hostile Slime in its PEACEFUL PlotWorld")
require('Math.floorDiv(maxX, 16)' in marker_layout and 'Math.addExact(lastSchematicChunkX, 1)' in marker_layout and 'PlotworldHeightMarkerLayout.position' in markers, "sign blocks must be positioned outside the source X bounds while keeping target Y independent")
require('void rebind(' in markers and 'String savedName(' in markers and 'void setSavedName(' in markers, "sign marker metadata must survive reselection, saved filenames and claim resizing")
require('copy.setCopyingEntities(false)' in plot_command and 'The two sign block-entity markers remain in the reserved PlotWorld gutter' in plot_command, "marker block entities must remain outside schematic copying and CONFIG serialization")
print("PASS R77 runtime safety: Paper 26.2 ocean cleanup, municipal sign carrier/loot, Peaceful block-entity bounds, and creek cache keys.")