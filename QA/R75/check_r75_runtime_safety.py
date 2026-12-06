from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]

def source(path):
    return (ROOT / path).read_text(encoding="utf-8")

def require(condition, message):
    if not condition:
        raise SystemExit("FAIL R75 runtime-safety audit: " + message)

cleanup = source("src/main/java/ch/k42/metropolis/grid/urbanGrid/parcel/OceanBlockEntityCleanup.java")
contribution = source("src/main/java/ch/k42/metropolis/plugin/CraftEngineContribution.java")
bounded = source("src/main/java/ch/k42/metropolis/grid/urbanGrid/river/BoundedRiverSites.java")
blocks = source("src/main/resources/craftengine/metropolis_signs/configuration/blocks/municipal_signs.yml")
templates = source("src/main/resources/craftengine/metropolis_signs/configuration/templates/municipal_sign_loot.yml")

require('net.minecraft.world.level.chunk.status.ChunkStatus' in cleanup,
        "Paper 26.2 ChunkStatus class must be resolved")
require('getField("FULL")' in cleanup,
        "Paper 26.2 CraftChunk must receive ChunkStatus.FULL")
require('getMethod("getHandle", chunkStatusType)' in cleanup,
        "Paper 26.2 getHandle(ChunkStatus) signature must be selected")
require('resolveChunkHandleMethod(chunk.getClass(), chunkStatusClass)' in cleanup,
        "runtime must use the tested modern chunk-handle resolver")
require('removeBlockEntity' in cleanup and 'net.minecraft.core.BlockPos' in cleanup,
        "live and pending block-entity cleanup must remain in place")
require('"configuration/templates/municipal_sign_loot.yml"' in contribution,
        "Metropolis must install its own template file into CraftEngine's pack")
require(blocks.count('template: metropolis:loot_table/municipal_sign') == 2,
        "both municipal sign blocks must use the pack-local loot template")
require('default:loot_table/self' not in blocks,
        "municipal signs must not depend on the unresolved default template")
require('metropolis:road_sign' in blocks and 'metropolis:highway_sign' in blocks,
        "sign loot arguments must point to the corresponding custom items")
require('metropolis:loot_table/municipal_sign:' in templates and 'item: ${item}' in templates,
        "pack-local template must produce the specified custom item")
require('return mix(((long)x<<32)^((long)z&0xffffffffL));' in bounded,
        "bounded-creek spatial keys must use a reversible 64-bit hash spread")
require('List<Site> cached=tiles.get(k);if(cached!=null)return cached;' in bounded,
        "sitesCovering must use a single cached lookup on hits")
print("PASS R75 runtime safety: Paper FULL chunk handle, self-contained sign loot, and distributed creek-cache keys.")
