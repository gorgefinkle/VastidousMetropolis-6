package ch.k42.metropolis.grid.urbanGrid.parcel;

import ch.k42.metropolis.generator.LodCompletionSync;
import ch.k42.metropolis.generator.PlacementWorkQueue;
import ch.k42.metropolis.generator.MetropolisGenerator;
import ch.k42.metropolis.grid.common.Grid;
import ch.k42.metropolis.grid.urbanGrid.UrbanGrid;
import ch.k42.metropolis.grid.urbanGrid.provider.ChunkPopulationFlags;
import ch.k42.metropolis.plugin.MetropolisPlugin;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.NamespacedKey;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.World;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.HashSet;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Coordinate-based per-world cutout and port coordinator.
 *
 * Completion roles and cutout idempotence are persisted in chunk PDC. The
 * bounded in-memory marker cache is disposable; queued tasks retain only
 * coordinates and re-resolve parcel objects after the required chunks have
 * completed population. This allows GridProvider to evict and rebuild tiles.
 */
public final class PlacedParcels {
    private static final Map<UUID, PlacedParcels> BY_WORLD = new ConcurrentHashMap<>();
    private static final int MARKER_CACHE_LIMIT = 131_072;
    private static final int[] DX = {0, 0, -1, 1};
    private static final int[] DZ = {-1, 1, 0, 0};

    private enum ParcelKind { ROAD, BUILDING }
    private record FinishedMarker(ParcelKind kind, int anchorX, int anchorZ) { }

    private final MetropolisPlugin plugin;
    private final UUID worldId;
    private final MetropolisGenerator generator;
    private final NamespacedKey populationKey;
    private final NamespacedKey parcelKindKey;
    private final NamespacedKey parcelAnchorXKey;
    private final NamespacedKey parcelAnchorZKey;
    private final NamespacedKey cutoutMaskKey;
    private final NamespacedKey portRoadXKey;
    private final NamespacedKey portRoadZKey;
    private final NamespacedKey portConnectedKey;

    // Bounded acceleration cache only. Chunk PDC is authoritative.
    private final ConcurrentHashMap<Long, FinishedMarker> finished = new ConcurrentHashMap<>();
    // Active queue payloads contain coordinates only, never Parcel/UrbanGrid references.
    private final Map<String, ParcelCutoutWork> pendingCutoutWork = new ConcurrentHashMap<>();
    private final Map<String, PortApproachWork> pendingPortWork = new ConcurrentHashMap<>();
    private final Set<String> warnedRegistrations = ConcurrentHashMap.newKeySet();
    private volatile boolean loadedStateRehydrated;

    private PlacedParcels(MetropolisPlugin plugin, UUID worldId, MetropolisGenerator generator) {
        this.plugin = plugin;
        this.worldId = worldId;
        this.generator = generator;
        this.populationKey = ChunkPopulationFlags.key(plugin);
        this.parcelKindKey = new NamespacedKey(plugin, "parcel-completion-kind-v1");
        this.parcelAnchorXKey = new NamespacedKey(plugin, "parcel-completion-anchor-x-v1");
        this.parcelAnchorZKey = new NamespacedKey(plugin, "parcel-completion-anchor-z-v1");
        this.cutoutMaskKey = new NamespacedKey(plugin, "parcel-cutout-complete-mask-v1");
        this.portRoadXKey = new NamespacedKey(plugin, "parcel-port-road-x-v1");
        this.portRoadZKey = new NamespacedKey(plugin, "parcel-port-road-z-v1");
        this.portConnectedKey = new NamespacedKey(plugin, "parcel-port-approach-complete-v1");
    }

    public static PlacedParcels of(MetropolisGenerator generator) {
        World world = generator.getWorld();
        if (world == null) {
            throw new IllegalStateException("Cannot track parcel cutouts before world initialization");
        }
        return BY_WORLD.compute(world.getUID(), (uid, current) ->
                current == null || current.plugin != generator.getPlugin() || current.generator != generator
                        ? new PlacedParcels(generator.getPlugin(), world.getUID(), generator) : current);
    }

    public static void shutdownNow(Plugin plugin) {
        if (plugin == null) return;
        BY_WORLD.entrySet().removeIf(entry -> {
            PlacedParcels scope = entry.getValue();
            if (scope.plugin != plugin) return false;
            scope.finished.clear();
            scope.pendingCutoutWork.clear();
            scope.pendingPortWork.clear();
            scope.warnedRegistrations.clear();
            return true;
        });
    }

    private static long key(int x, int z) {
        return ((long) x << 32) ^ (z & 0xffffffffL);
    }

    private boolean isPopulationComplete(World world, int chunkX, int chunkZ) {
        return world != null && ChunkPopulationFlags.isComplete(world, chunkX, chunkZ, this.populationKey);
    }

    private Parcel parcelAt(MetropolisGenerator generator, int chunkX, int chunkZ) {
        if (generator == null || generator.getWorld() == null) return null;
        Grid grid = generator.getGridProvider().getGrid(chunkX, chunkZ);
        return grid instanceof UrbanGrid urban ? urban.getParcel(chunkX, chunkZ) : null;
    }

    private FinishedMarker markerFromParcel(Parcel parcel) {
        if (parcel instanceof StreetParcel) {
            return new FinishedMarker(ParcelKind.ROAD, parcel.getChunkX(), parcel.getChunkZ());
        }
        if (parcel instanceof ClipboardParcel || parcel instanceof MorphomosParcel) {
            return new FinishedMarker(ParcelKind.BUILDING, parcel.getChunkX(), parcel.getChunkZ());
        }
        return null;
    }

    private void rememberFinished(int chunkX, int chunkZ, FinishedMarker marker) {
        if (marker == null) return;
        this.finished.put(key(chunkX, chunkZ), marker);
        if (this.finished.size() > MARKER_CACHE_LIMIT) {
            ch.k42.metropolis.grid.urbanGrid.wild.SpatialCache.prune(
                    this.finished, MARKER_CACHE_LIMIT, MARKER_CACHE_LIMIT * 3 / 4);
        }
    }

    private void persistFinished(Chunk chunk, Parcel parcel) {
        if (chunk == null || parcel == null) return;
        FinishedMarker marker = markerFromParcel(parcel);
        if (marker == null) return;
        var pdc = chunk.getPersistentDataContainer();
        pdc.set(this.parcelKindKey, PersistentDataType.BYTE,
                marker.kind() == ParcelKind.ROAD ? (byte) 1 : (byte) 2);
        pdc.set(this.parcelAnchorXKey, PersistentDataType.INTEGER, marker.anchorX());
        pdc.set(this.parcelAnchorZKey, PersistentDataType.INTEGER, marker.anchorZ());
        rememberFinished(chunk.getX(), chunk.getZ(), marker);
    }

    /** Durable chunk marker is authoritative; this bounded cache is only a shortcut. */
    private FinishedMarker finishedMarker(World world, int chunkX, int chunkZ,
                                            MetropolisGenerator generator) {
        if (!isPopulationComplete(world, chunkX, chunkZ)) return null;
        long id = key(chunkX, chunkZ);
        FinishedMarker marker = this.finished.get(id);
        if (marker != null) return marker;
        if (!world.isChunkLoaded(chunkX, chunkZ)) return null;

        Chunk chunk = world.getChunkAt(chunkX, chunkZ);
        var pdc = chunk.getPersistentDataContainer();
        Byte storedKind = pdc.get(this.parcelKindKey, PersistentDataType.BYTE);
        Integer anchorX = pdc.get(this.parcelAnchorXKey, PersistentDataType.INTEGER);
        Integer anchorZ = pdc.get(this.parcelAnchorZKey, PersistentDataType.INTEGER);
        if (storedKind != null && anchorX != null && anchorZ != null) {
            ParcelKind kind = storedKind.byteValue() == 1 ? ParcelKind.ROAD
                    : storedKind.byteValue() == 2 ? ParcelKind.BUILDING : null;
            if (kind != null) {
                marker = new FinishedMarker(kind, anchorX, anchorZ);
                rememberFinished(chunkX, chunkZ, marker);
                return marker;
            }
        }

        // One-time migration for chunks completed before R122 persisted parcel roles.
        Parcel parcel = parcelAt(generator, chunkX, chunkZ);
        marker = markerFromParcel(parcel);
        if (marker != null) persistFinished(chunk, parcel);
        return marker;
    }

    /** True only after a road's full population lifecycle was published. */
    public boolean isRoadFinishedAt(int chunkX, int chunkZ) {
        World world = Bukkit.getWorld(this.worldId);
        FinishedMarker marker = finishedMarker(world, chunkX, chunkZ, this.generator);
        return marker != null && marker.kind() == ParcelKind.ROAD;
    }

    private static String cutKey(int roadX, int roadZ, int buildingX, int buildingZ) {
        return roadX + "," + roadZ + ">" + buildingX + "," + buildingZ;
    }

    private static int cutoutDirectionBit(int buildingX, int buildingZ,
                                          int roadX, int roadZ) {
        return ParcelCutoutDirectionMask.fromAdjacentChunks(buildingX, buildingZ, roadX, roadZ);
    }

    static int withCutoutDirection(int mask, int directionBit) {
        return ParcelCutoutDirectionMask.withDirection(mask, directionBit);
    }

    private boolean isCutoutComplete(World world, int buildingX, int buildingZ,
                                     int roadX, int roadZ) {
        int bit = cutoutDirectionBit(buildingX, buildingZ, roadX, roadZ);
        if (bit == 0 || world == null || !world.isChunkLoaded(buildingX, buildingZ)) return false;
        Byte mask = world.getChunkAt(buildingX, buildingZ).getPersistentDataContainer()
                .get(this.cutoutMaskKey, PersistentDataType.BYTE);
        return mask != null && ParcelCutoutDirectionMask.contains(Byte.toUnsignedInt(mask), bit);
    }

    private void markCutoutComplete(World world, int buildingX, int buildingZ,
                                    int roadX, int roadZ) {
        int bit = cutoutDirectionBit(buildingX, buildingZ, roadX, roadZ);
        if (bit == 0 || !world.isChunkLoaded(buildingX, buildingZ)) {
            throw new IllegalStateException("Cannot persist cutout state without its loaded building chunk");
        }
        Chunk chunk = world.getChunkAt(buildingX, buildingZ);
        var pdc = chunk.getPersistentDataContainer();
        Byte previous = pdc.get(this.cutoutMaskKey, PersistentDataType.BYTE);
        int updated = withCutoutDirection(previous == null ? 0 : Byte.toUnsignedInt(previous), bit);
        pdc.set(this.cutoutMaskKey, PersistentDataType.BYTE, (byte) updated);
    }

    private String cutoutQueueKey(World world, int roadX, int roadZ,
                                  int buildingX, int buildingZ, boolean force) {
        return world.getUID() + ":parcel-cutout:"
                + cutKey(roadX, roadZ, buildingX, buildingZ) + (force ? ":overflow" : "");
    }

    /**
     * Returns false while a known-complete adjacent road still has an
     * unfinished reciprocal cutout. It never keeps a Parcel object alive.
     */
    public boolean areAdjacentCutoutsComplete(Parcel parcel, MetropolisGenerator generator) {
        if (parcel == null || parcel.grid == null || generator == null || generator.getWorld() == null) return true;
        World world = generator.getWorld();
        int x0 = parcel.getChunkX(), z0 = parcel.getChunkZ();
        int x1 = x0 + Math.max(1, parcel.getChunkSizeX()) - 1;
        int z1 = z0 + Math.max(1, parcel.getChunkSizeZ()) - 1;

        // Resolve the deterministic parcel plan even when the neighbouring
        // chunk is unloaded or has not completed population yet. The queued
        // operation itself waits for both durable population markers, so a
        // restart cannot make an unfinished reciprocal cutout disappear
        // merely because its neighbour had not been loaded during recovery.
        if (parcel instanceof StreetParcel roadParcel) {
            for (int d = 0; d < DX.length; d++) {
                int bx = x0 + DX[d], bz = z0 + DZ[d];
                Parcel building = parcelAt(generator, bx, bz);
                if (building != null && !(building instanceof StreetParcel)
                        && hasCutoutsToward(building, roadParcel, generator)
                        && !isCutoutComplete(world, bx, bz, x0, z0)) {
                    cutOnce(building, roadParcel, bx, bz, generator);
                    return false;
                }
            }
            return true;
        }

        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                if (x != x0 && x != x1 && z != z0 && z != z1) continue;
                for (int d = 0; d < DX.length; d++) {
                    int rx = x + DX[d], rz = z + DZ[d];
                    Parcel neighbour = parcelAt(generator, rx, rz);
                    if (neighbour instanceof StreetParcel road
                            && hasCutoutsToward(parcel, road, generator)
                            && !isCutoutComplete(world, x, z, rx, rz)) {
                        cutOnce(parcel, road, x, z, generator);
                        return false;
                    }
                }
            }
        }
        return true;
    }

    private boolean hasCutoutsToward(Parcel building, StreetParcel road, MetropolisGenerator generator) {
        if (building instanceof ClipboardParcel) {
            return ((ClipboardParcel) building).hasCutoutsToward(road);
        }
        if (building instanceof MorphomosParcel) {
            return ((MorphomosParcel) building).hasCutoutsToward(road, generator);
        }
        return false;
    }

    /** A completed road may satisfy already-completed adjacent building chunks. */
    public void roadFinished(StreetParcel road, MetropolisGenerator generator) {
        if (road == null || generator.getWorld() == null) return;
        World world = generator.getWorld();
        if (world.isChunkLoaded(road.getChunkX(), road.getChunkZ())) {
            persistFinished(world.getChunkAt(road.getChunkX(), road.getChunkZ()), road);
        }
        for (int d = 0; d < DX.length; d++) {
            int nx = road.getChunkX() + DX[d], nz = road.getChunkZ() + DZ[d];
            FinishedMarker marker = finishedMarker(world, nx, nz, generator);
            if (marker == null || marker.kind() != ParcelKind.BUILDING) continue;
            Parcel building = parcelAt(generator, nx, nz);
            if (building != null) cutOnce(building, road, nx, nz, generator);
        }
    }

    /**
     * A port publishes its road coordinates on its own chunk before the work
     * is queued. If the road finishes later, or the server restarts, the PDC
     * record is sufficient to reconstruct the pending approach.
     */
    public void portFinished(OceanPortParcel port, int roadChunkX, int roadChunkZ,
                             MetropolisGenerator generator) {
        if (port == null || generator.getWorld() == null) return;
        World world = generator.getWorld();
        int portX = port.getChunkX(), portZ = port.getChunkZ();
        if (!world.isChunkLoaded(portX, portZ)) return;
        Chunk chunk = world.getChunkAt(portX, portZ);
        chunk.getPersistentDataContainer().set(this.portRoadXKey,
                PersistentDataType.INTEGER, roadChunkX);
        chunk.getPersistentDataContainer().set(this.portRoadZKey,
                PersistentDataType.INTEGER, roadChunkZ);
        enqueuePortWork(portX, portZ, roadChunkX, roadChunkZ, generator);
    }

    private void enqueuePortWork(int portX, int portZ, int roadX, int roadZ,
                                 MetropolisGenerator generator) {
        World world = generator.getWorld();
        if (world == null) return;
        String queueKey = world.getUID() + ":port-approach:"
                + portX + ":" + portZ + ":" + roadX + ":" + roadZ;
        PortApproachWork work = new PortApproachWork(queueKey, portX, portZ, roadX, roadZ, generator);
        PortApproachWork existing = pendingPortWork.putIfAbsent(queueKey, work);
        ensurePortWork(existing == null ? work : existing);
    }

    private final class PortApproachWork implements PlacementWorkQueue.Work {
        private final String queueKey;
        private final int portX, portZ, roadX, roadZ;
        private final MetropolisGenerator generator;

        PortApproachWork(String queueKey, int portX, int portZ, int roadX, int roadZ,
                         MetropolisGenerator generator) {
            this.queueKey = queueKey;
            this.portX = portX;
            this.portZ = portZ;
            this.roadX = roadX;
            this.roadZ = roadZ;
            this.generator = generator;
        }

        @Override
        public PlacementWorkQueue.Result drain() {
            World world = generator.getWorld();
            if (world == null) return PlacementWorkQueue.Result.retryAfter(20L);
            Set<Long> unresolved = new HashSet<>();
            if (!isPopulationComplete(world, portX, portZ)) {
                unresolved.add(PlacementWorkQueue.chunkKey(portX, portZ));
            }
            if (!isPopulationComplete(world, roadX, roadZ)) {
                unresolved.add(PlacementWorkQueue.chunkKey(roadX, roadZ));
            }
            if (!unresolved.isEmpty()) return PlacementWorkQueue.Result.waitingFor(unresolved);

            Chunk portChunk = world.getChunkAt(portX, portZ);
            Byte connected = portChunk.getPersistentDataContainer()
                    .get(portConnectedKey, PersistentDataType.BYTE);
            if (connected != null && connected.byteValue() == 1) {
                return PlacementWorkQueue.Result.complete();
            }

            try {
                Parcel portParcel = parcelAt(generator, portX, portZ);
                Parcel roadParcel = parcelAt(generator, roadX, roadZ);
                if (portParcel == null || roadParcel == null) {
                    return PlacementWorkQueue.Result.retryAfter(20L);
                }
                if (!(portParcel instanceof OceanPortParcel port)
                        || !(roadParcel instanceof StreetParcel road)) {
                    portChunk.getPersistentDataContainer().set(portConnectedKey,
                            PersistentDataType.BYTE, (byte) 1);
                    return PlacementWorkQueue.Result.complete();
                }
                if (!port.cutRoadApproach(road, generator)) {
                    return PlacementWorkQueue.Result.retryAfter(20L);
                }
                portChunk.getPersistentDataContainer().set(portConnectedKey,
                        PersistentDataType.BYTE, (byte) 1);
                LodCompletionSync.changed(generator, roadX, roadZ);
                LodCompletionSync.changed(generator, portX, portZ);
                return PlacementWorkQueue.Result.complete();
            } catch (RuntimeException failure) {
                generator.getPlugin().getLogger().warning("[PORT-APPROACH] Placement remains queued for road ["
                        + roadX + "," + roadZ + "]: " + failure.getClass().getSimpleName()
                        + ": " + String.valueOf(failure.getMessage()));
                return PlacementWorkQueue.Result.retryAfter(20L);
            }
        }
    }

    /** Multi-chunk buildings publish a compact marker for each occupied, loaded slice. */
    public void buildingFinished(Parcel building, MetropolisGenerator generator) {
        if (building == null || generator.getWorld() == null) return;
        World world = generator.getWorld();
        int x0 = building.getChunkX(), z0 = building.getChunkZ();
        int w = Math.max(1, building.getChunkSizeX());
        int h = Math.max(1, building.getChunkSizeZ());
        for (int x = x0; x < x0 + w; x++) {
            for (int z = z0; z < z0 + h; z++) {
                if (world.isChunkLoaded(x, z)) {
                    persistFinished(world.getChunkAt(x, z), building);
                }
            }
        }
        for (int x = x0; x < x0 + w; x++) {
            for (int z = z0; z < z0 + h; z++) {
                for (int d = 0; d < DX.length; d++) {
                    int nx = x + DX[d], nz = z + DZ[d];
                    FinishedMarker marker = finishedMarker(world, nx, nz, generator);
                    if (marker == null || marker.kind() != ParcelKind.ROAD) continue;
                    Parcel road = parcelAt(generator, nx, nz);
                    if (road instanceof StreetParcel street) {
                        cutOnce(building, street, x, z, generator);
                    }
                }
            }
        }
    }

    /** R30ea records a pasted schematic per occupied chunk, not prematurely per full footprint. */
    public void buildingChunkFinished(ClipboardParcel building, int x, int z,
                                      MetropolisGenerator generator) {
        if (x < building.getChunkX() || x >= building.getChunkX() + building.getChunkSizeX()
                || z < building.getChunkZ() || z >= building.getChunkZ() + building.getChunkSizeZ()) {
            throw new IllegalArgumentException("Building chunk is outside schematic footprint");
        }
        queueAdjacentRoadCutouts(building, x, z, generator, false);
    }

    /**
     * Publish one completed clipboard slice as BUILDING, then reconcile only
     * its four cardinal neighbors. This is shared by ordinary parcel slices
     * and oversized-schematic overflow slices.
     */
    private void queueAdjacentRoadCutouts(Parcel building, int buildingChunkX, int buildingChunkZ,
                                          MetropolisGenerator generator, boolean force) {
        World world = generator.getWorld();
        if (world == null || building == null
                || !world.isChunkLoaded(buildingChunkX, buildingChunkZ)) return;

        // An overflow slice may previously have carried a ROAD marker. The
        // pasted schematic now owns that chunk, so replace the old role first.
        persistFinished(world.getChunkAt(buildingChunkX, buildingChunkZ), building);

        for (ParcelCutoutDirectionMask.CutoutPair pair
                : ParcelCutoutDirectionMask.adjacentRoadPairs(buildingChunkX, buildingChunkZ)) {
            FinishedMarker marker = finishedMarker(world, pair.roadX(), pair.roadZ(), generator);
            if (marker == null || marker.kind() != ParcelKind.ROAD) continue;
            Parcel road = parcelAt(generator, pair.roadX(), pair.roadZ());
            if (road instanceof StreetParcel street
                    && hasCutoutsToward(building, street, generator)) {
                enqueueCutout(building, street, pair.buildingX(), pair.buildingZ(), generator, force);
            }
        }
    }

    /** Overflow slices are BUILDING chunks; replay their adjacent road pairs after the paste. */
    void afterOverflow(ClipboardParcel building, int x, int z,
                       MetropolisGenerator generator) {
        queueAdjacentRoadCutouts(building, x, z, generator, true);
    }

    /** Rehydrate old completion markers and retry only pairs touching this loaded chunk. */
    public void onChunkLoaded(int x, int z, MetropolisGenerator generator) {
        World world = generator.getWorld();
        if (world == null || !world.isChunkLoaded(x, z)) return;

        FinishedMarker marker = finishedMarker(world, x, z, generator);
        if (marker != null) {
            Parcel parcel = parcelAt(generator, x, z);
            if (marker.kind() == ParcelKind.ROAD) {
                if (parcel instanceof StreetParcel road) roadFinished(road, generator);
            } else if (marker.kind() == ParcelKind.BUILDING) {
                // Overflow slices are outside their owner's declared parcel
                // rectangle, so resolve the durable owner anchor instead of
                // trusting parcelAt(x,z), which still describes the old plan.
                Parcel owner = parcelAt(generator, marker.anchorX(), marker.anchorZ());
                if (owner == null) owner = parcel;
                if (owner instanceof ClipboardParcel clipboard) {
                    boolean declaredSlice = x >= clipboard.getChunkX()
                            && x < clipboard.getChunkX() + clipboard.getChunkSizeX()
                            && z >= clipboard.getChunkZ()
                            && z < clipboard.getChunkZ() + clipboard.getChunkSizeZ();
                    if (declaredSlice) buildingChunkFinished(clipboard, x, z, generator);
                    else queueAdjacentRoadCutouts(clipboard, x, z, generator, false);
                } else if (owner != null && !(owner instanceof StreetParcel)) {
                    buildingFinished(owner, generator);
                }
            }
        }

        Chunk chunk = world.getChunkAt(x, z);
        Integer roadX = chunk.getPersistentDataContainer()
                .get(this.portRoadXKey, PersistentDataType.INTEGER);
        Integer roadZ = chunk.getPersistentDataContainer()
                .get(this.portRoadZKey, PersistentDataType.INTEGER);
        Byte connected = chunk.getPersistentDataContainer()
                .get(this.portConnectedKey, PersistentDataType.BYTE);
        if (roadX != null && roadZ != null && (connected == null || connected.byteValue() != 1)) {
            enqueuePortWork(x, z, roadX, roadZ, generator);
        }
    }

    private Parcel finishedParcel(World world, int chunkX, int chunkZ,
                                  MetropolisGenerator generator) {
        return finishedMarker(world, chunkX, chunkZ, generator) == null
                ? null : parcelAt(generator, chunkX, chunkZ);
    }

    private void cutOnce(Parcel building, StreetParcel road, int buildingChunkX, int buildingChunkZ,
                         MetropolisGenerator generator) {
        enqueueCutout(building, road, buildingChunkX, buildingChunkZ, generator, false);
    }

    private void enqueueCutout(Parcel building, StreetParcel road, int buildingChunkX, int buildingChunkZ,
                               MetropolisGenerator generator, boolean force) {
        World world = generator.getWorld();
        if (world == null || building == null || road == null) return;
        int roadX = road.getChunkX(), roadZ = road.getChunkZ();
        String pairKey = cutKey(roadX, roadZ, buildingChunkX, buildingChunkZ);
        if (cutoutDirectionBit(buildingChunkX, buildingChunkZ, roadX, roadZ) == 0) {
            warnRegistration("invalid-cutout:" + pairKey, "PARCEL-CUTOUT",
                    new IllegalArgumentException("Refusing non-adjacent building/road pair: building ["
                            + buildingChunkX + "," + buildingChunkZ + "], road [" + roadX + "," + roadZ + "]"));
            return;
        }
        if (!force && isCutoutComplete(world, buildingChunkX, buildingChunkZ, roadX, roadZ)) return;
        String queueKey = cutoutQueueKey(world, roadX, roadZ, buildingChunkX, buildingChunkZ, force);
        ParcelCutoutWork work = new ParcelCutoutWork(queueKey,
                building.getChunkX(), building.getChunkZ(), roadX, roadZ,
                buildingChunkX, buildingChunkZ, generator, force);
        ParcelCutoutWork existing = pendingCutoutWork.putIfAbsent(queueKey, work);
        ensureCutoutWork(existing == null ? work : existing);
    }

    /**
     * Watchdog recovery for a rejected/lost scheduler registration. The maps
     * below contain payloads only; all actual scheduling remains in
     * PlacementWorkQueue.
     */
    public void resumePendingPlacementWork(MetropolisGenerator generator) {
        // A server restart loses in-memory queue handles. Rehydrate durable,
        // incomplete port and parcel-pair state from chunks already loaded
        // before the plugin's first ChunkLoadEvent. This is one scan per world
        // scope; later chunks are handled by onChunkLoaded().
        World world = generator.getWorld();
        if (world != null && !this.loadedStateRehydrated) {
            synchronized (this) {
                if (!this.loadedStateRehydrated) {
                    this.loadedStateRehydrated = true;
                    for (Chunk chunk : world.getLoadedChunks()) {
                        if (isPopulationComplete(world, chunk.getX(), chunk.getZ())) {
                            onChunkLoaded(chunk.getX(), chunk.getZ(), generator);
                        }
                    }
                }
            }
        }
        // The recurring watchdog only repairs missing handles or satisfied
        // dependencies. It must not restart a retry delay after a failed cutout.
        for (PortApproachWork work : pendingPortWork.values()) {
            ensurePortWork(work);
        }
        for (ParcelCutoutWork work : pendingCutoutWork.values()) {
            ensureCutoutWork(work);
        }
    }

    private void ensurePortWork(PortApproachWork work) {
        World world = work.generator.getWorld();
        if (world == null) return;
        Set<Long> required = Set.of(
                PlacementWorkQueue.chunkKey(work.portX, work.portZ),
                PlacementWorkQueue.chunkKey(work.roadX, work.roadZ));
        Set<Long> ready = new HashSet<>();
        if (isPopulationComplete(world, work.portX, work.portZ)) {
            ready.add(PlacementWorkQueue.chunkKey(work.portX, work.portZ));
        }
        if (isPopulationComplete(world, work.roadX, work.roadZ)) {
            ready.add(PlacementWorkQueue.chunkKey(work.roadX, work.roadZ));
        }
        try {
            PlacementWorkQueue.ensure(this.plugin, world, work.queueKey, work, required, ready,
                    () -> pendingPortWork.remove(work.queueKey, work));
        } catch (RuntimeException rejected) {
            warnRegistration("port:" + work.queueKey, "PORT-APPROACH", rejected);
        }
    }

    private void ensureCutoutWork(ParcelCutoutWork work) {
        World world = work.generator.getWorld();
        if (world == null) return;
        Set<Long> required = Set.of(
                PlacementWorkQueue.chunkKey(work.roadX, work.roadZ),
                PlacementWorkQueue.chunkKey(work.buildingChunkX, work.buildingChunkZ));
        Set<Long> ready = new HashSet<>();
        if (isPopulationComplete(world, work.roadX, work.roadZ)) {
            ready.add(PlacementWorkQueue.chunkKey(work.roadX, work.roadZ));
        }
        if (isPopulationComplete(world, work.buildingChunkX, work.buildingChunkZ)) {
            ready.add(PlacementWorkQueue.chunkKey(work.buildingChunkX, work.buildingChunkZ));
        }
        try {
            PlacementWorkQueue.ensure(this.plugin, world, work.queueKey, work, required, ready,
                    () -> completeCutoutWork(work));
        } catch (RuntimeException rejected) {
            warnRegistration("cutout:" + work.queueKey, "PARCEL-CUTOUT", rejected);
        }
    }

    private void completeCutoutWork(ParcelCutoutWork work) {
        pendingCutoutWork.remove(work.queueKey, work);
        try {
            Parcel building = parcelAt(work.generator, work.buildingAnchorX, work.buildingAnchorZ);
            Parcel road = parcelAt(work.generator, work.roadX, work.roadZ);
            if (building != null) work.generator.getDecayProvider().onCutoutsCompleted(building);
            if (road != null) work.generator.getDecayProvider().onCutoutsCompleted(road);
        } catch (RuntimeException failure) {
            this.plugin.getLogger().warning("[PARCEL-CUTOUT] Completion notification failed for "
                    + work.queueKey + ": " + failure.getClass().getSimpleName()
                    + ": " + String.valueOf(failure.getMessage()));
        }
    }

    private void warnRegistration(String key, String label, RuntimeException failure) {
        if (!warnedRegistrations.add(key)) return;
        if (warnedRegistrations.size() > 4096) warnedRegistrations.clear();
        this.plugin.getLogger().warning("[" + label + "] Queue registration retained for recovery: "
                + failure.getClass().getSimpleName() + ": " + String.valueOf(failure.getMessage()));
    }

    private final class ParcelCutoutWork implements PlacementWorkQueue.Work {
        private final String queueKey;
        private final int buildingAnchorX, buildingAnchorZ;
        private final int roadX, roadZ;
        private final int buildingChunkX, buildingChunkZ;
        private final MetropolisGenerator generator;
        private final boolean force;

        ParcelCutoutWork(String queueKey,
                         int buildingAnchorX, int buildingAnchorZ,
                         int roadX, int roadZ, int buildingChunkX, int buildingChunkZ,
                         MetropolisGenerator generator, boolean force) {
            this.queueKey = queueKey;
            this.buildingAnchorX = buildingAnchorX;
            this.buildingAnchorZ = buildingAnchorZ;
            this.roadX = roadX;
            this.roadZ = roadZ;
            this.buildingChunkX = buildingChunkX;
            this.buildingChunkZ = buildingChunkZ;
            this.generator = generator;
            this.force = force;
        }

        @Override
        public PlacementWorkQueue.Result drain() {
            World world = generator.getWorld();
            if (world == null) return PlacementWorkQueue.Result.retryAfter(20L);
            Set<Long> unresolved = new HashSet<>();
            if (!isPopulationComplete(world, roadX, roadZ)) {
                unresolved.add(PlacementWorkQueue.chunkKey(roadX, roadZ));
            }
            if (!isPopulationComplete(world, buildingChunkX, buildingChunkZ)) {
                unresolved.add(PlacementWorkQueue.chunkKey(buildingChunkX, buildingChunkZ));
            }
            if (!unresolved.isEmpty()) return PlacementWorkQueue.Result.waitingFor(unresolved);

            if (!force && isCutoutComplete(world, buildingChunkX, buildingChunkZ, roadX, roadZ)) {
                return PlacementWorkQueue.Result.complete();
            }
            try {
                Parcel building = parcelAt(generator, buildingAnchorX, buildingAnchorZ);
                Parcel roadParcel = parcelAt(generator, roadX, roadZ);
                if (!(roadParcel instanceof StreetParcel road)
                        || !(building instanceof ClipboardParcel || building instanceof MorphomosParcel)) {
                    return PlacementWorkQueue.Result.complete();
                }
                if (!hasCutoutsToward(building, road, generator)) {
                    return PlacementWorkQueue.Result.complete();
                }
                if (building instanceof ClipboardParcel clipboard) {
                    clipboard.makeCutoutsToward(road, generator);
                } else if (building instanceof MorphomosParcel morphomos) {
                    morphomos.makeCutoutsToward(road, generator);
                }
                markCutoutComplete(world, buildingChunkX, buildingChunkZ, roadX, roadZ);
                LodCompletionSync.changed(generator, buildingChunkX, buildingChunkZ);
                LodCompletionSync.changed(generator, roadX, roadZ);
                return PlacementWorkQueue.Result.complete();
            } catch (RuntimeException failure) {
                generator.getPlugin().getLogger().warning("[PARCEL-CUTOUT] Cutout remains queued for road ["
                        + roadX + "," + roadZ + "] and building chunk ["
                        + buildingChunkX + "," + buildingChunkZ + "]: "
                        + failure.getClass().getSimpleName() + ": " + String.valueOf(failure.getMessage()));
                return PlacementWorkQueue.Result.retryAfter(20L);
            }
        }
    }
}
