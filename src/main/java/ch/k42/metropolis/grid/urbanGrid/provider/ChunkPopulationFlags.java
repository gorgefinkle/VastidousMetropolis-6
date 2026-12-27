package ch.k42.metropolis.grid.urbanGrid.provider;

import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.UUID;
import ch.k42.metropolis.generator.PlacementWorkQueue;
import org.bukkit.Chunk;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

/**
 * Durable completion flag for the entire Metropolis chunk-population pass.
 * This is later than Parcel.isPopulated(): it includes postPopulate/cutouts,
 * municipal signs, Mother Willow's chunk slice and the LOD completion hook.
 */
public final class ChunkPopulationFlags implements Listener {
    private static final String KEY_NAME = "chunk_population_complete_v1";
    private static final Map<ChunkKey, ChunkPopulationLifecycle> ACTIVE = new HashMap<>();
    private static final Map<Plugin, Boolean> REGISTERED = new WeakHashMap<>();
    private final NamespacedKey key;

    private ChunkPopulationFlags(Plugin plugin) {
        this.key = key(plugin);
    }

    public static NamespacedKey key(Plugin plugin) {
        return new NamespacedKey(plugin, KEY_NAME);
    }

    /** Register once so new chunks are marked incomplete before population. */
    public static void register(Plugin plugin) {
        synchronized (REGISTERED) {
            if (REGISTERED.containsKey(plugin)) return;
            REGISTERED.put(plugin, Boolean.TRUE);
        }
        plugin.getServer().getPluginManager().registerEvents(new ChunkPopulationFlags(plugin), plugin);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onChunkLoad(ChunkLoadEvent event) {
        Chunk chunk = event.getChunk();
        Byte complete = chunk.getPersistentDataContainer().get(this.key, PersistentDataType.BYTE);
        if (complete == null) {
            // Old disk chunks are stable and predate this marker. New chunks stay
            // incomplete until Metropolis finishes its complete population path.
            complete = event.isNewChunk() ? (byte) 0 : (byte) 1;
            chunk.getPersistentDataContainer().set(this.key, PersistentDataType.BYTE, complete);
        }
        // A previously completed chunk may be unloaded while branch jobs are
        // waiting for it. Wake those jobs on its natural reload; never request
        // the load from the branch queue itself.
        if (complete.byteValue() == 1) {
            // Wake every exact chunk-dependent shared-queue job on reload.
            // This covers reciprocal cutouts and port approaches as well as growth.
            PlacementWorkQueue.dependencyCompleted(chunk.getWorld(), chunk.getX(), chunk.getZ());
            BranchGrowthDrain.notifyChunkPopulationComplete(
                    chunk.getWorld(), chunk.getX(), chunk.getZ());
        }
    }

    public static void begin(Chunk chunk, NamespacedKey key) {
        if (chunk == null || key == null) throw new IllegalArgumentException("chunk and key are required");
        ChunkKey id = id(chunk.getWorld(), chunk.getX(), chunk.getZ());
        boolean first;
        synchronized (ACTIVE) {
            ChunkPopulationLifecycle state = ACTIVE.computeIfAbsent(id, ignored -> new ChunkPopulationLifecycle());
            first = state.begin();
        }
        if (first) chunk.getPersistentDataContainer().set(key, PersistentDataType.BYTE, (byte) 0);
    }

    /** Publish completion and wake only branch jobs waiting on this exact chunk. */
    public static boolean finish(Chunk chunk, NamespacedKey key, boolean success) {
        if (chunk == null || key == null) return false;
        ChunkKey id = id(chunk.getWorld(), chunk.getX(), chunk.getZ());
        boolean idle;
        boolean complete;
        synchronized (ACTIVE) {
            ChunkPopulationLifecycle state = ACTIVE.get(id);
            if (state == null) {
                chunk.getPersistentDataContainer().set(key, PersistentDataType.BYTE, (byte) 0);
                return false;
            }
            complete = state.finish(success);
            idle = state.isIdle();
            if (idle) ACTIVE.remove(id);
        }
        if (!idle) return false;
        chunk.getPersistentDataContainer().set(key, PersistentDataType.BYTE, complete ? (byte) 1 : (byte) 0);
        if (complete) {
            PlacementWorkQueue.dependencyCompleted(chunk.getWorld(), chunk.getX(), chunk.getZ());
            BranchGrowthDrain.notifyChunkPopulationComplete(
                    chunk.getWorld(), chunk.getX(), chunk.getZ());
        }
        return complete;
    }

    public static boolean isComplete(World world, int chunkX, int chunkZ, NamespacedKey key) {
        if (world == null || key == null || !world.isChunkLoaded(chunkX, chunkZ)) return false;
        ChunkKey id = id(world, chunkX, chunkZ);
        synchronized (ACTIVE) {
            ChunkPopulationLifecycle state = ACTIVE.get(id);
            if (state != null && state.isInProgress()) return false;
        }
        Chunk chunk = world.getChunkAt(chunkX, chunkZ);
        Byte value = chunk.getPersistentDataContainer().get(key, PersistentDataType.BYTE);
        if (value == null) {
            // Loaded chunks generated before this marker was introduced are
            // stable; new chunks are initialized by onChunkLoad or begin().
            chunk.getPersistentDataContainer().set(key, PersistentDataType.BYTE, (byte) 1);
            return true;
        }
        return value.byteValue() == 1;
    }

    private static ChunkKey id(World world, int x, int z) {
        return new ChunkKey(world.getUID(), ((long) x << 32) ^ (z & 0xffffffffL));
    }

    private record ChunkKey(UUID world, long chunk) { }
}
