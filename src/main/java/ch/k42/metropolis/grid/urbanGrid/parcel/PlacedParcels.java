package ch.k42.metropolis.grid.urbanGrid.parcel;

import ch.k42.metropolis.generator.LodCompletionSync;
import ch.k42.metropolis.generator.PlacementWorkQueue;
import ch.k42.metropolis.generator.MetropolisGenerator;
import ch.k42.metropolis.grid.common.Grid;
import ch.k42.metropolis.grid.urbanGrid.UrbanGrid;
import ch.k42.metropolis.grid.urbanGrid.provider.ChunkPopulationFlags;
import ch.k42.metropolis.plugin.MetropolisPlugin;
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
 * R30ea behavioral-source recovery from the genuine 2026-10-31 Java source,
 * checked against R30ea PlacedParcels.class disassembly.
 *
 * IMPORTANT: This intentionally reproduces R30ea's UNBOUNDED live Parcel
 * reference maps and premature action acknowledgement. Do not ship this file
 * as a fix for the Chunky memory stall. A disk-backed replacement must follow
 * save-aware lifecycle integration and world/restart testing.
 *
 * The original tracker records completed *chunk* ownership; roads and buildings
 * can finish in either order. An onChunkLoaded callback retries only when both
 * relevant chunks are loaded.
 */
public final class PlacedParcels {
    private static final Map<UUID, PlacedParcels> BY_WORLD = new ConcurrentHashMap<>();
    private static final int MARKER_CACHE_LIMIT = 131_072;
    private static final int[] DX = {0, 0, -1, 1};
    private static final int[] DZ = {-1, 1, 0, 0};

    private enum ParcelKind { ROAD, BUILDING }
    private record FinishedMarker(ParcelKind kind, int anchorX, int anchorZ) { }

    private final MetropolisPlugin plugin;
    private final NamespacedKey populationKey;
    private final NamespacedKey parcelKindKey;
    private final NamespacedKey parcelAnchorXKey;
    private final NamespacedKey parcelAnchorZKey;
    private final NamespacedKey cutoutMaskKey;
    private final NamespacedKey portRoadXKey;
    private final NamespacedKey portRoadZKey;
    private final NamespacedKey portConnectedKey;

    // Bounded acceleration cache only. Chunk PDC is authoritative.
    private final Map<Long, FinishedMarker> finished = new ConcurrentHashMap<>();
    // Active queue payloads contain coordinates only, never Parcel/UrbanGrid references.
    private final Map<String, ParcelCutoutWork> pendingCutoutWork = new ConcurrentHashMap<>();
    private final Map<String, PortApproachWork> pendingPortWork = new ConcurrentHashMap<>();
    private final Set<String> warnedRegistrations = ConcurrentHashMap.newKeySet();

    private PlacedParcels(MetropolisPlugin plugin) {
        this.plugin = plugin;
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
                current == null || current.plugin != generator.getPlugin()
                        ? new PlacedParcels(generator.getPlugin()) : current);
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

    /** True only after the retained road parcel completed its full post-population lifecycle. */
    public boolean isRoadFinishedAt(int chunkX, int chunkZ) {
        Parcel parcel = this.finished.get(key(chunkX, chunkZ));
        return parcel instanceof StreetParcel road && road.isPostPopulationFinished();
    }

    private static String cutKey(int roadX, int roadZ, int buildingX, int buildingZ) {
        return roadX + "," + roadZ + ">" + buildingX + "," + buildingZ;
    }

    /**
     * Returns true only after every known road edge touching this parcel has
     * completed its reciprocal cutout. A missing marker is a timing dependency,
     * not a reason to truncate or reject branch geometry.
     */
    public boolean areAdjacentCutoutsComplete(Parcel parcel, MetropolisGenerator generator) {
        if (parcel == null || parcel.grid == null) return true;

        int x0 = parcel.getChunkX();
        int z0 = parcel.getChunkZ();
        int x1 = x0 + Math.max(1, parcel.getChunkSizeX()) - 1;
        int z1 = z0 + Math.max(1, parcel.getChunkSizeZ()) - 1;

        if (parcel instanceof StreetParcel) {
            for (int d = 0; d < DX.length; d++) {
                int bx = x0 + DX[d], bz = z0 + DZ[d];
                Parcel neighbour = parcel.grid.peekParcel(bx, bz);
                if (neighbour != null && !(neighbour instanceof StreetParcel)
                        && this.hasCutoutsToward(neighbour, (StreetParcel) parcel, generator)
                        && !this.cut.contains(cutKey(x0, z0, bx, bz))) {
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
                    Parcel neighbour = parcel.grid.peekParcel(rx, rz);
                    if (neighbour instanceof StreetParcel
                            && this.hasCutoutsToward(parcel, (StreetParcel) neighbour, generator)
                            && !this.cut.contains(cutKey(rx, rz, x, z))) {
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
        long roadKey = key(road.getChunkX(), road.getChunkZ());
        finished.put(roadKey, road);
        OceanPortParcel port = finishedPorts.get(roadKey);
        if (port != null) connectPortOnce(roadKey, port, road, generator);
        for (int d = 0; d < 4; d++) {
            int nx = road.getChunkX() + DX[d], nz = road.getChunkZ() + DZ[d];
            Parcel parcel = finished.get(key(nx, nz));
            if (parcel != null && !(parcel instanceof StreetParcel)) {
                cutOnce(parcel, road, nx, nz, generator);
            }
        }
    }

    public void portFinished(OceanPortParcel port, int roadChunkX, int roadChunkZ,
                             MetropolisGenerator generator) {
        long roadKey = key(roadChunkX, roadChunkZ);
        finishedPorts.put(roadKey, port);
        Parcel road = finished.get(roadKey);
        if (road instanceof StreetParcel) {
            connectPortOnce(roadKey, port, (StreetParcel) road, generator);
        }
    }

    private void connectPortOnce(long roadKey, OceanPortParcel port, StreetParcel road,
                                 MetropolisGenerator generator) {
        World world = generator.getWorld();
        if (world == null || connectedPorts.contains(roadKey)) return;
        String queueKey = world.getUID() + ":port-approach:" + roadKey;
        PortApproachWork work = new PortApproachWork(queueKey, roadKey, port, road, generator);
        PortApproachWork existing = pendingPortWork.putIfAbsent(queueKey, work);
        ensurePortWork(existing == null ? work : existing);
    }

    private final class PortApproachWork implements PlacementWorkQueue.Work {
        private final String queueKey;
        private final long roadKey;
        private final OceanPortParcel port;
        private final StreetParcel road;
        private final MetropolisGenerator generator;

        PortApproachWork(String queueKey, long roadKey, OceanPortParcel port, StreetParcel road,
                         MetropolisGenerator generator) {
            this.queueKey = queueKey;
            this.roadKey = roadKey;
            this.port = port;
            this.road = road;
            this.generator = generator;
        }

        @Override
        public PlacementWorkQueue.Result drain() {
            World world = generator.getWorld();
            if (world == null) return PlacementWorkQueue.Result.retryAfter(20L);
            int x = road.getChunkX(), z = road.getChunkZ();
            if (!world.isChunkLoaded(x, z)) {
                return PlacementWorkQueue.Result.waitingFor(Set.of(
                        PlacementWorkQueue.chunkKey(x, z)));
            }
            if (connectedPorts.contains(roadKey)) {
                pendingPortWork.remove(queueKey, this);
                return PlacementWorkQueue.Result.complete();
            }
            try {
                if (!port.cutRoadApproach(road, generator)) {
                    return PlacementWorkQueue.Result.retryAfter(20L);
                }
                // Acknowledge only after the port approach blocks were written.
                connectedPorts.add(roadKey);
                pendingPortWork.remove(queueKey, this);
                LodCompletionSync.changed(generator, x, z);
                LodCompletionSync.changed(generator, port.getChunkX(), port.getChunkZ());
                return PlacementWorkQueue.Result.complete();
            } catch (RuntimeException failure) {
                generator.getPlugin().getLogger().warning("[PORT-APPROACH] Placement remains queued for road ["
                        + x + "," + z + "]: " + failure.getClass().getSimpleName()
                        + ": " + String.valueOf(failure.getMessage()));
                return PlacementWorkQueue.Result.retryAfter(20L);
            }
        }
    }

    /** Existing R30ea compatibility hook for multi-chunk parcels. */
    public void buildingFinished(Parcel building, MetropolisGenerator generator) {
        int x0 = building.getChunkX(), z0 = building.getChunkZ();
        int w = Math.max(1, building.getChunkSizeX());
        int h = Math.max(1, building.getChunkSizeZ());
        for (int x = x0; x < x0 + w; x++) {
            for (int z = z0; z < z0 + h; z++) {
                finished.put(key(x, z), building);
            }
        }
        for (int x = x0; x < x0 + w; x++) {
            for (int z = z0; z < z0 + h; z++) {
                for (int d = 0; d < 4; d++) {
                    int nx = x + DX[d], nz = z + DZ[d];
                    Parcel neighbor = finished.get(key(nx, nz));
                    if (neighbor instanceof StreetParcel) {
                        cutOnce(building, (StreetParcel) neighbor, x, z, generator);
                    }
                }
            }
        }
    }

    /** R30ea records a pasted schematic per occupied chunk, not prematurely per full footprint. */
    public void buildingChunkFinished(ClipboardParcel building, int x, int z,
                                      MetropolisGenerator generator) {
        if (x < building.getChunkX() || x >= building.getChunkX() + building.getChunkSizeX() ||
            z < building.getChunkZ() || z >= building.getChunkZ() + building.getChunkSizeZ()) {
            throw new IllegalArgumentException("Building chunk is outside schematic footprint");
        }
        finished.put(key(x, z), building);
        for (int d = 0; d < DX.length; d++) {
            Parcel p = finished.get(key(x + DX[d], z + DZ[d]));
            if (p instanceof StreetParcel) {
                cutOnce(building, (StreetParcel) p, x, z, generator);
            }
        }
    }

    /** Called after late-pasted overflow; this is a forced shared-queue job. */
    void afterOverflow(ClipboardParcel building, int x, int z,
                       MetropolisGenerator generator) {
        Parcel parcel = finished.get(key(x, z));
        if (parcel instanceof StreetParcel road && generator.getWorld() != null) {
            // Overflow may paste into this chunk after its first cutout pass;
            // reapply the exact pair through the same ACTIVE/WAITING scheduler.
            enqueueCutout(building, road, x, z, generator, true);
        }
    }

    /** Attempts a pending adjacent cutout when the road/building chunk becomes loaded. */
    public void onChunkLoaded(int x, int z, MetropolisGenerator generator) {
        if (generator.getWorld() == null) return;
        Parcel parcel = finished.get(key(x, z));
        if (parcel instanceof StreetParcel) {
            StreetParcel road = (StreetParcel) parcel;
            if (!generator.getWorld().isChunkLoaded(x, z)) return;
            for (int d = 0; d < DX.length; d++) {
                int nx = x + DX[d], nz = z + DZ[d];
                Parcel adjacent = finished.get(key(nx, nz));
                if (adjacent != null && !(adjacent instanceof StreetParcel)) {
                    cutOnce(adjacent, road, nx, nz, generator);
                }
            }
        } else if (parcel != null) {
            for (int d = 0; d < DX.length; d++) {
                int nx = x + DX[d], nz = z + DZ[d];
                Parcel adjacent = finished.get(key(nx, nz));
                if (adjacent instanceof StreetParcel) {
                    cutOnce(parcel, (StreetParcel) adjacent, x, z, generator);
                }
            }
        }
    }

    private void cutOnce(Parcel building, StreetParcel road, int buildingChunkX, int buildingChunkZ,
                         MetropolisGenerator generator) {
        enqueueCutout(building, road, buildingChunkX, buildingChunkZ, generator, false);
    }

    private void enqueueCutout(Parcel building, StreetParcel road, int buildingChunkX, int buildingChunkZ,
                               MetropolisGenerator generator, boolean force) {
        World world = generator.getWorld();
        if (world == null || building == null || road == null) return;
        String pair = cutKey(road.getChunkX(), road.getChunkZ(), buildingChunkX, buildingChunkZ);
        if (!force && this.cut.contains(pair)) return;
        String queueKey = world.getUID() + ":parcel-cutout:" + pair + (force ? ":overflow" : "");
        ParcelCutoutWork work = new ParcelCutoutWork(queueKey, pair, building, road,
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
        // The watchdog only repairs missing handles or satisfied chunk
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
        long dependency = PlacementWorkQueue.chunkKey(work.road.getChunkX(), work.road.getChunkZ());
        Set<Long> required = Set.of(dependency);
        Set<Long> ready = world.isChunkLoaded(work.road.getChunkX(), work.road.getChunkZ())
                ? required : Set.of();
        try {
            PlacementWorkQueue.ensure(work.generator.getPlugin(), world, work.queueKey,
                    work, required, ready, null);
        } catch (RuntimeException rejected) {
            work.generator.getPlugin().getLogger().warning("[PORT-APPROACH] Queue registration retained for recovery: "
                    + rejected.getClass().getSimpleName() + ": " + String.valueOf(rejected.getMessage()));
        }
    }

    private void ensureCutoutWork(ParcelCutoutWork work) {
        World world = work.generator.getWorld();
        if (world == null) return;
        int roadX = work.road.getChunkX(), roadZ = work.road.getChunkZ();
        long roadDependency = PlacementWorkQueue.chunkKey(roadX, roadZ);
        long buildingDependency = PlacementWorkQueue.chunkKey(work.buildingChunkX, work.buildingChunkZ);
        Set<Long> required = new java.util.HashSet<>();
        required.add(roadDependency);
        required.add(buildingDependency);
        Set<Long> ready = new java.util.HashSet<>();
        if (world.isChunkLoaded(roadX, roadZ)) ready.add(roadDependency);
        if (world.isChunkLoaded(work.buildingChunkX, work.buildingChunkZ)) ready.add(buildingDependency);
        try {
            PlacementWorkQueue.ensure(work.generator.getPlugin(), world, work.queueKey,
                    work, required, ready, null);
        } catch (RuntimeException rejected) {
            work.generator.getPlugin().getLogger().warning("[PARCEL-CUTOUT] Queue registration retained for recovery: "
                    + rejected.getClass().getSimpleName() + ": " + String.valueOf(rejected.getMessage()));
        }
    }

    private final class ParcelCutoutWork implements PlacementWorkQueue.Work {
        private final String queueKey;
        private final String pair;
        private final Parcel building;
        private final StreetParcel road;
        private final int buildingChunkX;
        private final int buildingChunkZ;
        private final MetropolisGenerator generator;
        private final boolean force;

        ParcelCutoutWork(String queueKey, String pair, Parcel building, StreetParcel road,
                         int buildingChunkX, int buildingChunkZ,
                         MetropolisGenerator generator, boolean force) {
            this.queueKey = queueKey;
            this.pair = pair;
            this.building = building;
            this.road = road;
            this.buildingChunkX = buildingChunkX;
            this.buildingChunkZ = buildingChunkZ;
            this.generator = generator;
            this.force = force;
        }

        @Override
        public PlacementWorkQueue.Result drain() {
            World world = generator.getWorld();
            if (world == null) return PlacementWorkQueue.Result.retryAfter(20L);
            int roadX = road.getChunkX(), roadZ = road.getChunkZ();
            if (!world.isChunkLoaded(roadX, roadZ)
                    || !world.isChunkLoaded(buildingChunkX, buildingChunkZ)) {
                long roadDependency = PlacementWorkQueue.chunkKey(roadX, roadZ);
                long buildingDependency = PlacementWorkQueue.chunkKey(buildingChunkX, buildingChunkZ);
                return roadDependency == buildingDependency
                        ? PlacementWorkQueue.Result.waitingFor(Set.of(roadDependency))
                        : PlacementWorkQueue.Result.waitingFor(Set.of(roadDependency, buildingDependency));
            }
            if (!force && cut.contains(pair)) {
                pendingCutoutWork.remove(queueKey, this);
                return PlacementWorkQueue.Result.complete();
            }
            try {
                if (building instanceof ClipboardParcel clipboard) {
                    clipboard.makeCutoutsToward(road, generator);
                } else if (building instanceof MorphomosParcel morphomos) {
                    morphomos.makeCutoutsToward(road, generator);
                }
                // Publish dependent growth/LOD only after the cutout itself succeeds.
                generator.getDecayProvider().onCutoutsCompleted(building);
                generator.getDecayProvider().onCutoutsCompleted(road);
                LodCompletionSync.changed(generator, buildingChunkX, buildingChunkZ);
                LodCompletionSync.changed(generator, roadX, roadZ);
                cut.add(pair);
                pendingCutoutWork.remove(queueKey, this);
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
