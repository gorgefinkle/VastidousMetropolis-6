package ch.k42.metropolis.grid.urbanGrid.signs;

import ch.k42.metropolis.grid.urbanGrid.layout.RoadShapes;
import ch.k42.metropolis.grid.urbanGrid.enums.PieceOpenness;
import ch.k42.metropolis.grid.urbanGrid.enums.RoadType;
import ch.k42.metropolis.grid.urbanGrid.parcel.PlacedParcels;
import ch.k42.metropolis.grid.urbanGrid.parcel.StreetParcel;
import ch.k42.metropolis.grid.urbanGrid.provider.ChunkPopulationFlags;
import ch.k42.metropolis.generator.PlacementWorkQueue;
import ch.k42.metropolis.plugin.MetropolisPlugin;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.bukkit.api.CraftEngineItems;
import net.momirealms.craftengine.bukkit.api.event.CraftEngineReloadEvent;
import net.momirealms.craftengine.bukkit.api.event.CustomBlockBreakEvent;
import net.momirealms.craftengine.bukkit.api.event.CustomBlockPlaceEvent;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.block.property.Property;
import net.momirealms.craftengine.core.util.Direction;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.type.Slab;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Places municipal road and highway signs from the generated road-shape plan.
 *
 * Sign positions are calculated from the road topology and fixed intersection
 * anchors. No road-block, pillar, vanilla-sign, or chunk-load discovery pass is
 * used. Street-name posts are physical vanilla multiblocks (smooth-stone double
 * slab + harvestable iron bars) carrying individually breakable CraftEngine
 * directional sign boards.
 */
public final class MunicipalSignPlacer implements Listener {
    private static final String ITEM_OWNER_VALUE = "metropolis-craftengine-municipal-sign-item-v1";
    private static final String LABEL_OWNER_VALUE = "metropolis-craftengine-municipal-sign-label-v1";

    private static final int[] CORNER_X = {1, 14, 14, 1};
    private static final int[] CORNER_Z = {1, 1, 14, 14};
    private static final int[][] CORNER_DIRECTIONS = {
        {PieceOpenness.N, PieceOpenness.W},
        {PieceOpenness.N, PieceOpenness.E},
        {PieceOpenness.S, PieceOpenness.E},
        {PieceOpenness.S, PieceOpenness.W}
    };

    private static final String ROAD_BLOCK_ID = "metropolis:road_sign_block";
    private static final String STOP_BLOCK_ID = "metropolis:stop_sign_block";
    private static final String HIGHWAY_BLOCK_ID = "metropolis:highway_sign_block";
    private static final String ROAD_ITEM_ID = "metropolis:road_sign";
    private static final String STOP_ITEM_ID = "metropolis:stop_sign";
    private static final String HIGHWAY_ITEM_ID = "metropolis:highway_sign";

    private static final float DEFAULT_STREET_TEXT_SCALE = 1.75f;
    private static final float HIGHWAY_TEXT_MAX_SCALE = 0.60f;
    private static final float STOP_TEXT_SCALE = 0.90f;
    private static final int STOP_TEXT_LINE_WIDTH = 4096;
    // Shared with the rendered highway and STOP item-model face geometry.
    private static final double TEXT_FACE_CLEARANCE_BLOCKS = SignFaceGeometry.TEXT_CLEARANCE_BLOCKS;
    // The supplied street-name sign has two opposing 42 x 8.25-unit faces.
    private static final double STREET_FACE_WIDTH_MODEL_UNITS = 42.0d;
    private static final double STREET_FACE_HEIGHT_MODEL_UNITS = 8.25d;
    // TextDisplay's default font uses 32 pixels per block; the model uses 16 units per block.
    private static final double FONT_PIXELS_PER_BLOCK = 40.0d;
    private static final double MODEL_UNITS_PER_BLOCK = 16.0d;
    private static final double DEFAULT_FONT_LINE_HEIGHT_PIXELS = 9.0d;
    private static final int STREET_TEXT_MAX_LINES = 1;
    private static final double STREET_TEXT_WIDTH_UTILIZATION = 0.85d;
    // Keep wrapping far beyond the maximum supported 96-character route label.
    private static final int STREET_TEXT_NO_WRAP_LINE_WIDTH = 4096;
    // Prefer compact standard suffixes before reducing the actual font size.
    private static final String[][] STREET_SUFFIX_ABBREVIATIONS = {
        {"boulevard", "Blvd"}, {"street", "St"}, {"road", "Rd"},
        {"avenue", "Ave"}, {"highway", "Hwy"}, {"drive", "Dr"},
        {"lane", "Ln"}, {"court", "Ct"}, {"parkway", "Pkwy"},
        {"place", "Pl"}, {"terrace", "Ter"}, {"circle", "Cir"}
    };
    // The municipal reference uses the shared 0.025-block clearance beyond its 0.5-model-unit face plane.
    private static final double LABEL_FACE_OFFSET = (0.5d / MODEL_UNITS_PER_BLOCK) + TEXT_FACE_CLEARANCE_BLOCKS;
    private static final Color TRANSPARENT_TEXT_BACKGROUND = Color.fromARGB(0, 0, 0, 0);

    private final MetropolisPlugin plugin;
    private final NamespacedKey itemOwnerKey;
    private final NamespacedKey itemFrontTextKey;
    private final NamespacedKey itemBackTextKey;
    private final NamespacedKey labelOwnerKey;
    private final NamespacedKey labelAssemblyKey;
    private final NamespacedKey labelBlockXKey;
    private final NamespacedKey labelBlockYKey;
    private final NamespacedKey labelBlockZKey;
    private final NamespacedKey labelFrontTextKey;
    private final NamespacedKey labelBackTextKey;
    private final NamespacedKey labelScaleKey;
    private final NamespacedKey labelLineWidthKey;

    // RoadParcel population may run on worker threads; the exact-intersection handoff is concurrent.
   private final Map<String, PendingChunk> pendingChunks = new ConcurrentHashMap<>();
   private final Map<String, PendingCutoutStopSign> pendingCutoutStopSigns = new ConcurrentHashMap<>();
   private final Map<String, PendingLegacyStopRepair> pendingLegacyStopRepairs = new ConcurrentHashMap<>();
   // Exact generated highway-board requests survive missing CraftEngine readiness
   // and are retried on reload or when their owning chunk is loaded.
   private final Map<String, PendingHighwaySign> pendingHighwaySigns = new ConcurrentHashMap<>();
    private final Set<String> warnedPlacementConditions = ConcurrentHashMap.newKeySet();
    private boolean ready;
    private boolean reloadEventSeen;
    private String readinessDiagnostic = "CraftEngine reload has not completed yet";

    public MunicipalSignPlacer(MetropolisPlugin plugin) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.itemOwnerKey = new NamespacedKey(plugin, "municipal_sign_item_owner");
        this.itemFrontTextKey = new NamespacedKey(plugin, "municipal_sign_item_front_text");
        this.itemBackTextKey = new NamespacedKey(plugin, "municipal_sign_item_back_text");
        this.labelOwnerKey = new NamespacedKey(plugin, "municipal_sign_label_owner");
        this.labelAssemblyKey = new NamespacedKey(plugin, "municipal_sign_label_assembly");
        this.labelBlockXKey = new NamespacedKey(plugin, "municipal_sign_label_block_x");
        this.labelBlockYKey = new NamespacedKey(plugin, "municipal_sign_label_block_y");
        this.labelBlockZKey = new NamespacedKey(plugin, "municipal_sign_label_block_z");
        this.labelFrontTextKey = new NamespacedKey(plugin, "municipal_sign_label_front_text");
        this.labelBackTextKey = new NamespacedKey(plugin, "municipal_sign_label_back_text");
        this.labelScaleKey = new NamespacedKey(plugin, "municipal_sign_label_scale");
        this.labelLineWidthKey = new NamespacedKey(plugin, "municipal_sign_label_line_width");
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        refreshCraftEngineDefinitions(false);
        plugin.getLogger().info("[MUNICIPAL-SIGNS] opposing street-name faces and right-side STOP posts are topology-driven.");
    }

    public boolean isReady() {
        return this.ready;
    }

    private void refreshCraftEngineDefinitions(boolean report) {
        List<String> missing = new ArrayList<>();
        String lookupFailure = null;
        try {
            if (CraftEngineBlocks.byId(Key.of(ROAD_BLOCK_ID)) == null) missing.add(ROAD_BLOCK_ID + " (block)");
            if (CraftEngineBlocks.byId(Key.of(STOP_BLOCK_ID)) == null) missing.add(STOP_BLOCK_ID + " (block)");
            if (CraftEngineBlocks.byId(Key.of(HIGHWAY_BLOCK_ID)) == null) missing.add(HIGHWAY_BLOCK_ID + " (block)");
            if (CraftEngineItems.byId(ROAD_ITEM_ID) == null) missing.add(ROAD_ITEM_ID + " (item)");
            if (CraftEngineItems.byId(STOP_ITEM_ID) == null) missing.add(STOP_ITEM_ID + " (item)");
            if (CraftEngineItems.byId(HIGHWAY_ITEM_ID) == null) missing.add(HIGHWAY_ITEM_ID + " (item)");
        } catch (RuntimeException unavailableDuringReload) {
            lookupFailure = unavailableDuringReload.getClass().getSimpleName() + ": "
                    + String.valueOf(unavailableDuringReload.getMessage());
        }
        boolean loaded = missing.isEmpty() && lookupFailure == null;
        boolean wasReady = this.ready;
        this.ready = loaded;
        if (loaded) {
            this.readinessDiagnostic = "street-name, STOP-sign and highway-sign CraftEngine block/item registry IDs are present";
        } else if (lookupFailure != null) {
            this.readinessDiagnostic = "registry lookup threw " + lookupFailure
                    + (missing.isEmpty() ? "" : "; also missing " + String.join(", ", missing));
        } else {
            this.readinessDiagnostic = "missing registry IDs: " + String.join(", ", missing);
        }
        if (report && loaded && !wasReady) {
            this.plugin.getLogger().info("[MUNICIPAL-SIGNS] CraftEngine street-name and STOP-sign definitions are ready.");
        } else if (report && !loaded) {
            this.plugin.getLogger().severe("[MUNICIPAL-SIGNS] CraftEngine reload completed but Metropolis sign definitions are unavailable: "
                    + this.readinessDiagnostic
                    + ". Check plugins/CraftEngine/resources/metropolis_signs/ and the CraftEngine reload log.");
        }
        if (report && loaded) reconcileAllPendingPlacementWork();
    }

    public String readinessDiagnostic() {
        return this.readinessDiagnostic + (this.reloadEventSeen
                ? " (CraftEngineReloadEvent observed)"
                : " (no CraftEngineReloadEvent observed; reload may not have completed)");
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onCraftEngineReload(CraftEngineReloadEvent event) {
        this.reloadEventSeen = true;
        refreshCraftEngineDefinitions(true);
    }

    /**
     * Normalizes existing Metropolis-owned labels and wakes only exact retained
     * placement requests whose target chunks have loaded. It never searches for
     * placement candidates or invents requests for previously generated chunks.
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onChunkLoadNormalizeSignText(ChunkLoadEvent event) {
        if (!this.plugin.isEnabled()) return;
        for (Entity entity : event.getChunk().getEntities()) {
            if (!(entity instanceof TextDisplay display)) continue;
            String owner = display.getPersistentDataContainer().get(
                    this.labelOwnerKey, PersistentDataType.STRING);
            if (LABEL_OWNER_VALUE.equals(owner)) {
                applyTextDisplayAppearance(display);
                if ("STOP".equals(display.getPersistentDataContainer().get(
                        this.labelFrontTextKey, PersistentDataType.STRING))) {
                    // TextDisplay wraps before its scale transform; force legacy STOP labels to one line.
                    display.setLineWidth(STOP_TEXT_LINE_WIDTH);
                }
                queueLegacyStopRepair(display);
            }
        }
        // Wake exact jobs whose chunks have become available. The shared placement
        // scheduler, not this listener, owns all deferred work and retries.
        wakePendingPlacementWorkForChunk(event.getChunk());
    }

    private void queueLegacyStopRepair(TextDisplay display) {
        PersistentDataContainer data = display.getPersistentDataContainer();
        String front = data.get(this.labelFrontTextKey, PersistentDataType.STRING);
        if (!"STOP".equals(front)) return;
        Integer x = data.get(this.labelBlockXKey, PersistentDataType.INTEGER);
        Integer y = data.get(this.labelBlockYKey, PersistentDataType.INTEGER);
        Integer z = data.get(this.labelBlockZKey, PersistentDataType.INTEGER);
        String assembly = data.get(this.labelAssemblyKey, PersistentDataType.STRING);
        if (x == null || y == null || z == null || assembly == null || assembly.isBlank()) return;
        int surfaceY = StreetParcel.ROAD_SURFACE_Y;
        if (y != surfaceY + 1 && y != surfaceY + 2 && y != surfaceY + 3) return;
        boolean cutoutStop = assembly.contains(":auto-cutout-stop:");
        int trafficDirection = trafficDirectionFromStopFaceYaw(display.getLocation().getYaw());
        Integer storedLineWidth = data.get(this.labelLineWidthKey, PersistentDataType.INTEGER);
        if (cutoutStop && storedLineWidth != null && storedLineWidth >= STOP_TEXT_LINE_WIDTH
                && trafficDirection != -1) {
            trafficDirection = PieceOpenness.opposite(trafficDirection);
        }
        if (trafficDirection == -1) {
            warnPlacementOnce("legacy-stop-yaw:" + x + ":" + y + ":" + z,
                    "Could not infer road-facing direction for a saved STOP label at "
                    + display.getWorld().getName() + " " + x + "," + y + "," + z
                    + "; leaving the existing sign untouched.");
            return;
        }
        World world = display.getWorld();
        String key = world.getUID() + ":legacy-stop-repair:" + x + ":" + y + ":" + z;
        PendingLegacyStopRepair request =
                new PendingLegacyStopRepair(world, x, y, z, trafficDirection, assembly, cutoutStop);
        if (this.pendingLegacyStopRepairs.putIfAbsent(key, request) == null) {
            enqueuePendingPlacementWork(PendingPlacementKind.LEGACY_STOP_REPAIR, key, world);
        }
    }

    private static int trafficDirectionFromStopFaceYaw(float yaw) {
        float normalized = wrapDegrees(yaw);
        if (Math.abs(normalized) < 1.0f) return PieceOpenness.N;
        if (Math.abs(normalized - 90.0f) < 1.0f) return PieceOpenness.E;
        if (Math.abs(Math.abs(normalized) - 180.0f) < 1.0f) return PieceOpenness.S;
        if (Math.abs(normalized + 90.0f) < 1.0f) return PieceOpenness.W;
        return -1;
    }

    /**
     * Called at the tail of the owning RoadParcel's postPopulate lifecycle,
     * after the intersection's last block-changing operations are complete.
     * The exact piece that successfully pasted is retained until the chunk is
     * available on the server thread; no later world/chunk cleanup pass creates it.
     */
    public int populateIntersection(Chunk chunk, RoadShapes shapes, RoadType resolvedPiece) {
        if (chunk == null || resolvedPiece == null || !this.plugin.isEnabled()) return 0;

        // This is called by the owning RoadParcel after its final block-changing
        // post-population work. Retain that exact decision until the chunk is
        // actually loaded and CraftEngine's definitions are ready.
        World world = chunk.getWorld();
        int chunkX = chunk.getX();
        int chunkZ = chunk.getZ();
        String key = pendingChunkKey(world, chunkX, chunkZ);
        this.pendingChunks.put(key, new PendingChunk(world, chunkX, chunkZ, shapes, resolvedPiece));
        enqueuePendingPlacementWork(PendingPlacementKind.INTERSECTION, key, chunk.getWorld());
        return 0;
    }

    /**
     * Remove only the ordinary municipal posts created by older highway X/T
     * population paths. Their exact generated assembly ID and owned TextDisplay
     * coordinates are required before any block is removed; hand-placed signs
     * and unrelated roadside blocks are left alone.
     */
    public int cleanupLegacyHighwayIntersectionPosts(Chunk chunk, RoadShapes shapes,
                                                       RoadType resolvedPiece) {
        if (chunk == null || resolvedPiece == null || !this.plugin.isEnabled()) return 0;
        if (!Bukkit.isPrimaryThread() || !this.ready) {
            String key = pendingChunkKey(chunk.getWorld(), chunk.getX(), chunk.getZ());
            this.pendingChunks.put(key,
                    new PendingChunk(chunk.getWorld(), chunk.getX(), chunk.getZ(), shapes, resolvedPiece));
            enqueuePendingPlacementWork(PendingPlacementKind.INTERSECTION, key, chunk.getWorld());
            return 0;
        }

        List<Integer> corners;
        String name = resolvedPiece.name();
        if (name.startsWith("HIGHWAY_T_")) {
            int corner = switch (name.charAt(name.length() - 1)) {
                case 'N' -> 0;
                case 'E' -> 1;
                case 'S' -> 2;
                case 'W' -> 3;
                default -> -1;
            };
            corners = corner < 0 ? List.of() : List.of(corner);
        } else if (name.equals("HIGHWAY_C_NE") && shapes != null
                && shapes.isHighwayCrossingSignAnchor(chunk.getX(), chunk.getZ())) {
            corners = List.of(1, 3);
        } else {
            return 0;
        }

        int removed = 0;
        for (int corner : corners) {
            removed += cleanupLegacyHighwayMunicipalPost(chunk, corner);
        }
        if (removed > 0) {
            this.plugin.getLogger().info("[MUNICIPAL-SIGNS] removed " + removed
                    + " obsolete highway-intersection municipal board(s) in chunk "
                    + chunk.getX() + "," + chunk.getZ() + ".");
        }
        return removed;
    }

    private int cleanupLegacyHighwayMunicipalPost(Chunk chunk, int corner) {
        int chunkX = chunk.getX();
        int chunkZ = chunk.getZ();
        int localX = CORNER_X[corner];
        int localZ = CORNER_Z[corner];
        int worldX = (chunkX << 4) + localX;
        int worldZ = (chunkZ << 4) + localZ;
        int baseY = StreetParcel.ROAD_SURFACE_Y + 2;
        String baseAssembly = autoAssemblyId(chunk.getWorld(), chunkX, chunkZ,
                corner, localX, localZ, -1);
        String boardPrefix = baseAssembly + ":board:";

        boolean ownedLegacyLabels = false;
        for (Entity entity : chunk.getEntities()) {
            if (!(entity instanceof TextDisplay display)) continue;
            PersistentDataContainer data = display.getPersistentDataContainer();
            if (!LABEL_OWNER_VALUE.equals(data.get(this.labelOwnerKey, PersistentDataType.STRING))) continue;
            String assembly = data.get(this.labelAssemblyKey, PersistentDataType.STRING);
            Integer labelX = data.get(this.labelBlockXKey, PersistentDataType.INTEGER);
            Integer labelY = data.get(this.labelBlockYKey, PersistentDataType.INTEGER);
            Integer labelZ = data.get(this.labelBlockZKey, PersistentDataType.INTEGER);
            if (assembly != null && assembly.startsWith(boardPrefix)
                    && Integer.valueOf(worldX).equals(labelX)
                    && Integer.valueOf(worldZ).equals(labelZ)
                    && labelY != null && labelY >= baseY + 2 && labelY <= baseY + 3) {
                ownedLegacyLabels = true;
                display.remove();
            }
        }
        if (!ownedLegacyLabels) return 0;

        int removedBoards = 0;
        for (int boardY = baseY + 2; boardY <= baseY + 3; boardY++) {
            Block board = chunk.getWorld().getBlockAt(worldX, boardY, worldZ);
            if (isSignBlockOfKind(board, SignKind.ROAD)) {
                removeLabelsForBlock(board, assemblyId(board));
                board.setType(Material.AIR, false);
                removedBoards++;
            }
        }
        if (removedBoards == 0) return 0;

        for (int y = baseY; y <= baseY + 1; y++) {
            Block post = chunk.getWorld().getBlockAt(worldX, y, worldZ);
            if (post.getType() == Material.IRON_BARS) post.setType(Material.AIR, false);
        }
        Block footing = chunk.getWorld().getBlockAt(worldX, baseY - 1, worldZ);
        if (footing.getType() == Material.SMOOTH_STONE_SLAB
                && footing.getBlockData() instanceof Slab slab
                && slab.getType() == Slab.Type.DOUBLE) {
            footing.setType(Material.AIR, false);
        }
        return removedBoards;
    }

    private static String pendingChunkKey(World world, int chunkX, int chunkZ) {
        return world.getUID() + ":" + chunkX + ":" + chunkZ;
    }

    private static String pendingCutoutStopKey(World world, int worldX, int worldZ) {
        return world.getUID() + ":cutout-stop:" + worldX + ":" + worldZ;
    }

    /**
     * Register a STOP sign at the computed left edge of an authored schematic
     * cutout. Road completion is supplied from the retained RoadParcel object;
     * no second world-sized completion index is maintained by the sign placer.
     */
    public int populateCutoutStopSign(World world, int worldX, int worldZ,
                                      int trafficDirection, String assembly,
                                      int roadChunkX, int roadChunkZ,
                                      boolean roadChunkFinished) {
        if (world == null || !this.plugin.isEnabled() || assembly == null || assembly.isBlank()
                || !(trafficDirection == PieceOpenness.N || trafficDirection == PieceOpenness.E
                     || trafficDirection == PieceOpenness.S || trafficDirection == PieceOpenness.W)) return 0;

        String key = pendingCutoutStopKey(world, worldX, worldZ);
        PendingCutoutStopSign request = new PendingCutoutStopSign(
                world, worldX, worldZ, trafficDirection, assembly,
                roadChunkX, roadChunkZ, roadChunkFinished);
        PendingCutoutStopSign previous = this.pendingCutoutStopSigns.putIfAbsent(key, request);
        PendingCutoutStopSign effective = request;
        if (previous != null) {
            if (previous.trafficDirection() != trafficDirection) {
                SignAsciiTrace.record(this.plugin, world, Math.floorDiv(worldX, 16), Math.floorDiv(worldZ, 16),
                        "STOP_CUTOUT_REJECTED", "reason=anchor-direction-conflict"
                                + " newTraffic=" + trafficDirectionName(trafficDirection)
                                + " retainedTraffic=" + trafficDirectionName(previous.trafficDirection())
                                + " block=(" + worldX + "," + (StreetParcel.ROAD_SURFACE_Y + 3) + "," + worldZ + ")");
                warnPlacementOnce("cutout-stop-anchor-conflict:" + key,
                        "Two schematic cutouts requested different STOP-facing directions at "
                        + world.getName() + " " + worldX + "," + worldZ
                        + "; retaining the first anchor request.");
                return 0;
            }
            if (roadChunkFinished && !previous.roadChunkFinished()) {
                PendingCutoutStopSign upgraded = new PendingCutoutStopSign(world, worldX, worldZ,
                        trafficDirection, previous.assembly(), roadChunkX, roadChunkZ, true);
                this.pendingCutoutStopSigns.replace(key, previous, upgraded);
                effective = this.pendingCutoutStopSigns.getOrDefault(key, upgraded);
            } else {
                effective = previous;
            }
        }
        SignAsciiTrace.record(this.plugin, world, Math.floorDiv(worldX, 16), Math.floorDiv(worldZ, 16),
                "STOP_CUTOUT_QUEUED", "block=(" + worldX + "," + (StreetParcel.ROAD_SURFACE_Y + 3)
                        + "," + worldZ + ") traffic=" + trafficDirectionName(trafficDirection)
                        + " roadChunk=(" + effective.roadChunkX() + "," + effective.roadChunkZ() + ")"
                        + " roadFinished=" + effective.roadChunkFinished()
                        + " assembly=" + effective.assembly()
                        + " reusedExisting=" + (previous != null));
        enqueuePendingPlacementWork(PendingPlacementKind.CUTOUT_STOP, key, effective.world());
        return 0;
    }

    /** The exact adjacent RoadParcel completion flips matching STOP jobs to ACTIVE. */
    public int roadChunkFinished(Chunk chunk) {
        if (chunk == null) return 0;
        int woken = 0;
        for (Map.Entry<String, PendingCutoutStopSign> entry : this.pendingCutoutStopSigns.entrySet()) {
            String key = entry.getKey();
            PendingCutoutStopSign request = entry.getValue();
            if (!request.world().getUID().equals(chunk.getWorld().getUID())
                    || request.roadChunkX() != chunk.getX()
                    || request.roadChunkZ() != chunk.getZ()) continue;
            if (!request.roadChunkFinished()) {
                PendingCutoutStopSign completed = new PendingCutoutStopSign(
                        request.world(), request.worldX(), request.worldZ(),
                        request.trafficDirection(), request.assembly(),
                        request.roadChunkX(), request.roadChunkZ(), true);
                this.pendingCutoutStopSigns.replace(key, request, completed);
            }
            ensurePendingPlacementWork(PendingPlacementKind.CUTOUT_STOP, key, request.world());
            SignAsciiTrace.record(this.plugin, request.world(),
                    Math.floorDiv(request.worldX(), 16), Math.floorDiv(request.worldZ(), 16),
                    "STOP_CUTOUT_DEPENDENCY_READY", "block=(" + request.worldX() + ","
                            + (StreetParcel.ROAD_SURFACE_Y + 3) + "," + request.worldZ() + ")"
                            + " traffic=" + trafficDirectionName(request.trafficDirection())
                            + " roadChunk=(" + chunk.getX() + "," + chunk.getZ() + ")");
            woken++;
        }
        return woken;
    }

    /**
     * Retains an exact generated highway sign request until CraftEngine and
     * both affected chunks are ready. Placement is drained only by the shared
     * ACTIVE/WAITING scheduler.
     */
    public int placeGeneratedHighwaySign(Block mount, int faceDirection, String routeText) {
        return placeGeneratedHighwaySign(mount, faceDirection, routeText, "FULL");
    }

    public int placeGeneratedHighwaySign(Block mount, int faceDirection,
                                         String routeText, String requestedSignStyle) {
        return placeGeneratedHighwaySign(mount, faceDirection, routeText,
                requestedSignStyle, false);
    }

    /** Support blocks are painted by the shared queue only after this mount's owner chunk is complete. */
    public int placeGeneratedHighwaySign(Block mount, int faceDirection,
                                         String routeText, String requestedSignStyle,
                                         boolean intersectionFacingPlacement) {
        if (mount == null || mount.getWorld() == null || !this.plugin.isEnabled()) return 0;
        if (faceDirection < HighwaySignpostLayout.NORTH || faceDirection > HighwaySignpostLayout.WEST) return 0;
        String signStyle = switch (requestedSignStyle == null ? "FULL" : requestedSignStyle) {
            case "FULL", "HALF-LEFT", "HALF-RIGHT" -> requestedSignStyle;
            default -> "FULL";
        };
        int dx = faceDirection == HighwaySignpostLayout.EAST ? 1
                : faceDirection == HighwaySignpostLayout.WEST ? -1 : 0;
        int dz = faceDirection == HighwaySignpostLayout.SOUTH ? 1
                : faceDirection == HighwaySignpostLayout.NORTH ? -1 : 0;
        int targetX = mount.getX() + dx;
        int targetZ = mount.getZ() + dz;
        String safeText = boundedText(routeText, SignKind.HIGHWAY.defaultText);
        SignAsciiTrace.record(this.plugin, mount.getWorld(),
                Math.floorDiv(targetX, 16), Math.floorDiv(targetZ, 16),
                "HIGHWAY_QUEUED", "signType=HIGHWAY signStyle=" + signStyle
                        + " mount=(" + mount.getX() + "," + mount.getY() + "," + mount.getZ() + ")"
                        + " board=(" + targetX + "," + mount.getY() + "," + targetZ + ")"
                        + " facing=" + highwayDirectionName(faceDirection)
                        + " modelFacing=" + highwayDirectionName(faceDirection)
                        + " text=" + safeText);
        String key = highwaySignKey(mount.getWorld(), mount.getX(), mount.getY(), mount.getZ());
        this.pendingHighwaySigns.put(key, new PendingHighwaySign(mount.getWorld(),
                mount.getX(), mount.getY(), mount.getZ(), faceDirection, safeText, signStyle,
                intersectionFacingPlacement));
        enqueuePendingPlacementWork(PendingPlacementKind.HIGHWAY_SIGN, key, mount.getWorld());
        return 1;
    }

    private static String highwaySignKey(World world, int x, int y, int z) {
        return world.getUID() + ":generated-highway:" + x + ":" + y + ":" + z;
    }

    private int processPendingHighwaySign(String key) {
        if (!Bukkit.isPrimaryThread() || !this.plugin.isEnabled() || !this.ready) return 0;
        PendingHighwaySign request = this.pendingHighwaySigns.get(key);
        if (request == null) return 0;
        int dx = request.faceDirection() == HighwaySignpostLayout.EAST ? 1
                : request.faceDirection() == HighwaySignpostLayout.WEST ? -1 : 0;
        int dz = request.faceDirection() == HighwaySignpostLayout.SOUTH ? 1
                : request.faceDirection() == HighwaySignpostLayout.NORTH ? -1 : 0;
        int mountChunkX = Math.floorDiv(request.worldX(), 16);
        int mountChunkZ = Math.floorDiv(request.worldZ(), 16);
        int boardX = request.worldX() + dx;
        int boardZ = request.worldZ() + dz;
        int boardChunkX = Math.floorDiv(boardX, 16);
        int boardChunkZ = Math.floorDiv(boardZ, 16);
        boolean mountChunkLoaded = request.world().isChunkLoaded(mountChunkX, mountChunkZ);
        boolean boardChunkLoaded = request.world().isChunkLoaded(boardChunkX, boardChunkZ);
        boolean mountPopulationComplete = mountChunkLoaded
                && ch.k42.metropolis.grid.urbanGrid.provider.ChunkPopulationFlags.isComplete(
                        request.world(), mountChunkX, mountChunkZ,
                        ch.k42.metropolis.grid.urbanGrid.provider.ChunkPopulationFlags.key(this.plugin));
        if (!mountChunkLoaded || !boardChunkLoaded || !mountPopulationComplete) {
            SignAsciiTrace.record(this.plugin, request.world(), boardChunkX, boardChunkZ,
                    mountPopulationComplete ? "HIGHWAY_WAITING_CHUNKS" : "HIGHWAY_WAITING_OWNER_POPULATION",
                    "signType=HIGHWAY signStyle=" + request.signStyle()
                            + " mountChunk=(" + mountChunkX + "," + mountChunkZ + ")"
                            + " boardChunk=(" + boardChunkX + "," + boardChunkZ + ")"
                            + " mountLoaded=" + mountChunkLoaded + " boardLoaded=" + boardChunkLoaded
                            + " ownerPopulationComplete=" + mountPopulationComplete
                            + " facing=" + highwayDirectionName(request.faceDirection())
                            + " mount=(" + request.worldX() + "," + request.worldY() + "," + request.worldZ() + ")"
                            + " board=(" + boardX + "," + request.worldY() + "," + boardZ + ")");
            return 0;
        }
        Block mount = request.world().getBlockAt(request.worldX(), request.worldY(), request.worldZ());
        Block board = request.world().getBlockAt(boardX, request.worldY(), boardZ);
        Location expectedTextFace = SignFaceGeometry.highwayTextFace(board.getLocation(), dx, dz);
        SignAsciiTrace.record(this.plugin, request.world(), boardChunkX, boardChunkZ,
                "HIGHWAY_ATTEMPT", "signType=HIGHWAY signStyle=" + request.signStyle()
                        + " mount=(" + request.worldX() + "," + request.worldY() + "," + request.worldZ()
                        + ") board=(" + boardX + "," + request.worldY() + "," + boardZ + ")"
                        + " facing=" + highwayDirectionName(request.faceDirection())
                        + " modelTextFace=(" + fmt(expectedTextFace.getX()) + ","
                        + fmt(expectedTextFace.getY()) + "," + fmt(expectedTextFace.getZ()) + ")"
                        + " route=" + request.text());
        boolean legacyAtMount = isSignBlockOfKind(mount, SignKind.HIGHWAY);
        boolean existing = isSignBlockOfKind(board, SignKind.HIGHWAY);
        // Keep the quartz support. Migrate an older block-at-mount assembly
        // only after the new target block and its front text have succeeded.
        if (!legacyAtMount && mount.getType() != Material.SMOOTH_QUARTZ) {
            SignAsciiTrace.record(this.plugin, request.world(), mountChunkX, mountChunkZ,
                    "HIGHWAY_SIGN_REJECTED", "signType=HIGHWAY signStyle=" + request.signStyle()
                            + " reason=missing-mount expected=SMOOTH_QUARTZ actual="
                            + mount.getType() + " at=(" + mount.getX() + "," + mount.getY() + "," + mount.getZ()
                            + ") face=" + highwayDirectionName(request.faceDirection()));
            warnPlacementOnce("generated-highway-mount:" + key,
                    "Generated highway sign quartz mount is missing at " + locationString(mount)
                    + " (found " + mount.getType() + "); retaining the request.");
            return 0;
        }
        if (!existing && !board.getType().isAir()) {
            SignAsciiTrace.record(this.plugin, request.world(), boardChunkX, boardChunkZ,
                    "HIGHWAY_SIGN_REJECTED", "signType=HIGHWAY signStyle=" + request.signStyle()
                            + " reason=target-occupied at=(" + boardX + "," + request.worldY() + ","
                            + boardZ + ") actual=" + board.getType()
                            + " face=" + highwayDirectionName(request.faceDirection()));
            warnPlacementOnce("generated-highway-target:" + key,
                    "Generated highway sign target is occupied at " + locationString(board)
                    + " (found " + board.getType()
                    + "); refusing to overwrite it and retaining the request.");
            return 0;
        }
        try {
            var definition = CraftEngineBlocks.byId(Key.of(HIGHWAY_BLOCK_ID));
            if (definition == null) throw new IllegalStateException("CraftEngine highway sign block is not loaded");
            ImmutableBlockState state = definition.defaultState();
            Property<Direction> facingProperty = state.getProperty("facing");
            if (facingProperty == null) {
                throw new IllegalStateException("CraftEngine highway sign block is missing its facing property");
            }
            Direction wantedFacing = highwayModelFacing(request.faceDirection());
            state = state.with(facingProperty, wantedFacing);
            // An existing custom block is not necessarily correct: an older
            // generation pass can leave its facing opposite to the newly
            // planned approach. Reapply the exact state instead of short-
            // circuiting merely because a highway sign block already exists.
            if (!isHighwaySignBlockFacing(board, wantedFacing)) {
                CraftEngineBlocks.place(board.getLocation(), state, false, false);
            }
            boolean placed = isSignBlockOfKind(board, SignKind.HIGHWAY)
                    && isHighwaySignBlockFacing(board, wantedFacing);
            if (!placed) {
                SignAsciiTrace.record(this.plugin, request.world(), boardChunkX, boardChunkZ,
                        "HIGHWAY_SIGN_REJECTED", "signType=HIGHWAY signStyle=" + request.signStyle()
                                + " reason=CraftEngine-place-refused block=(" + boardX + ","
                                + request.worldY() + "," + boardZ + ") wantedFacing="
                                + highwayDirectionName(request.faceDirection()));
                warnPlacementOnce("generated-highway-place:" + key,
                        "CraftEngine refused the correctly-facing offset highway sign at " + locationString(board)
                        + "; the exact request remains queued.");
                return 0;
            }
            String assembly = assemblyId(board);
            int labels = spawnHighwayLabelDisplays(board, request.faceDirection(),
                    request.text(), assembly);
            if (labels != 1) {
                SignAsciiTrace.record(this.plugin, request.world(), boardChunkX, boardChunkZ,
                        "HIGHWAY_TEXT_PENDING", "signType=HIGHWAY signStyle=" + request.signStyle()
                                + " block=(" + boardX + "," + request.worldY() + "," + boardZ
                                + ") face=" + highwayDirectionName(request.faceDirection())
                                + " expectedFace=(" + fmt(expectedTextFace.getX()) + ","
                                + fmt(expectedTextFace.getY()) + "," + fmt(expectedTextFace.getZ()) + ")");
                warnPlacementOnce("generated-highway-labels:" + key,
                        "The offset highway block is present but its single front text face is pending at "
                        + locationString(board) + ".");
                return 0;
            }
            if (legacyAtMount) {
                removeLabels(mount, assemblyId(mount));
                mount.setType(Material.SMOOTH_QUARTZ, false);
            }
            List<TextDisplay> placedLabels = ownedLabels(board.getChunk(), assembly);
            Location actualLabel = placedLabels.isEmpty() ? null : placedLabels.get(0).getLocation();
            SignAsciiTrace.record(this.plugin, request.world(), boardChunkX, boardChunkZ,
                    "HIGHWAY_PLACED", "signType=HIGHWAY signStyle=" + request.signStyle()
                            + " board=(" + boardX + "," + request.worldY() + "," + boardZ + ")"
                            + " facing=" + highwayDirectionName(request.faceDirection())
                            + " mount=(" + request.worldX() + "," + request.worldY() + "," + request.worldZ() + ")"
                            + " yaw=" + (actualLabel == null ? "missing" : fmt(actualLabel.getYaw()))
                            + " textEntity=(" + (actualLabel == null ? "missing" :
                                    fmt(actualLabel.getX()) + "," + fmt(actualLabel.getY()) + "," + fmt(actualLabel.getZ()))
                            + ") text=" + request.text());
            this.pendingHighwaySigns.remove(key, request);
            return 1;
        } catch (RuntimeException failure) {
            SignAsciiTrace.record(this.plugin, request.world(), boardChunkX, boardChunkZ,
                    "HIGHWAY_SIGN_REJECTED", "signType=HIGHWAY signStyle=" + request.signStyle()
                            + " reason=exception class=" + failure.getClass().getSimpleName()
                            + " message=" + String.valueOf(failure.getMessage())
                            + " facing=" + highwayDirectionName(request.faceDirection())
                            + " mount=(" + request.worldX() + "," + request.worldY() + "," + request.worldZ() + ")"
                            + " board=(" + boardX + "," + request.worldY() + "," + boardZ + ")");
            this.plugin.getLogger().warning("[MUNICIPAL-SIGNS] Generated highway sign failed at "
                    + locationString(board) + ": " + failure.getClass().getSimpleName() + ": "
                    + String.valueOf(failure.getMessage()) + "; retained for retry.");
            return 0;
        }
    }

    private static Direction highwayModelFacing(int faceDirection) {
        return switch (faceDirection) {
            case HighwaySignpostLayout.NORTH -> Direction.NORTH;
            case HighwaySignpostLayout.EAST -> Direction.EAST;
            case HighwaySignpostLayout.SOUTH -> Direction.SOUTH;
            case HighwaySignpostLayout.WEST -> Direction.WEST;
            default -> throw new IllegalArgumentException("highway signs require a cardinal face direction");
        };
    }

    private int spawnHighwayLabelDisplays(Block block, int faceDirection,
                                            String text, String assembly) {
        if (block == null || block.getWorld() == null) return 0;
        String normalized = boundedText(text, SignKind.HIGHWAY.defaultText);
        int dx = faceDirection == HighwaySignpostLayout.EAST ? 1
                : faceDirection == HighwaySignpostLayout.WEST ? -1 : 0;
        int dz = faceDirection == HighwaySignpostLayout.SOUTH ? 1
                : faceDirection == HighwaySignpostLayout.NORTH ? -1 : 0;
        float frontYaw = switch (faceDirection) {
            case HighwaySignpostLayout.NORTH -> 180.0f;
            case HighwaySignpostLayout.EAST -> -90.0f;
            case HighwaySignpostLayout.SOUTH -> 0.0f;
            case HighwaySignpostLayout.WEST -> 90.0f;
            default -> throw new IllegalArgumentException("invalid highway sign face");
        };
        float textScale = highwayTextScale(normalized);
        // Use the same derived model-face transform validated against the
        // Blockbench geometry and the four CraftEngine item-renderer variants.
        // The yellow plane is exactly on the sign block's outward boundary;
        // only the 0.025-block lettering clearance is added beyond it.
        Location face = SignFaceGeometry.highwayTextFace(block.getLocation(), dx, dz);
        Location expectedOrigin = face.clone().subtract(0.0d,
                DEFAULT_FONT_LINE_HEIGHT_PIXELS * (double) textScale
                        / (2.0d * FONT_PIXELS_PER_BLOCK), 0.0d);
        List<TextDisplay> owned = new ArrayList<>(1);
        for (Entity entity : block.getChunk().getEntities()) {
            if (!(entity instanceof TextDisplay display)) continue;
            if (belongsToBlock(display.getPersistentDataContainer(), block)) owned.add(display);
        }
        if (owned.size() == 1) {
            TextDisplay display = owned.get(0);
            PersistentDataContainer data = display.getPersistentDataContainer();
            Location actual = display.getLocation();
            Float storedScale = data.get(this.labelScaleKey, PersistentDataType.FLOAT);
            boolean positionMatches = actual.getWorld() == expectedOrigin.getWorld()
                    && Math.abs(actual.getX() - expectedOrigin.getX()) < 0.01d
                    && Math.abs(actual.getY() - expectedOrigin.getY()) < 0.01d
                    && Math.abs(actual.getZ() - expectedOrigin.getZ()) < 0.01d;
            boolean scaleMatches = storedScale != null
                    && Math.abs(storedScale - textScale) < 0.0001f;
            boolean exact = normalized.equals(data.get(this.labelFrontTextKey, PersistentDataType.STRING))
                    && hasTransparentShadowlessAppearance(display)
                    && positionMatches && scaleMatches
                    && Math.abs(wrapDegrees(actual.getYaw() - frontYaw)) < 1.0f;
            if (exact) {
                SignAsciiTrace.record(this.plugin, block.getWorld(),
                        block.getX() >> 4, block.getZ() >> 4,
                        "HIGHWAY_TEXT_VERIFIED", "block=(" + block.getX() + "," + block.getY() + ","
                                + block.getZ() + ") face=" + highwayDirectionName(faceDirection)
                                + " facePoint=(" + fmt(face.getX()) + "," + fmt(face.getY()) + ","
                                + fmt(face.getZ()) + ") entity=(" + fmt(actual.getX()) + ","
                                + fmt(actual.getY()) + "," + fmt(actual.getZ()) + ") yaw="
                                + fmt(actual.getYaw()) + " text=" + normalized);
                return 1;
            }
        }
        removeLabels(block, assembly);
        try {
            TextDisplay created = spawnLabel(face, frontYaw, normalized, assembly, block.getLocation(),
                    STOP_TEXT_LINE_WIDTH, textScale);
            Location actual = created.getLocation();
            SignAsciiTrace.record(this.plugin, block.getWorld(),
                    block.getX() >> 4, block.getZ() >> 4,
                    "HIGHWAY_TEXT_PLACED", "block=(" + block.getX() + "," + block.getY() + ","
                            + block.getZ() + ") face=" + highwayDirectionName(faceDirection)
                            + " modelFacePoint=(" + fmt(face.getX()) + "," + fmt(face.getY()) + ","
                            + fmt(face.getZ()) + ") entity=(" + fmt(actual.getX()) + ","
                            + fmt(actual.getY()) + "," + fmt(actual.getZ()) + ") yaw="
                            + fmt(actual.getYaw()) + " text=" + normalized);
            return 1;
        } catch (RuntimeException failure) {
            removeLabels(block, assembly);
            this.plugin.getLogger().warning("[MUNICIPAL-SIGNS] Could not create the front highway text face at "
                    + locationString(block) + ": " + failure.getClass().getSimpleName() + ": "
                    + String.valueOf(failure.getMessage()));
            return 0;
        }
    }

    /** Fit one unwrapped route label to the actual 40-unit yellow panel face. */
    private float highwayTextScale(String text) {
        double faceWidthBlocks = 40.0d / MODEL_UNITS_PER_BLOCK;
        double availableFontPixels = faceWidthBlocks * FONT_PIXELS_PER_BLOCK * 0.88d;
        int estimatedWidth = Math.max(1, estimatedBoldFontWidth(text));
        double fit = availableFontPixels / estimatedWidth;
        return (float) Math.min(HIGHWAY_TEXT_MAX_SCALE, fit);
    }

    private static int highwayDirectionFromProperties(String properties) {
        String value = properties == null ? "" : properties.toLowerCase(Locale.ROOT);
        if (value.contains("facing=north")) return HighwaySignpostLayout.NORTH;
        if (value.contains("facing=east")) return HighwaySignpostLayout.EAST;
        if (value.contains("facing=south")) return HighwaySignpostLayout.SOUTH;
        if (value.contains("facing=west")) return HighwaySignpostLayout.WEST;
        return HighwaySignpostLayout.NORTH;
    }

    private enum PendingPlacementKind {
        INTERSECTION, CUTOUT_STOP, LEGACY_STOP_REPAIR, HIGHWAY_SIGN
    }

    private static String placementQueueKey(PendingPlacementKind kind, String payloadKey) {
        return "municipal-sign:" + kind.name() + ":" + payloadKey;
    }

    /** Payload maps are indexes only; PlacementWorkQueue owns scheduling and retry state. */
    private void enqueuePendingPlacementWork(PendingPlacementKind kind, String key, World world) {
        // Enqueue can be called again by overlapping generation events. It is
        // registration, not a readiness signal: never reset a retry deadline.
        ensurePendingPlacementWork(kind, key, world);
    }

    /** Derive current prerequisites from the retained request before reconciling its handle. */
    private void ensurePendingPlacementWork(PendingPlacementKind kind, String key, World world) {
        if (world == null || !this.plugin.isEnabled()) return;
        Set<Long> required = new java.util.HashSet<>();
        Set<Long> ready = new java.util.HashSet<>();

        switch (kind) {
            case INTERSECTION -> {
                PendingChunk request = this.pendingChunks.get(key);
                if (request == null) return;
                long dependency = PlacementWorkQueue.chunkKey(request.chunkX(), request.chunkZ());
                required.add(dependency);
                if (world.isChunkLoaded(request.chunkX(), request.chunkZ())) ready.add(dependency);
            }
            case CUTOUT_STOP -> {
                PendingCutoutStopSign request = this.pendingCutoutStopSigns.get(key);
                if (request == null) return;
                int anchorX = Math.floorDiv(request.worldX(), 16);
                int anchorZ = Math.floorDiv(request.worldZ(), 16);
                long roadKey = PlacementWorkQueue.chunkKey(request.roadChunkX(), request.roadChunkZ());
                long anchorKey = PlacementWorkQueue.chunkKey(anchorX, anchorZ);
                required.add(roadKey);
                required.add(anchorKey);
                boolean roadCanDrain = request.roadChunkFinished()
                        && cutoutChunkCanBeDrained(world, request.roadChunkX(), request.roadChunkZ());
                boolean anchorCanDrain = cutoutChunkCanBeDrained(world, anchorX, anchorZ);
                // When the board anchor shares the road chunk, both conditions
                // describe one dependency: road completion still gates it.
                if (roadKey.equals(anchorKey)) {
                    if (request.roadChunkFinished() && anchorCanDrain) ready.add(roadKey);
                } else {
                    if (roadCanDrain) ready.add(roadKey);
                    if (anchorCanDrain) ready.add(anchorKey);
                }
            }
            case LEGACY_STOP_REPAIR -> {
                PendingLegacyStopRepair request = this.pendingLegacyStopRepairs.get(key);
                if (request == null) return;
                int chunkX = Math.floorDiv(request.worldX(), 16);
                int chunkZ = Math.floorDiv(request.worldZ(), 16);
                long dependency = PlacementWorkQueue.chunkKey(chunkX, chunkZ);
                required.add(dependency);
                if (world.isChunkLoaded(chunkX, chunkZ)) ready.add(dependency);
            }
            case HIGHWAY_SIGN -> {
                PendingHighwaySign request = this.pendingHighwaySigns.get(key);
                if (request == null) return;
                int dx = request.faceDirection() == HighwaySignpostLayout.EAST ? 1
                        : request.faceDirection() == HighwaySignpostLayout.WEST ? -1 : 0;
                int dz = request.faceDirection() == HighwaySignpostLayout.SOUTH ? 1
                        : request.faceDirection() == HighwaySignpostLayout.NORTH ? -1 : 0;
                int mountX = Math.floorDiv(request.worldX(), 16);
                int mountZ = Math.floorDiv(request.worldZ(), 16);
                int boardX = Math.floorDiv(request.worldX() + dx, 16);
                int boardZ = Math.floorDiv(request.worldZ() + dz, 16);
                long mountKey = PlacementWorkQueue.chunkKey(mountX, mountZ);
                long boardKey = PlacementWorkQueue.chunkKey(boardX, boardZ);
                required.add(mountKey);
                required.add(boardKey);
                boolean ownerComplete = world.isChunkLoaded(mountX, mountZ)
                        && ch.k42.metropolis.grid.urbanGrid.provider.ChunkPopulationFlags.isComplete(
                                world, mountX, mountZ,
                                ch.k42.metropolis.grid.urbanGrid.provider.ChunkPopulationFlags.key(this.plugin));
                if (ownerComplete) ready.add(mountKey);
                if (boardKey != mountKey && world.isChunkLoaded(boardX, boardZ)) ready.add(boardKey);
            }
        }

        try {
            PlacementWorkQueue.ensure(this.plugin, world, placementQueueKey(kind, key),
                    new MunicipalSignWork(kind, key), required, ready, null);
        } catch (RuntimeException rejectedSubmission) {
            warnPlacementOnce("placement-ensure:" + placementQueueKey(kind, key),
                    "Shared placement queue recovery failed for " + kind + " " + key
                    + "; its exact payload remains retained for the next recovery pass. "
                    + rejectedSubmission.getClass().getSimpleName() + ": "
                    + String.valueOf(rejectedSubmission.getMessage()));
        }
    }

    private void reconcileAllPendingPlacementWork() {
        // A CraftEngine-ready event rechecks current prerequisites. It does
        // not erase bounded retry delays; those expire through the queue ticker.
        resumePendingPlacementWork();
    }

    /**
     * Watchdog recovery is deliberately non-disruptive: it recreates missing
     * handles and reconciles only chunk dependencies that are now satisfied.
     * Existing retry deadlines and explicit WAITING-for-signal states survive.
     */
    /**
     * An already-generated but unloaded chunk can activate its job so the
     * queue drain can reload it. A loaded chunk is ready only after the
     * durable whole-population marker is complete.
     */
    private boolean cutoutChunkCanBeDrained(World world, int chunkX, int chunkZ) {
        if (world == null) return false;
        boolean loaded = world.isChunkLoaded(chunkX, chunkZ);
        boolean generated = world.isChunkGenerated(chunkX, chunkZ);
        boolean complete = loaded && ChunkPopulationFlags.isComplete(
                world, chunkX, chunkZ, ChunkPopulationFlags.key(this.plugin));
        return CutoutStopChunkReadiness.mayActivateDependency(loaded, generated, complete);
    }

    /**
     * Load only an already-generated chunk, then check its durable population
     * marker. New or still-active chunks remain WAITING until finish() signals
     * this exact dependency through the shared placement queue.
     */
    private boolean ensureCutoutChunkPopulationComplete(World world, int chunkX, int chunkZ) {
        if (world == null) return false;
        if (!world.isChunkLoaded(chunkX, chunkZ)) {
            if (!world.isChunkGenerated(chunkX, chunkZ)) return false;
            world.getChunkAt(chunkX, chunkZ);
        }
        return world.isChunkLoaded(chunkX, chunkZ)
                && ChunkPopulationFlags.isComplete(
                        world, chunkX, chunkZ, ChunkPopulationFlags.key(this.plugin));
    }

    public void resumePendingPlacementWork() {
        this.pendingChunks.forEach((key, request) ->
                ensurePendingPlacementWork(PendingPlacementKind.INTERSECTION, key, request.world()));
        this.pendingCutoutStopSigns.forEach((key, request) ->
                ensurePendingPlacementWork(PendingPlacementKind.CUTOUT_STOP, key, request.world()));
        this.pendingLegacyStopRepairs.forEach((key, request) ->
                ensurePendingPlacementWork(PendingPlacementKind.LEGACY_STOP_REPAIR, key, request.world()));
        this.pendingHighwaySigns.forEach((key, request) ->
                ensurePendingPlacementWork(PendingPlacementKind.HIGHWAY_SIGN, key, request.world()));
    }

    private void wakePendingPlacementWorkForChunk(Chunk chunk) {
        if (chunk == null) return;
        World world = chunk.getWorld();
        int cx = chunk.getX();
        int cz = chunk.getZ();
        this.pendingChunks.forEach((key, request) -> {
            if (request.world().getUID().equals(world.getUID())
                    && request.chunkX() == cx && request.chunkZ() == cz) {
                ensurePendingPlacementWork(PendingPlacementKind.INTERSECTION, key, world);
            }
        });
        this.pendingCutoutStopSigns.forEach((key, request) -> {
            if (request.world().getUID().equals(world.getUID())
                    && Math.floorDiv(request.worldX(), 16) == cx
                    && Math.floorDiv(request.worldZ(), 16) == cz) {
                ensurePendingPlacementWork(PendingPlacementKind.CUTOUT_STOP, key, world);
            }
        });
        this.pendingLegacyStopRepairs.forEach((key, request) -> {
            if (request.world().getUID().equals(world.getUID())
                    && Math.floorDiv(request.worldX(), 16) == cx
                    && Math.floorDiv(request.worldZ(), 16) == cz) {
                ensurePendingPlacementWork(PendingPlacementKind.LEGACY_STOP_REPAIR, key, world);
            }
        });
        this.pendingHighwaySigns.forEach((key, request) -> {
            int dx = request.faceDirection() == HighwaySignpostLayout.EAST ? 1
                    : request.faceDirection() == HighwaySignpostLayout.WEST ? -1 : 0;
            int dz = request.faceDirection() == HighwaySignpostLayout.SOUTH ? 1
                    : request.faceDirection() == HighwaySignpostLayout.NORTH ? -1 : 0;
            int mountX = Math.floorDiv(request.worldX(), 16);
            int mountZ = Math.floorDiv(request.worldZ(), 16);
            int boardX = Math.floorDiv(request.worldX() + dx, 16);
            int boardZ = Math.floorDiv(request.worldZ() + dz, 16);
            if (request.world().getUID().equals(world.getUID())
                    && ((mountX == cx && mountZ == cz) || (boardX == cx && boardZ == cz))) {
                ensurePendingPlacementWork(PendingPlacementKind.HIGHWAY_SIGN, key, world);
            }
        });
    }

    private final class MunicipalSignWork implements PlacementWorkQueue.Work {
        private final PendingPlacementKind kind;
        private final String key;

        MunicipalSignWork(PendingPlacementKind kind, String key) {
            this.kind = kind;
            this.key = key;
        }

        @Override
        public PlacementWorkQueue.Result drain() {
            if (!Bukkit.isPrimaryThread()) return PlacementWorkQueue.Result.retryAfter(1L);
            if (!plugin.isEnabled() || !ready) return PlacementWorkQueue.Result.retryAfter(20L);
            return switch (kind) {
                case INTERSECTION -> drainIntersection();
                case CUTOUT_STOP -> drainCutoutStop();
                case LEGACY_STOP_REPAIR -> drainLegacyStopRepair();
                case HIGHWAY_SIGN -> drainHighwaySign();
            };
        }

        private PlacementWorkQueue.Result drainIntersection() {
            PendingChunk request = pendingChunks.get(key);
            if (request == null) return PlacementWorkQueue.Result.complete();
            if (!request.world().isChunkLoaded(request.chunkX(), request.chunkZ())) {
                return PlacementWorkQueue.Result.waitingFor(Set.of(
                        PlacementWorkQueue.chunkKey(request.chunkX(), request.chunkZ())));
            }
            try {
                Chunk chunk = request.world().getChunkAt(request.chunkX(), request.chunkZ());
                placePlannedIntersectionSignPosts(chunk, request.shapes(), request.resolvedPiece());
                if (!plannedIntersectionSignPostsComplete(chunk, request.shapes(), request.resolvedPiece())) {
                    SignAsciiTrace.record(plugin, request.world(), request.chunkX(), request.chunkZ(),
                            "INTERSECTION_SIGNS_INCOMPLETE", "piece=" + request.resolvedPiece()
                                    + " reason=planned-sign-assembly-failed-verification");
                    warnPlacementOnce("intersection-work-incomplete:" + key,
                            "Intersection signs remain incomplete in " + request.world().getName()
                            + " [" + request.chunkX() + "," + request.chunkZ()
                            + "]; the exact request remains in the shared queue.");
                    return PlacementWorkQueue.Result.retryAfter(20L);
                }
                pendingChunks.remove(key, request);
                return PlacementWorkQueue.Result.complete();
            } catch (RuntimeException failure) {
                SignAsciiTrace.record(plugin, request.world(), request.chunkX(), request.chunkZ(),
                        "INTERSECTION_SIGN_EXCEPTION", "piece=" + request.resolvedPiece()
                                + " class=" + failure.getClass().getSimpleName()
                                + " message=" + String.valueOf(failure.getMessage()));
                plugin.getLogger().warning("[MUNICIPAL-SIGNS] Intersection placement remains queued at "
                        + request.world().getName() + " [" + request.chunkX() + "," + request.chunkZ()
                        + "] piece " + request.resolvedPiece() + ": "
                        + failure.getClass().getSimpleName() + ": " + String.valueOf(failure.getMessage()));
                return PlacementWorkQueue.Result.retryAfter(20L);
            }
        }

        private PlacementWorkQueue.Result drainCutoutStop() {
            PendingCutoutStopSign request = pendingCutoutStopSigns.get(key);
            if (request == null) return PlacementWorkQueue.Result.complete();
            int anchorX = Math.floorDiv(request.worldX(), 16);
            int anchorZ = Math.floorDiv(request.worldZ(), 16);
            long roadKey = PlacementWorkQueue.chunkKey(request.roadChunkX(), request.roadChunkZ());
            long anchorKey = PlacementWorkQueue.chunkKey(anchorX, anchorZ);
            boolean roadComplete = request.roadChunkFinished()
                    && ensureCutoutChunkPopulationComplete(request.world(),
                            request.roadChunkX(), request.roadChunkZ());
            boolean anchorComplete = ensureCutoutChunkPopulationComplete(
                    request.world(), anchorX, anchorZ);
            if (!CutoutStopChunkReadiness.dependenciesSatisfied(
                    request.roadChunkFinished(), roadComplete, anchorComplete)) {
                Set<Long> unresolved = new java.util.HashSet<>();
                if (!request.roadChunkFinished() || !roadComplete) unresolved.add(roadKey);
                if (!anchorComplete) unresolved.add(anchorKey);
                if (unresolved.isEmpty()) {
                    unresolved.add(roadKey);
                    if (!roadKey.equals(anchorKey)) unresolved.add(anchorKey);
                }
                boolean roadLoaded = request.world().isChunkLoaded(request.roadChunkX(), request.roadChunkZ());
                boolean roadGenerated = request.world().isChunkGenerated(request.roadChunkX(), request.roadChunkZ());
                boolean anchorLoaded = request.world().isChunkLoaded(anchorX, anchorZ);
                boolean anchorGenerated = request.world().isChunkGenerated(anchorX, anchorZ);
                SignAsciiTrace.record(plugin, request.world(), anchorX, anchorZ,
                        "STOP_CUTOUT_WAITING", "block=(" + request.worldX() + ","
                                + (StreetParcel.ROAD_SURFACE_Y + 3) + "," + request.worldZ() + ")"
                                + " traffic=" + trafficDirectionName(request.trafficDirection())
                                + " roadChunk=(" + request.roadChunkX() + "," + request.roadChunkZ() + ")"
                                + " roadFinished=" + request.roadChunkFinished()
                                + " roadLoaded=" + roadLoaded + " roadGenerated=" + roadGenerated
                                + " roadComplete=" + roadComplete
                                + " anchorChunk=(" + anchorX + "," + anchorZ + ")"
                                + " anchorLoaded=" + anchorLoaded + " anchorGenerated=" + anchorGenerated
                                + " anchorComplete=" + anchorComplete);
                return PlacementWorkQueue.Result.waitingFor(unresolved);
            }
            try {
                placeStopSignAt(request.world(), request.worldX(), request.worldZ(),
                        request.trafficDirection(), request.assembly(), true);
                if (!stopSignAssemblyComplete(request.world(), request.worldX(), request.worldZ(),
                        request.trafficDirection(), request.assembly(), true)) {
                    SignAsciiTrace.record(plugin, request.world(), anchorX, anchorZ,
                            "STOP_CUTOUT_INCOMPLETE", "block=(" + request.worldX() + ","
                                    + (StreetParcel.ROAD_SURFACE_Y + 3) + "," + request.worldZ() + ")"
                                    + " traffic=" + trafficDirectionName(request.trafficDirection())
                                    + " assembly=" + request.assembly()
                                    + " reason=physical-or-text-assembly-failed-verification");
                    warnPlacementOnce("cutout-stop-placement-retry:" + key,
                            "Cutout STOP sign remains pending at " + request.world().getName()
                            + " " + request.worldX() + "," + request.worldZ()
                            + "; its exact request remains in the shared queue.");
                    return PlacementWorkQueue.Result.retryAfter(20L);
                }
                pendingCutoutStopSigns.remove(key, request);
                return PlacementWorkQueue.Result.complete();
            } catch (RuntimeException failure) {
                SignAsciiTrace.record(plugin, request.world(), anchorX, anchorZ,
                        "STOP_CUTOUT_EXCEPTION", "block=(" + request.worldX() + ","
                                + (StreetParcel.ROAD_SURFACE_Y + 3) + "," + request.worldZ() + ")"
                                + " traffic=" + trafficDirectionName(request.trafficDirection())
                                + " class=" + failure.getClass().getSimpleName()
                                + " message=" + String.valueOf(failure.getMessage()));
                plugin.getLogger().warning("[MUNICIPAL-SIGNS] Cutout STOP placement remains queued at "
                        + request.world().getName() + " " + request.worldX() + "," + request.worldZ()
                        + ": " + failure.getClass().getSimpleName() + ": " + String.valueOf(failure.getMessage()));
                return PlacementWorkQueue.Result.retryAfter(20L);
            }
        }

        private PlacementWorkQueue.Result drainLegacyStopRepair() {
            PendingLegacyStopRepair request = pendingLegacyStopRepairs.get(key);
            if (request == null) return PlacementWorkQueue.Result.complete();
            int chunkX = Math.floorDiv(request.worldX(), 16);
            int chunkZ = Math.floorDiv(request.worldZ(), 16);
            if (!request.world().isChunkLoaded(chunkX, chunkZ)) {
                return PlacementWorkQueue.Result.waitingFor(Set.of(
                        PlacementWorkQueue.chunkKey(chunkX, chunkZ)));
            }
            try {
                Block oldBoard = request.world().getBlockAt(
                        request.worldX(), request.recordedY(), request.worldZ());
                Block newBoard = request.world().getBlockAt(request.worldX(),
                        StreetParcel.ROAD_SURFACE_Y + 3, request.worldZ());
                if (!isSignBlockOfKind(oldBoard, SignKind.STOP)
                        && !isSignBlockOfKind(newBoard, SignKind.STOP)) {
                    warnPlacementOnce("legacy-stop-source-missing:" + key,
                            "Saved STOP repair has no remaining STOP block at " + locationString(oldBoard)
                            + "; it stays WAITING rather than being silently discarded.");
                    return PlacementWorkQueue.Result.retryAfter(200L);
                }
                if (isSignBlockOfKind(oldBoard, SignKind.STOP)) {
                    removeLabelsForBlock(oldBoard, request.assembly());
                }
                placeStopSignAt(request.world(), request.worldX(), request.worldZ(),
                        request.trafficDirection(), request.assembly(), request.cutoutStop());
                if (!stopSignAssemblyComplete(request.world(), request.worldX(), request.worldZ(),
                        request.trafficDirection(), request.assembly(), request.cutoutStop())) {
                    return PlacementWorkQueue.Result.retryAfter(20L);
                }
                pendingLegacyStopRepairs.remove(key, request);
                return PlacementWorkQueue.Result.complete();
            } catch (RuntimeException failure) {
                plugin.getLogger().warning("[MUNICIPAL-SIGNS] Saved STOP repair remains queued at "
                        + request.world().getName() + " " + request.worldX() + "," + request.recordedY()
                        + "," + request.worldZ() + ": " + failure.getClass().getSimpleName()
                        + ": " + String.valueOf(failure.getMessage()));
                return PlacementWorkQueue.Result.retryAfter(20L);
            }
        }

        private PlacementWorkQueue.Result drainHighwaySign() {
            PendingHighwaySign request = pendingHighwaySigns.get(key);
            if (request == null) return PlacementWorkQueue.Result.complete();
            int dx = request.faceDirection() == HighwaySignpostLayout.EAST ? 1
                    : request.faceDirection() == HighwaySignpostLayout.WEST ? -1 : 0;
            int dz = request.faceDirection() == HighwaySignpostLayout.SOUTH ? 1
                    : request.faceDirection() == HighwaySignpostLayout.NORTH ? -1 : 0;
            int mountX = Math.floorDiv(request.worldX(), 16);
            int mountZ = Math.floorDiv(request.worldZ(), 16);
            int boardX = Math.floorDiv(request.worldX() + dx, 16);
            int boardZ = Math.floorDiv(request.worldZ() + dz, 16);
            boolean mountLoaded = request.world().isChunkLoaded(mountX, mountZ);
            boolean boardLoaded = request.world().isChunkLoaded(boardX, boardZ);
            boolean ownerComplete = mountLoaded
                    && ch.k42.metropolis.grid.urbanGrid.provider.ChunkPopulationFlags.isComplete(
                            request.world(), mountX, mountZ,
                            ch.k42.metropolis.grid.urbanGrid.provider.ChunkPopulationFlags.key(plugin));
            if (!mountLoaded || !boardLoaded || !ownerComplete) {
                SignAsciiTrace.record(plugin, request.world(), boardX, boardZ,
                        "HIGHWAY_WAITING_CHUNKS", "mountChunk=(" + mountX + "," + mountZ + ")"
                                + " boardChunk=(" + boardX + "," + boardZ + ")"
                                + " mountLoaded=" + mountLoaded + " boardLoaded=" + boardLoaded
                                + " ownerPopulationComplete=" + ownerComplete
                                + " face=" + highwayDirectionName(request.faceDirection())
                                + " mountBlock=(" + request.worldX() + "," + request.worldY() + "," + request.worldZ() + ")");
                long mountKey = PlacementWorkQueue.chunkKey(mountX, mountZ);
                long boardKey = PlacementWorkQueue.chunkKey(boardX, boardZ);
                return mountKey == boardKey
                        ? PlacementWorkQueue.Result.waitingFor(Set.of(mountKey))
                        : PlacementWorkQueue.Result.waitingFor(Set.of(mountKey, boardKey));
            }
            int incoming = (request.faceDirection() + 2) & 3;
            List<HighwaySignpostLayout.Cell> supportCells = switch (request.signStyle()) {
                case "HALF-LEFT" -> HighwaySignpostLayout.leftHalfCells();
                case "HALF-RIGHT" -> HighwaySignpostLayout.rightHalfCells();
                default -> HighwaySignpostLayout.cells();
            };
            HighwayOverheadSignPlacer.placeSupportCells(request.world(), mountX, mountZ,
                    incoming, supportCells, request.intersectionFacingPlacement());
            processPendingHighwaySign(key);
            return pendingHighwaySigns.containsKey(key)
                    ? PlacementWorkQueue.Result.retryAfter(20L)
                    : PlacementWorkQueue.Result.complete();
        }
    }

    private boolean plannedIntersectionSignPostsComplete(Chunk chunk, RoadShapes shapes, RoadType piece) {
        if (chunk == null || piece == null
                || chunk.getWorld().getEnvironment() != World.Environment.NORMAL
                || !piece.name().startsWith("STREET_")) return true;
        int[] approaches = shapes == null ? new int[0]
                : highwayApproachDirections(shapes, chunk.getX(), chunk.getZ(), piece);
        if (approaches.length > 0) {
            for (int direction : approaches) {
                if (!intersectionStopSignComplete(chunk, direction)) return false;
            }
            return true;
        }
        List<SignPlan> plans = signPlans(chunk.getWorld(), chunk.getX(), chunk.getZ(), piece);
        if (plans.isEmpty()) return StreetSignCornerPolicy.cornersFor(piece).isEmpty();
        int baseY = StreetParcel.ROAD_SURFACE_Y + 2;
        for (SignPlan plan : plans) {
            int worldX = (chunk.getX() << 4) + CORNER_X[plan.corner()];
            int worldZ = (chunk.getZ() << 4) + CORNER_Z[plan.corner()];
            String assembly = autoAssemblyId(chunk.getWorld(), chunk.getX(), chunk.getZ(),
                    plan.corner(), CORNER_X[plan.corner()], CORNER_Z[plan.corner()], -1);
            if (!isDoubleSmoothStoneSlab(chunk.getWorld().getBlockAt(worldX, baseY - 1, worldZ))
                    || chunk.getWorld().getBlockAt(worldX, baseY, worldZ).getType() != Material.IRON_BARS
                    || chunk.getWorld().getBlockAt(worldX, baseY + 1, worldZ).getType() != Material.IRON_BARS) {
                return false;
            }
            for (int i = 0; i < plan.labels().size(); i++) {
                Block board = chunk.getWorld().getBlockAt(worldX, baseY + 2 + i, worldZ);
                RouteLabel route = plan.labels().get(i);
                MunicipalSignAxis.Axis axis = route.axisX()
                        ? MunicipalSignAxis.Axis.X : MunicipalSignAxis.Axis.Z;
                if (!isSignBlockOfKind(board, SignKind.ROAD)
                        || !streetFacesMatch(board, SignKind.ROAD, axis, route.name(),
                                assembly + ":board:" + i)) return false;
            }
        }
        return true;
    }

    private boolean intersectionStopSignComplete(Chunk chunk, int trafficDirection) {
        int dx = trafficDirection == PieceOpenness.E ? 1
                : trafficDirection == PieceOpenness.W ? -1 : 0;
        int dz = trafficDirection == PieceOpenness.S ? 1
                : trafficDirection == PieceOpenness.N ? -1 : 0;
        int rightX = -dz;
        int rightZ = dx;
        int localX = rightX > 0 ? 14 : rightX < 0 ? 1 : 8;
        int localZ = rightZ > 0 ? 14 : rightZ < 0 ? 1 : 8;
        int worldX = (chunk.getX() << 4) + localX;
        int worldZ = (chunk.getZ() << 4) + localZ;
        String assembly = chunk.getWorld().getUID() + ":auto-stop:" + chunk.getX() + ":" + chunk.getZ()
                + ":" + trafficDirection + ":" + localX + ":" + localZ;
        return stopSignAssemblyComplete(chunk.getWorld(), worldX, worldZ,
                trafficDirection, assembly, false);
    }

    private boolean stopSignAssemblyComplete(World world, int worldX, int worldZ,
                                              int trafficDirection, String assembly, boolean cutoutStop) {
        int supportY = StreetParcel.ROAD_SURFACE_Y + 1;
        int postY = supportY + 1;
        int signY = postY + 1;
        Block support = world.getBlockAt(worldX, supportY, worldZ);
        Block post = world.getBlockAt(worldX, postY, worldZ);
        Block board = world.getBlockAt(worldX, signY, worldZ);
        if (!isDoubleSmoothStoneSlab(support) || post.getType() != Material.IRON_BARS
                || !isSignBlockOfKind(board, SignKind.STOP)) return false;
        ImmutableBlockState state = CraftEngineBlocks.getCustomBlockState(board);
        Property<Direction> facing = state == null ? null : state.getProperty("facing");
        if (facing == null || state.get(facing) != stopModelFacing(trafficDirection)) return false;
        List<TextDisplay> labels = ownedLabels(board.getChunk(), assembly);
        if (labels.size() != 1) return false;
        TextDisplay label = labels.get(0);
        PersistentDataContainer data = label.getPersistentDataContainer();
        Location expected = stopLabelRenderOrigin(board.getLocation(), trafficDirection);
        Location actual = label.getLocation();
        Float scale = data.get(this.labelScaleKey, PersistentDataType.FLOAT);
        Integer width = data.get(this.labelLineWidthKey, PersistentDataType.INTEGER);
        float expectedYaw = stopFaceYaw(stopTextFacingDirection(trafficDirection, cutoutStop));
        return "STOP".equals(data.get(this.labelFrontTextKey, PersistentDataType.STRING))
                && "STOP".equals(data.get(this.labelBackTextKey, PersistentDataType.STRING))
                && scale != null && Math.abs(scale - STOP_TEXT_SCALE) < 0.0001f
                && Integer.valueOf(STOP_TEXT_LINE_WIDTH).equals(width)
                && hasTransparentShadowlessAppearance(label)
                && actual.getWorld() == expected.getWorld()
                && Math.abs(actual.getX() - expected.getX()) < 0.01d
                && Math.abs(actual.getY() - expected.getY()) < 0.01d
                && Math.abs(actual.getZ() - expected.getZ()) < 0.01d
                && Math.abs(wrapDegrees(actual.getYaw() - expectedYaw)) < 1.0f;
    }

    private static boolean isDoubleSmoothStoneSlab(Block block) {
        return block.getType() == Material.SMOOTH_STONE_SLAB
                && block.getBlockData() instanceof Slab slab
                && slab.getType() == Slab.Type.DOUBLE;
    }

    /**
     * Builds sign posts only at positions derived from the road-shape plan.
     * This does not inspect road blocks, search for wall/fence pillars, convert
     * marker signs, or scan a chunk for placement candidates. Each sign is a
     * post assembly with its own one- or two-block-tall route boards.
     */
    /**
     * Street-name blades are placed at intersections. STOP signs are separate:
     * a city street that directly joins a highway gets one STOP model on the
     * right-hand verge when facing the highway.
     */
    private int placePlannedIntersectionSignPosts(Chunk chunk, RoadShapes shapes, RoadType piece) {
        if (chunk == null || piece == null || !this.ready
                || chunk.getWorld().getEnvironment() != World.Environment.NORMAL) return 0;
        int chunkX = chunk.getX();
        int chunkZ = chunk.getZ();
        if (piece.name().startsWith("HIGHWAY_T_")
                || (piece.name().equals("HIGHWAY_C_NE") && shapes != null
                    && shapes.isHighwayCrossingSignAnchor(chunkX, chunkZ))) {
            cleanupLegacyHighwayIntersectionPosts(chunk, shapes, piece);
        }
        boolean streetPiece = piece.name().startsWith("STREET_");
        if (!streetPiece) return 0;

        int placed = 0;
        int[] streetHighwayApproaches = streetPiece && shapes != null
                ? highwayApproachDirections(shapes, chunkX, chunkZ, piece) : new int[0];
        if (streetPiece) {
            SignAsciiTrace.record(this.plugin, chunk.getWorld(), chunkX, chunkZ,
                    "STOP_APPROACH_SCAN", "piece=" + piece + " openSides="
                            + directionsForMask(PieceOpenness.sides(piece))
                            + " neighbors=" + highwayApproachDecisionSummary(
                                    shapes, chunkX, chunkZ, piece)
                            + " qualifiedTrafficDirections="
                            + java.util.Arrays.stream(streetHighwayApproaches)
                                    .mapToObj(MunicipalSignPlacer::trafficDirectionName).toList());
        }
        // STOP signs remain exclusive to city-street approaches and are
        // deliberately independent of street-name post corner selection.
        for (int direction : streetHighwayApproaches) {
            SignAsciiTrace.record(this.plugin, chunk.getWorld(), chunkX, chunkZ,
                    "STOP_APPROACH_FOUND", "streetPiece=" + piece
                            + " traffic=" + trafficDirectionName(direction)
                            + " connectedHighway=" + true);
            placed += placeStopSign(chunk, direction);
        }

        // A road-to-highway approach is signed by the highway's own
        // directional sign assembly. Do not substitute a city street-name post.
        if (streetHighwayApproaches.length > 0) {
            SignAsciiTrace.record(this.plugin, chunk.getWorld(), chunkX, chunkZ,
                    "STREET_NAME_SUPPRESSED", "piece=" + piece
                            + " reason=highway-approach-sign-owns-entry"
                            + " approaches=" + java.util.Arrays.stream(streetHighwayApproaches)
                                    .mapToObj(MunicipalSignPlacer::trafficDirectionName).toList());
        }
        List<SignPlan> plans = streetHighwayApproaches.length > 0
                ? List.of()
                : signPlans(chunk.getWorld(), chunkX, chunkZ, piece);
        if (plans.isEmpty()) {
            SignAsciiTrace.record(this.plugin, chunk.getWorld(), chunkX, chunkZ,
                    "STREET_NAME_PLAN_EMPTY", "piece=" + piece
                            + " policyCorners=" + StreetSignCornerPolicy.cornersFor(piece)
                            + " reason=no-route-labels-or-highway-approach");
            if (!StreetSignCornerPolicy.cornersFor(piece).isEmpty()) {
                warnPlacementOnce("missing-route-street",
                        "A planned street junction has no route-name labels in the deterministic route index; "
                        + "no street-name assembly was placed. First occurrence: chunk "
                        + chunkX + "," + chunkZ + " piece " + piece + ".");
            }
            return placed;
        }

        // The doubled smooth-stone slab occupies the block above the road surface.
        // The iron-bar mast begins one full block above that footing.
        int baseY = StreetParcel.ROAD_SURFACE_Y + 2;
        int plannedPosts = plans.size();
        int beforeStreetNames = placed;
        World world = chunk.getWorld();
        for (SignPlan plan : plans) {
            int localX = CORNER_X[plan.corner()];
            int localZ = CORNER_Z[plan.corner()];
            int worldX = (chunkX << 4) + localX;
            int worldZ = (chunkZ << 4) + localZ;
            String assembly = autoAssemblyId(chunk.getWorld(), chunkX, chunkZ,
                    plan.corner(), localX, localZ, -1);
            SignAsciiTrace.record(this.plugin, chunk.getWorld(), chunkX, chunkZ,
                    "STREET_NAME_POST_INTENT", "signType=MUNICIPAL_ROAD corner=" + plan.corner()
                            + " support=(" + worldX + "," + (baseY - 1) + "," + worldZ + ")"
                            + " mast=(" + worldX + "," + baseY + ".." + (baseY + 1) + "," + worldZ + ")"
                            + " labels=" + plan.labels().stream().map(label ->
                                    label.name() + "@" + (label.axisX() ? "axisX/faces=N,S" : "axisZ/faces=E,W")
                                            + "/routeDirection=" + directionName(label.direction()))
                                    .toList());
            placed += ensureGeneratedPost(chunk, worldX, baseY, worldZ,
                    assembly, SignKind.ROAD, plan.labels());
            for (int i = 0; i < plan.labels().size(); i++) {
                RouteLabel route = plan.labels().get(i);
                int boardY = baseY + 2 + i;
                Block board = world.getBlockAt(worldX, boardY, worldZ);
                MunicipalSignAxis.Axis axis = route.axisX()
                        ? MunicipalSignAxis.Axis.X : MunicipalSignAxis.Axis.Z;
                boolean verified = isSignBlockOfKind(board, SignKind.ROAD)
                        && streetFacesMatch(board, SignKind.ROAD, axis, route.name(),
                                assembly + ":board:" + i);
                SignAsciiTrace.record(this.plugin, chunk.getWorld(), chunkX, chunkZ,
                        verified ? "STREET_NAME_PLACED" : "STREET_NAME_REJECTED",
                        "signType=MUNICIPAL_ROAD block=(" + worldX + "," + boardY + "," + worldZ + ")"
                                + " axis=" + axis + " facing=" + (route.axisX() ? "N/S" : "E/W")
                                + " routeDirection=" + directionName(route.direction())
                                + " route=" + route.name() + " verified=" + verified);
            }
        }

        int streetNamesPlacedOrRepaired = placed - beforeStreetNames;
        if (streetNamesPlacedOrRepaired == 0 && plannedPosts > 0) {
            warnPlacementOnce("planned-posts-not-placed",
                    "Street-name route labels were planned for " + plannedPosts
                    + " intersection post(s), but none could be placed/repaired in "
                    + chunk.getWorld().getName() + " [" + chunkX + "," + chunkZ
                    + "] piece " + piece + ". Check the first support/clearance/CraftEngine warning.");
        }
        if (placed > 0) {
            this.plugin.getLogger().info("[MUNICIPAL-SIGNS] placed/repaired " + placed
                    + " street-name/STOP sign element(s) in chunk " + chunkX + "," + chunkZ + ".");
        }
        return placed;
    }


    private static String highwayApproachDecisionSummary(RoadShapes shapes, int x, int z, RoadType street) {
        if (shapes == null) return "RoadShapes=null";
        int[] directions = {PieceOpenness.N, PieceOpenness.E, PieceOpenness.S, PieceOpenness.W};
        int[] dx = {0, 1, 0, -1};
        int[] dz = {-1, 0, 1, 0};
        int open = PieceOpenness.sides(street);
        List<String> decisions = new ArrayList<>(4);
        for (int i = 0; i < directions.length; i++) {
            int side = directions[i];
            boolean streetOpen = (open & side) != 0;
            RoadType neighbor = shapes.roadTypeAt(x + dx[i], z + dz[i]);
            boolean highwayNeighbor = neighbor != null && neighbor.name().startsWith("HIGHWAY_");
            boolean reciprocalOpen = highwayNeighbor
                    && PieceOpenness.opens(neighbor, PieceOpenness.opposite(side));
            decisions.add(directionName(side) + "{streetOpen=" + streetOpen
                    + ",neighbor=" + (neighbor == null ? "null" : neighbor.name())
                    + ",reciprocalOpen=" + reciprocalOpen
                    + ",qualifies=" + (streetOpen && highwayNeighbor && reciprocalOpen) + "}");
        }
        return decisions.toString();
    }

    private static String directionsForMask(int mask) {
        List<String> directions = new ArrayList<>(4);
        for (int side : new int[]{PieceOpenness.N, PieceOpenness.E, PieceOpenness.S, PieceOpenness.W}) {
            if ((mask & side) != 0) directions.add(directionName(side));
        }
        return directions.toString();
    }

    private static int[] highwayApproachDirections(RoadShapes shapes, int x, int z, RoadType street) {
        int[] directions = {PieceOpenness.N, PieceOpenness.E, PieceOpenness.S, PieceOpenness.W};
        int[] dx = {0, 1, 0, -1};
        int[] dz = {-1, 0, 1, 0};
        int open = PieceOpenness.sides(street);
        List<Integer> found = new ArrayList<>(1);
        for (int i = 0; i < directions.length; i++) {
            int side = directions[i];
            if ((open & side) == 0) continue;
            RoadType neighbour = shapes.roadTypeAt(x + dx[i], z + dz[i]);
            if (neighbour == null || !neighbour.name().startsWith("HIGHWAY_")) continue;
            if (PieceOpenness.opens(neighbour, PieceOpenness.opposite(side))) {
                found.add(side);
            }
        }
        return found.stream().mapToInt(Integer::intValue).toArray();
    }

    private int placeStopSign(Chunk chunk, int trafficDirection) {
        World world = chunk.getWorld();
        int dx = trafficDirection == PieceOpenness.E ? 1
                : trafficDirection == PieceOpenness.W ? -1 : 0;
        int dz = trafficDirection == PieceOpenness.S ? 1
                : trafficDirection == PieceOpenness.N ? -1 : 0;
        int rightX = -dz;
        int rightZ = dx;
        int localX = rightX > 0 ? 14 : rightX < 0 ? 1 : 8;
        int localZ = rightZ > 0 ? 14 : rightZ < 0 ? 1 : 8;
        int worldX = (chunk.getX() << 4) + localX;
        int worldZ = (chunk.getZ() << 4) + localZ;
        String assembly = world.getUID() + ":auto-stop:" + chunk.getX() + ":" + chunk.getZ()
                + ":" + trafficDirection + ":" + localX + ":" + localZ;
        SignAsciiTrace.record(this.plugin, world, chunk.getX(), chunk.getZ(),
                "STOP_CANDIDATE", "traffic=" + trafficDirectionName(trafficDirection)
                        + " rightSideBlock=(" + worldX + "," + (StreetParcel.ROAD_SURFACE_Y + 3)
                        + "," + worldZ + ") local=(" + localX + "," + localZ + ")"
                        + " assembly=" + assembly);
        return placeStopSignAt(world, worldX, worldZ, trafficDirection, assembly, false);
    }

    private int placeStopSignAt(World world, int worldX, int worldZ,
                                int trafficDirection, String assembly, boolean cutoutStop) {
        if (world == null) return 0;
        if (!Bukkit.isPrimaryThread()) return 0;

        // R100: raise the complete STOP assembly by one block. The double-slab
        // footing, iron post, board and text all move together; no roadward/facing
        // geometry changes.
        int baseY = StreetParcel.ROAD_SURFACE_Y + 1;
        int postY = baseY + 1;
        int signY = postY + 1;
        Block support = world.getBlockAt(worldX, baseY, worldZ);
        Block postBlock = world.getBlockAt(worldX, postY, worldZ);
        Block signBlock = world.getBlockAt(worldX, signY, worldZ);
        Block upperClearance = world.getBlockAt(worldX, signY + 1, worldZ);
        int trafficDx = trafficDirection == PieceOpenness.E ? 1
                : trafficDirection == PieceOpenness.W ? -1 : 0;
        int trafficDz = trafficDirection == PieceOpenness.S ? 1
                : trafficDirection == PieceOpenness.N ? -1 : 0;
        Location expectedFace = SignFaceGeometry.stopTextFace(signBlock.getLocation(),
                -trafficDx, -trafficDz);
        SignAsciiTrace.record(this.plugin, world, Math.floorDiv(worldX, 16), Math.floorDiv(worldZ, 16),
                "STOP_ATTEMPT", "signType=STOP traffic=" + trafficDirectionName(trafficDirection)
                        + " cutout=" + cutoutStop
                        + " support=(" + worldX + "," + baseY + "," + worldZ + ")"
                        + " post=(" + worldX + "," + postY + "," + worldZ + ")"
                        + " board=(" + worldX + "," + signY + "," + worldZ + ")"
                        + " modelFacing=" + stopModelFacing(trafficDirection)
                        + " textFacing=" + trafficDirectionName(stopTextFacingDirection(trafficDirection, cutoutStop))
                        + " redFacePlusClearance=(" + fmt(expectedFace.getX()) + ","
                        + fmt(expectedFace.getY()) + "," + fmt(expectedFace.getZ()) + ")"
                        + " existing=" + isSignBlockOfKind(signBlock, SignKind.STOP));

        // R96 put the custom board at postY. Migrate only that reserved STOP
        // block and its owned text entity into the now-visible physical post.
        if (isSignBlockOfKind(postBlock, SignKind.STOP)) {
            removeLabels(postBlock, assembly);
            postBlock.setType(Material.AIR, false);
        }

        ensureSmoothStoneDoubleSlab(support);
        ensureVanillaIronBarPost(postBlock);

        boolean existingStop = isSignBlockOfKind(signBlock, SignKind.STOP);
        if (!existingStop) overwriteReservedSignBlock(signBlock, "STOP board");
        overwriteReservedSignBlock(upperClearance, "STOP board clearance");

        TextDisplay label = existingStop ? null
                : spawnStopLabel(signBlock.getLocation(), trafficDirection, assembly, cutoutStop);
        if (!existingStop && label == null) {
            SignAsciiTrace.record(this.plugin, world, Math.floorDiv(worldX, 16), Math.floorDiv(worldZ, 16),
                    "STOP_REJECTED", "reason=TextDisplay-spawn-returned-null board=("
                            + worldX + "," + signY + "," + worldZ + ")"
                            + " traffic=" + trafficDirectionName(trafficDirection));
        }
        boolean placed;
        try {
            var definition = CraftEngineBlocks.byId(Key.of(STOP_BLOCK_ID));
            if (definition == null) throw new IllegalStateException("CraftEngine STOP block is not loaded");
            ImmutableBlockState state = definition.defaultState();
            Property<Direction> facingProperty = state.getProperty("facing");
            if (facingProperty == null) {
                throw new IllegalStateException("CraftEngine STOP block is missing its four-way facing property");
            }
            state = state.with(facingProperty, stopModelFacing(trafficDirection));
            placed = CraftEngineBlocks.place(signBlock.getLocation(), state, false, false);
        } catch (RuntimeException failure) {
            placed = false;
            SignAsciiTrace.record(this.plugin, world, Math.floorDiv(worldX, 16), Math.floorDiv(worldZ, 16),
                    "STOP_REJECTED", "reason=exception class=" + failure.getClass().getSimpleName()
                            + " message=" + String.valueOf(failure.getMessage())
                            + " board=(" + worldX + "," + signY + "," + worldZ + ")"
                            + " traffic=" + trafficDirectionName(trafficDirection));
            this.plugin.getLogger().warning("[MUNICIPAL-SIGNS] STOP placement failed at "
                    + locationString(signBlock) + ": " + failure.getMessage());
        }

        if (!placed && !existingStop) {
            if (label != null) label.remove();
            SignAsciiTrace.record(this.plugin, world, Math.floorDiv(worldX, 16), Math.floorDiv(worldZ, 16),
                    "STOP_REJECTED", "reason=CraftEngine-place-refused board=(" + worldX + ","
                            + signY + "," + worldZ + ") traffic=" + trafficDirectionName(trafficDirection));
            return 0;
        }
        if (existingStop) {
            int repaired = repairStopSignLabel(signBlock, trafficDirection, assembly, cutoutStop);
            recordStopPlacement(world, signBlock, trafficDirection, cutoutStop, assembly, "REPAIRED");
            return repaired;
        }
        recordStopPlacement(world, signBlock, trafficDirection, cutoutStop, assembly, "PLACED");
        return 1;
    }

    /** Rotate the board front toward the road and leave its -X support offset behind it. */
    private static Direction stopModelFacing(int trafficDirection) {
        return switch (trafficDirection) {
            case PieceOpenness.N -> Direction.SOUTH;
            case PieceOpenness.E -> Direction.WEST;
            case PieceOpenness.S -> Direction.NORTH;
            case PieceOpenness.W -> Direction.EAST;
            default -> throw new IllegalArgumentException("STOP signs require a cardinal traffic direction");
        };
    }

    private int repairStopSignLabel(Block block, int trafficDirection, String assembly, boolean cutoutStop) {
        List<TextDisplay> owned = ownedLabels(block.getChunk(), assembly);
        float expectedYaw = stopFaceYaw(stopTextFacingDirection(trafficDirection, cutoutStop));
        Location expectedOrigin = stopLabelRenderOrigin(block.getLocation(), trafficDirection);
        if (owned.size() == 1) {
            TextDisplay label = owned.get(0);
            Location actual = label.getLocation();
            PersistentDataContainer data = label.getPersistentDataContainer();
            Float storedScale = data.get(this.labelScaleKey, PersistentDataType.FLOAT);
            Integer storedWidth = data.get(this.labelLineWidthKey, PersistentDataType.INTEGER);
            boolean positionMatches = actual.getWorld() == expectedOrigin.getWorld()
                    && Math.abs(actual.getX() - expectedOrigin.getX()) < 0.01d
                    && Math.abs(actual.getY() - expectedOrigin.getY()) < 0.01d
                    && Math.abs(actual.getZ() - expectedOrigin.getZ()) < 0.01d;
            boolean textMatches = "STOP".equals(data.get(this.labelFrontTextKey, PersistentDataType.STRING))
                    && "STOP".equals(data.get(this.labelBackTextKey, PersistentDataType.STRING));
            boolean layoutMatches = storedScale != null
                    && Math.abs(storedScale - STOP_TEXT_SCALE) < 0.0001f
                    && Integer.valueOf(STOP_TEXT_LINE_WIDTH).equals(storedWidth);
            if (positionMatches && textMatches && layoutMatches
                    && hasTransparentShadowlessAppearance(label)
                    && Math.abs(wrapDegrees(actual.getYaw() - expectedYaw)) < 1.0f) return 0;
        }
        removeLabelsForBlock(block, assembly);
        return spawnStopLabel(block.getLocation(), trafficDirection, assembly, cutoutStop) == null ? 0 : 1;
    }

    private TextDisplay spawnStopLabel(Location blockLocation, int trafficDirection, String assembly,
                                       boolean cutoutStop) {
        if (blockLocation.getWorld() == null) return null;
        Location face = stopLabelFace(blockLocation, trafficDirection);
        // Cutout anchors encode traffic from road toward the building. The STOP model
        // already faces the road, but TextDisplay's yaw for this path must use the
        // opposite cardinal. Ordinary intersection signs keep their R97 orientation.
        int textFacingDirection = stopTextFacingDirection(trafficDirection, cutoutStop);
        return spawnLabel(face, stopFaceYaw(textFacingDirection), "STOP", assembly,
                blockLocation, STOP_TEXT_LINE_WIDTH, STOP_TEXT_SCALE);
    }

    /** Canonical red-face plane plus lettering clearance, derived from the STOP Blockbench model. */
    private static Location stopLabelFace(Location blockLocation, int trafficDirection) {
        int dx = trafficDirection == PieceOpenness.E ? 1
                : trafficDirection == PieceOpenness.W ? -1 : 0;
        int dz = trafficDirection == PieceOpenness.S ? 1
                : trafficDirection == PieceOpenness.N ? -1 : 0;
        return SignFaceGeometry.stopTextFace(blockLocation, -dx, -dz);
    }

    /** Exact world anchor after the same bottom-centre pivot correction used by spawnLabel(). */
    private static Location stopLabelRenderOrigin(Location blockLocation, int trafficDirection) {
        return stopLabelFace(blockLocation, trafficDirection).subtract(0.0d,
                DEFAULT_FONT_LINE_HEIGHT_PIXELS * (double) STOP_TEXT_SCALE
                        / (2.0d * FONT_PIXELS_PER_BLOCK),
                0.0d);
    }

    private static int stopTextFacingDirection(int trafficDirection, boolean cutoutStop) {
        return cutoutStop ? PieceOpenness.opposite(trafficDirection) : trafficDirection;
    }

    private static float stopFaceYaw(int trafficDirection) {
        return switch (trafficDirection) {
            case PieceOpenness.N -> 0.0f;
            case PieceOpenness.E -> 90.0f;
            case PieceOpenness.S -> 180.0f;
            case PieceOpenness.W -> -90.0f;
            default -> 0.0f;
        };
    }

    private static float wrapDegrees(float degrees) {
        float value = degrees % 360.0f;
        if (value > 180.0f) value -= 360.0f;
        if (value < -180.0f) value += 360.0f;
        return value;
    }

    private boolean placeCraftEngineSign(Location location, SignKind kind, MunicipalSignAxis.Axis axis,
                                         String routeText, String assembly) {
        Block signBlock = location.getBlock();
        if (isMunicipalSignBlock(signBlock) || !signBlock.isPassable()) return false;
        List<TextDisplay> labels = spawnLabelDisplays(location, kind, axis, routeText, assembly);
        if (labels.size() != 2) {
            for (TextDisplay label : labels) label.remove();
            this.plugin.getLogger().warning("[MUNICIPAL-SIGNS] could not create text labels; position retained at "
                    + locationString(signBlock));
            return false;
        }

        boolean placed;
        try {
            var definition = CraftEngineBlocks.byId(Key.of(kind.blockId));
            if (definition == null) throw new IllegalStateException("CraftEngine block not loaded: " + kind.blockId);
            ImmutableBlockState defaultState = definition.defaultState();
            Property<Direction.Axis> axisProperty = defaultState.getProperty("axis");
            if (axisProperty == null) throw new IllegalStateException("CraftEngine block is missing its axis property: " + kind.blockId);
            Direction.Axis axisValue = axis == MunicipalSignAxis.Axis.X ? Direction.Axis.X : Direction.Axis.Z;
            ImmutableBlockState directionalState = defaultState.with(axisProperty, axisValue);
            placed = CraftEngineBlocks.place(location, directionalState, false, false);
        } catch (RuntimeException failure) {
            placed = false;
            this.plugin.getLogger().warning("[MUNICIPAL-SIGNS] CraftEngine placement threw at "
                    + locationString(signBlock) + ": " + failure.getMessage());
        }
        if (!placed) {
            for (TextDisplay label : labels) label.remove();
            this.plugin.getLogger().warning("[MUNICIPAL-SIGNS] CraftEngine refused sign placement; position retained at "
                    + locationString(signBlock));
            return false;
        }
        return true;
    }

    private List<SignPlan> signPlans(World world, int chunkX, int chunkZ, RoadType piece) {
        List<SignPlan> plans = new ArrayList<>();
        List<Integer> selectedCorners = StreetSignCornerPolicy.cornersFor(piece);
        SignAsciiTrace.record(this.plugin, world, chunkX, chunkZ,
                "STREET_NAME_CORNER_POLICY", "piece=" + piece + " selectedCorners=" + selectedCorners);
        int supportY = StreetParcel.ROAD_SURFACE_Y + 1;
        int boardY = StreetParcel.ROAD_SURFACE_Y + 4;
        for (int slot = 0; slot < CORNER_X.length; slot++) {
            int slotX = (chunkX << 4) + CORNER_X[slot];
            int slotZ = (chunkZ << 4) + CORNER_Z[slot];
            int[] slotDirections = CORNER_DIRECTIONS[slot];
            SignAsciiTrace.record(this.plugin, world, chunkX, chunkZ,
                    "STREET_NAME_CORNER_SLOT", "piece=" + piece + " corner=" + slot
                            + " selected=" + selectedCorners.contains(slot)
                            + " support=(" + slotX + "," + supportY + "," + slotZ + ")"
                            + " firstBoard=(" + slotX + "," + boardY + "," + slotZ + ")"
                            + " adjacentSides=" + directionName(slotDirections[0]) + "/"
                            + directionName(slotDirections[1]));
        }
        for (int cornerIndex : selectedCorners) {
            int[] pair = CORNER_DIRECTIONS[cornerIndex];
            Map<String, RouteLabel> labels = new LinkedHashMap<>();
            List<String> sideResults = new ArrayList<>(2);
            for (int direction : pair) {
                RouteLabel label = route(world, chunkX, chunkZ, direction);
                if (label != null) {
                    labels.putIfAbsent(label.id(), label);
                    sideResults.add(directionName(direction) + "->" + label.name()
                            + "[route=" + label.id() + ",axis=" + (label.axisX() ? "X/faces=N,S" : "Z/faces=E,W") + "]");
                } else {
                    sideResults.add(directionName(direction) + "->UNRESOLVED");
                    SignAsciiTrace.record(this.plugin, world, chunkX, chunkZ,
                            "STREET_NAME_SIDE_UNRESOLVED", "piece=" + piece + " corner=" + cornerIndex
                                    + " side=" + directionName(direction));
                }
            }
            if (!labels.isEmpty()) {
                SignAsciiTrace.record(this.plugin, world, chunkX, chunkZ,
                        "STREET_NAME_CORNER_PLAN", "piece=" + piece + " corner=" + cornerIndex
                                + " sides=" + sideResults + " uniqueBoards=" + labels.size());
                plans.add(new SignPlan(cornerIndex, List.copyOf(labels.values())));
            } else {
                SignAsciiTrace.record(this.plugin, world, chunkX, chunkZ,
                        "STREET_NAME_CORNER_SKIPPED", "piece=" + piece + " corner=" + cornerIndex
                                + " sides=" + sideResults + " reason=no-resolved-route-label-on-either-side");
            }
        }
        return List.copyOf(plans);
    }

    private RouteLabel route(World world, int x, int z, int direction) {
        int routeDirection = directionIndex(direction);
        CityStreetRouteIndex index = CityStreetRouteIndex.forChunk(world, x, z);
        CityStreetRouteIndex.Route route = index == null ? null : index.routeAt(x, z, routeDirection);
        // Accepted creek-side road extensions are committed after the immutable
        // city route index is built. They still require street names: use a
        // deterministic axis/coordinate fallback shared by every segment of
        // that local line instead of silently omitting the intersection signs.
        if (route == null) {
            route = CityStreetRouteIndex.fallbackRouteAt(world, x, z, routeDirection);
        }
        if (route == null) return null;
        return new RouteLabel(route.id(), route.name(),
                route.axis() == CityStreetRouteIndex.Axis.X, direction);
    }


    private void recordStopPlacement(World world, Block board, int trafficDirection,
                                     boolean cutoutStop, String assembly, String result) {
        List<TextDisplay> labels = ownedLabels(board.getChunk(), assembly);
        Location expected = stopLabelRenderOrigin(board.getLocation(), trafficDirection);
        Location actual = labels.isEmpty() ? null : labels.get(0).getLocation();
        String labelPoint = actual == null ? "missing"
                : "(" + fmt(actual.getX()) + "," + fmt(actual.getY()) + "," + fmt(actual.getZ()) + ")";
        float yaw = actual == null ? Float.NaN : actual.getYaw();
        SignAsciiTrace.record(this.plugin, world, board.getX() >> 4, board.getZ() >> 4,
                "STOP_" + result, "signType=STOP board=(" + board.getX() + "," + board.getY() + "," + board.getZ() + ")"
                        + " traffic=" + trafficDirectionName(trafficDirection)
                        + " modelFacing=" + stopModelFacing(trafficDirection)
                        + " textFacing=" + trafficDirectionName(stopTextFacingDirection(trafficDirection, cutoutStop))
                        + " textEntity=" + labelPoint + " yaw=" + fmt(yaw)
                        + " expectedEntity=(" + fmt(expected.getX()) + "," + fmt(expected.getY()) + ","
                        + fmt(expected.getZ()) + ") text=STOP");
    }

    private static String highwayDirectionName(int direction) {
        return switch (direction) {
            case HighwaySignpostLayout.NORTH -> "N";
            case HighwaySignpostLayout.EAST -> "E";
            case HighwaySignpostLayout.SOUTH -> "S";
            case HighwaySignpostLayout.WEST -> "W";
            default -> "INVALID(" + direction + ")";
        };
    }

    private static String trafficDirectionName(int direction) {
        return switch (direction) {
            case PieceOpenness.N -> "N";
            case PieceOpenness.E -> "E";
            case PieceOpenness.S -> "S";
            case PieceOpenness.W -> "W";
            default -> "INVALID(" + direction + ")";
        };
    }

    private static String fmt(double value) {
        return Double.isFinite(value) ? String.format(Locale.ROOT, "%.4f", value) : "nan";
    }

    private static String directionName(int direction) {
        return switch (direction) {
            case PieceOpenness.N -> "N";
            case PieceOpenness.E -> "E";
            case PieceOpenness.S -> "S";
            case PieceOpenness.W -> "W";
            default -> "INVALID(" + direction + ")";
        };
    }

    private static int directionIndex(int side) {
        return switch (side) {
            case PieceOpenness.N -> CityStreetRouteIndex.NORTH;
            case PieceOpenness.E -> CityStreetRouteIndex.EAST;
            case PieceOpenness.S -> CityStreetRouteIndex.SOUTH;
            case PieceOpenness.W -> CityStreetRouteIndex.WEST;
            default -> -1;
        };
    }

    private static boolean hasPerpendicularPair(int mask) {
        return ((mask & (PieceOpenness.N | PieceOpenness.E)) == (PieceOpenness.N | PieceOpenness.E))
                || ((mask & (PieceOpenness.E | PieceOpenness.S)) == (PieceOpenness.E | PieceOpenness.S))
                || ((mask & (PieceOpenness.S | PieceOpenness.W)) == (PieceOpenness.S | PieceOpenness.W))
                || ((mask & (PieceOpenness.W | PieceOpenness.N)) == (PieceOpenness.W | PieceOpenness.N));
    }

    private static int deadEndCorner(int direction) {
        return switch (direction) {
            case PieceOpenness.N -> 0;
            case PieceOpenness.E -> 1;
            case PieceOpenness.S -> 2;
            case PieceOpenness.W -> 3;
            default -> 0;
        };
    }

    private void ensureSmoothStoneDoubleSlab(Block footing) {
        if (footing.getType() == Material.SMOOTH_STONE_SLAB
                && footing.getBlockData() instanceof Slab current
                && current.getType() == Slab.Type.DOUBLE) {
            return;
        }
        Material previous = footing.getType();
        Slab doubleSlab = (Slab) Material.SMOOTH_STONE_SLAB.createBlockData();
        doubleSlab.setType(Slab.Type.DOUBLE);
        footing.setBlockData(doubleSlab, false);
        this.plugin.getLogger().fine("[MUNICIPAL-SIGNS] set obtainable smooth-stone double-slab footing at "
                + locationString(footing) + " replacing " + previous + ".");
    }

    private void ensureVanillaIronBarPost(Block mastBlock) {
        if (mastBlock.getType() == Material.IRON_BARS) return;
        Material previous = mastBlock.getType();
        mastBlock.setType(Material.IRON_BARS, true);
        this.plugin.getLogger().fine("[MUNICIPAL-SIGNS] set obtainable iron-bar post at "
                + locationString(mastBlock) + " replacing " + previous + ".");
    }

    /** Replaces only a block inside an explicitly reserved sign-post anchor. */
    private void overwriteReservedSignBlock(Block block, String part) {
        if (block.getType().isAir()) return;
        Material previous = block.getType();
        block.setType(Material.AIR, false);
        this.plugin.getLogger().fine("[MUNICIPAL-SIGNS] replaced " + previous + " at "
                + locationString(block) + " inside reserved " + part + " anchor.");
    }

    private int ensureGeneratedPost(Chunk chunk, int worldX, int baseY, int worldZ,
                                    String assembly, SignKind kind, List<RouteLabel> labels) {
        World world = chunk.getWorld();
        int boardSpacing = kind == SignKind.ROAD ? 1 : 2;
        int boardCount = labels.size();

        // This is a real vanilla multiblock, not display entities: the footing
        // drops smooth-stone slabs, each mast block drops an iron bar, and each
        // adjacent CraftEngine board block drops its own sign item.
        ensureSmoothStoneDoubleSlab(world.getBlockAt(worldX, baseY - 1, worldZ));
        ensureVanillaIronBarPost(world.getBlockAt(worldX, baseY, worldZ));
        ensureVanillaIronBarPost(world.getBlockAt(worldX, baseY + 1, worldZ));

        // Board cells are reserved by the road plan. Clear only those exact
        // cells when they are not already the correct breakable sign blocks.
        for (int i = 0; i < boardCount; i++) {
            int boardY = baseY + 2 + i * boardSpacing;
            Block board = world.getBlockAt(worldX, boardY, worldZ);
            if (!isSignBlockOfKind(board, kind)) {
                overwriteReservedSignBlock(board, "street-name board");
            }
        }

        int alreadyPresent = 0;
        for (int i = 0; i < boardCount; i++) {
            int boardY = baseY + 2 + i * boardSpacing;
            if (isSignBlockOfKind(world.getBlockAt(worldX, boardY, worldZ), kind)) alreadyPresent++;
        }
        if (alreadyPresent == boardCount) {
            int repaired = 0;
            for (int i = 0; i < boardCount; i++) {
                int boardY = baseY + 2 + i * boardSpacing;
                Block board = world.getBlockAt(worldX, boardY, worldZ);
                RouteLabel label = labels.get(i);
                MunicipalSignAxis.Axis axis = label.axisX()
                        ? MunicipalSignAxis.Axis.X : MunicipalSignAxis.Axis.Z;
                repaired += repairStreetFaces(board, kind, axis, label.name(),
                        assembly + ":board:" + i);
            }
            return repaired;
        }

        int placed = 0;
        for (int i = 0; i < boardCount; i++) {
            RouteLabel label = labels.get(i);
            int boardY = baseY + 2 + i * boardSpacing;
            Block board = world.getBlockAt(worldX, boardY, worldZ);
            MunicipalSignAxis.Axis axis = label.axisX() ? MunicipalSignAxis.Axis.X : MunicipalSignAxis.Axis.Z;
            if (isMunicipalSignBlock(board)) {
                placed += repairStreetFaces(board, kind, axis, label.name(), assembly + ":board:" + i);
                continue;
            }
            if (placeCraftEngineSign(board.getLocation(), kind, axis, label.name(),
                    assembly + ":board:" + i)) placed++;
        }
        return placed;
    }

    private int repairStreetFaces(Block block, SignKind kind, MunicipalSignAxis.Axis axis,
                                  String routeText, String assembly) {
        if (streetFacesMatch(block, kind, axis, routeText, assembly)) return 0;
        removeLabelsForBlock(block, assembly);
        List<TextDisplay> rebuilt = spawnLabelDisplays(block.getLocation(), kind, axis, routeText, assembly);
        if (rebuilt.size() == 2) {
            this.plugin.getLogger().info("[MUNICIPAL-SIGNS] repaired both opposing text faces at "
                    + locationString(block) + ".");
            return 1;
        }
        return 0;
    }

    private boolean streetFacesMatch(Block block, SignKind kind, MunicipalSignAxis.Axis axis,
                                     String routeText, String assembly) {
        List<TextDisplay> labels = ownedLabels(block.getChunk(), assembly);
        if (labels.size() != 2) return false;
        String expectedText = streetBoardText(routeText);
        float expectedScale = streetTextScale(expectedText);
        int expectedLineWidth = streetTextLineWidth();
        float yawDelta = Math.abs(wrapDegrees(labels.get(0).getLocation().getYaw()
                - labels.get(1).getLocation().getYaw()));
        double dx = Math.abs(labels.get(0).getLocation().getX() - labels.get(1).getLocation().getX());
        double dz = Math.abs(labels.get(0).getLocation().getZ() - labels.get(1).getLocation().getZ());
        boolean textMatches = labels.stream().allMatch(label -> {
            PersistentDataContainer data = label.getPersistentDataContainer();
            return expectedText.equals(data.get(this.labelFrontTextKey, PersistentDataType.STRING))
                    && expectedText.equals(data.get(this.labelBackTextKey, PersistentDataType.STRING));
        });
        boolean appearanceMatches = labels.stream()
                .allMatch(MunicipalSignPlacer::hasTransparentShadowlessAppearance);
        boolean layoutMatches = labels.stream().allMatch(label -> {
            PersistentDataContainer data = label.getPersistentDataContainer();
            Float scale = data.get(this.labelScaleKey, PersistentDataType.FLOAT);
            Integer width = data.get(this.labelLineWidthKey, PersistentDataType.INTEGER);
            return scale != null && Math.abs(scale - expectedScale) < 0.0001f
                    && width != null && width == expectedLineWidth;
        });
        boolean oppositeFaces = Math.abs(yawDelta - 180.0f) < 1.0f && Math.max(dx, dz) >= 0.08d;
        return textMatches && appearanceMatches && layoutMatches && oppositeFaces;
    }

    private List<TextDisplay> ownedLabels(Chunk chunk, String assembly) {
        List<TextDisplay> owned = new ArrayList<>(2);
        for (Entity entity : chunk.getEntities()) {
            if (!(entity instanceof TextDisplay display)) continue;
            PersistentDataContainer data = display.getPersistentDataContainer();
            if (LABEL_OWNER_VALUE.equals(data.get(this.labelOwnerKey, PersistentDataType.STRING))
                    && assembly.equals(data.get(this.labelAssemblyKey, PersistentDataType.STRING))) {
                owned.add(display);
            }
        }
        return owned;
    }

    private void removeLabelsForBlock(Block block, String assembly) {
        for (Entity entity : block.getChunk().getEntities()) {
            PersistentDataContainer data = entity.getPersistentDataContainer();
            if (!LABEL_OWNER_VALUE.equals(data.get(this.labelOwnerKey, PersistentDataType.STRING))) continue;
            boolean sameAssembly = assembly.equals(data.get(this.labelAssemblyKey, PersistentDataType.STRING));
            boolean sameBlock = Integer.valueOf(block.getX()).equals(
                    data.get(this.labelBlockXKey, PersistentDataType.INTEGER))
                    && Integer.valueOf(block.getY()).equals(
                    data.get(this.labelBlockYKey, PersistentDataType.INTEGER))
                    && Integer.valueOf(block.getZ()).equals(
                    data.get(this.labelBlockZKey, PersistentDataType.INTEGER));
            if (sameAssembly || sameBlock) entity.remove();
        }
    }

    private void warnPlacementOnce(String key, String message) {
        if (this.warnedPlacementConditions.add(key)) {
            this.plugin.getLogger().warning("[MUNICIPAL-SIGNS] " + message);
        }
    }

    private static void applyTextDisplayAppearance(TextDisplay display) {
        // Never allow either vanilla's default panel or a fallback color panel
        // to render behind the glyphs. Alpha zero is explicit.
        display.setDefaultBackground(false);
        display.setBackgroundColor(TRANSPARENT_TEXT_BACKGROUND);
        display.setShadowed(false);
    }

    private static boolean hasTransparentShadowlessAppearance(TextDisplay display) {
        Color background = display.getBackgroundColor();
        return !display.isDefaultBackground()
                && background != null
                && background.getAlpha() == 0
                && !display.isShadowed();
    }

    private static String autoAssemblyId(World world, int chunkX, int chunkZ,
                                         int corner, int localX, int localZ, int board) {
        return world.getUID() + ":auto-sign:" + chunkX + ":" + chunkZ + ":"
                + corner + ":" + localX + ":" + localZ + ":" + board;
    }

    private List<TextDisplay> spawnLabelDisplays(Location blockLocation, SignKind kind,
                                                   MunicipalSignAxis.Axis axis, String routeText,
                                                   String assembly) {
        World world = blockLocation.getWorld();
        if (world == null) return List.of();
        Location center = blockLocation.clone().add(0.5d,
                8.125d / MODEL_UNITS_PER_BLOCK, 0.5d);
        String boardText = streetBoardText(routeText);
        float textScale = streetTextScale(boardText);
        int lineWidth = streetTextLineWidth();

        // axis X is the X-long blade: it faces north/south. axis Z faces east/west.
        double normalX = axis == MunicipalSignAxis.Axis.Z ? 1.0d : 0.0d;
        double normalZ = axis == MunicipalSignAxis.Axis.X ? -1.0d : 0.0d;
        float frontYaw = axis == MunicipalSignAxis.Axis.X ? 180.0f : -90.0f;
        float backYaw = frontYaw + 180.0f;

        List<TextDisplay> created = new ArrayList<>(2);
        try {
            created.add(spawnLabel(center.clone().add(normalX * LABEL_FACE_OFFSET, 0.0d,
                    normalZ * LABEL_FACE_OFFSET), frontYaw, boardText, assembly,
                    blockLocation, lineWidth, textScale));
            created.add(spawnLabel(center.clone().add(-normalX * LABEL_FACE_OFFSET, 0.0d,
                    -normalZ * LABEL_FACE_OFFSET), backYaw, boardText, assembly,
                    blockLocation, lineWidth, textScale));
            return created;
        } catch (RuntimeException failure) {
            for (TextDisplay label : created) label.remove();
            this.plugin.getLogger().warning("[MUNICIPAL-SIGNS] Could not create display text for "
                    + world.getName() + " " + blockLocation.getBlockX() + ","
                    + blockLocation.getBlockY() + "," + blockLocation.getBlockZ()
                    + ": " + failure.getMessage());
            return List.of();
        }
    }

    private float configuredStreetTextScale() {
        double configured = this.plugin.getConfig().getDouble(
                "generator.streetSigns.textScale", DEFAULT_STREET_TEXT_SCALE);
        // R83 used 0.30..0.90 as the valid range. Values in that legacy range
        // encoded the old undersized glyph scale, so upgrade them to the new
        // model-height-based default instead of keeping old config files tiny.
        if (configured <= 0.90d) configured = DEFAULT_STREET_TEXT_SCALE;
        return (float) Math.max(1.10d, Math.min(2.00d, configured));
    }

    /**
     * Shrink the complete bold street name to the usable face width. Wrapping
     * is disabled separately by assigning TextDisplay a 4096px line limit.
     */
    private float streetTextScale(String text) {
        double usableWidthPixels = STREET_FACE_WIDTH_MODEL_UNITS
                * (FONT_PIXELS_PER_BLOCK / MODEL_UNITS_PER_BLOCK)
                * STREET_TEXT_WIDTH_UTILIZATION;
        int estimatedWidth = Math.max(1, estimatedBoldFontWidth(text));
        double scaleToFit = usableWidthPixels / estimatedWidth;
        return (float) Math.min(configuredStreetTextScale(), scaleToFit);
    }

    private int streetTextLineWidth() {
        // TextDisplay wraps before the display transform is applied. Give it a
        // hard single-line width; the scale calculation below fits that line
        // to the physical blade face. 4096px is well beyond 96 bold glyphs.
        return STREET_TEXT_NO_WRAP_LINE_WIDTH;
    }

    /**
     * Normalize a route name to one physical line, then abbreviate only its
     * terminal road-type suffix before calculating the font scale. If it is
     * still too wide, streetTextScale shrinks the abbreviated full name.
     */
    private String streetBoardText(String value) {
        String safe = value == null ? "" : value.replace('\r', ' ')
                .replace('\n', ' ').replaceAll("\\s+", " ").trim();
        if (safe.isBlank()) safe = "ROAD";

        int separator = safe.lastIndexOf(' ');
        if (separator > 0 && separator < safe.length() - 1) {
            String suffix = safe.substring(separator + 1);
            for (String[] abbreviation : STREET_SUFFIX_ABBREVIATIONS) {
                if (suffix.equalsIgnoreCase(abbreviation[0])) {
                    safe = safe.substring(0, separator + 1) + abbreviation[1];
                    break;
                }
            }
        }
        return safe.length() > 96 ? safe.substring(0, 96) : safe;
    }

    private static int estimatedBoldFontWidth(String text) {
        int width = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            // The label component is explicitly BOLD. Include the additional
            // one-pixel bold advance rather than measuring the regular glyph.
            if (c == ' ') width += 4;
            else if ("il.,'!:;|".indexOf(c) >= 0) width += 4;
            else if ("MW@%".indexOf(c) >= 0) width += 9;
            else if (Character.isUpperCase(c) || Character.isDigit(c)) width += 8;
            else width += 7;
        }
        return width;
    }

    private TextDisplay spawnLabel(Location location, float yaw, String routeText,
                                   String assembly, Location blockLocation, int lineWidth,
                                   float scale) {
        // TextDisplay's transform pivot is the bottom-centre of the rendered text.
        // Callers pass the geometric centre of the sign face, so shift the entity
        // origin down by half one rendered line to centre the glyphs vertically.
        Location renderOrigin = location.clone().subtract(0.0d,
                DEFAULT_FONT_LINE_HEIGHT_PIXELS * (double) scale / (2.0d * FONT_PIXELS_PER_BLOCK),
                0.0d);
        TextDisplay display = renderOrigin.getWorld().spawn(renderOrigin, TextDisplay.class);
        String identicalFaceText = boundedText(routeText, "ROAD");
        display.text(Component.text(identicalFaceText)
                .color(NamedTextColor.WHITE)
                .decoration(TextDecoration.BOLD, true)
                .decoration(TextDecoration.ITALIC, false));
        display.setAlignment(TextDisplay.TextAlignment.CENTER);
        display.setLineWidth(lineWidth);
        applyTextDisplayAppearance(display);
        display.setTextOpacity((byte) 255);
        display.setSeeThrough(false);
        display.setBillboard(Display.Billboard.FIXED);
        display.setRotation(yaw, 0.0f);
        display.setTransformation(new Transformation(new Vector3f(), new Quaternionf(),
                new Vector3f(scale, scale, scale), new Quaternionf()));
        display.setPersistent(true);
        display.setGravity(false);
        display.setInvulnerable(true);
        display.setSilent(true);
        display.setViewRange(1.0f);

        PersistentDataContainer data = display.getPersistentDataContainer();
        data.set(this.labelOwnerKey, PersistentDataType.STRING, LABEL_OWNER_VALUE);
        data.set(this.labelAssemblyKey, PersistentDataType.STRING, assembly);
        data.set(this.labelBlockXKey, PersistentDataType.INTEGER, blockLocation.getBlockX());
        data.set(this.labelBlockYKey, PersistentDataType.INTEGER, blockLocation.getBlockY());
        data.set(this.labelBlockZKey, PersistentDataType.INTEGER, blockLocation.getBlockZ());
        data.set(this.labelFrontTextKey, PersistentDataType.STRING, identicalFaceText);
        data.set(this.labelBackTextKey, PersistentDataType.STRING, identicalFaceText);
        data.set(this.labelScaleKey, PersistentDataType.FLOAT, scale);
        data.set(this.labelLineWidthKey, PersistentDataType.INTEGER, lineWidth);
        return display;
    }

    private static String boundedText(String value, String fallback) {
        String safe = value == null ? "" : value.replace('\r', ' ').trim();
        if (safe.isBlank()) safe = fallback;
        String[] lines = safe.split("\n", -1);
        if (lines.length > STREET_TEXT_MAX_LINES) {
            safe = String.join("\n", java.util.Arrays.copyOf(lines, STREET_TEXT_MAX_LINES));
        }
        return safe.length() > 96 ? safe.substring(0, 96) : safe;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCraftEngineBlockPlaced(CustomBlockPlaceEvent event) {
        SignKind kind = kindFromBlockId(event.customBlock().id().toString());
        if (kind == null) return;

        ItemStack held = event.getPlayer() == null ? null
                : event.hand() != null && event.hand().name().equals("OFF_HAND")
                    ? event.getPlayer().getInventory().getItemInOffHand()
                    : event.getPlayer().getInventory().getItemInMainHand();
        String front = null;
        String back = null;
        if (held != null && held.hasItemMeta()) {
            PersistentDataContainer itemData = held.getItemMeta().getPersistentDataContainer();
            if (ITEM_OWNER_VALUE.equals(itemData.get(this.itemOwnerKey, PersistentDataType.STRING))) {
                front = itemData.get(this.itemFrontTextKey, PersistentDataType.STRING);
                back = itemData.get(this.itemBackTextKey, PersistentDataType.STRING);
            }
        }
        if (front == null || front.isBlank()) front = kind.defaultText;
        // Municipal sign boards are intentionally two-faced copies of one
        // route label. Ignore legacy/hand-authored divergent back-face values.
        back = front;

        String assembly = assemblyId(event.bukkitBlock());
        if (kind == SignKind.HIGHWAY) {
            int faceDirection = highwayDirectionFromProperties(event.blockState().getPropertiesAsString());
            if (spawnHighwayLabelDisplays(event.bukkitBlock(), faceDirection, front, assembly) != 1) {
                this.plugin.getLogger().warning("[MUNICIPAL-SIGNS] Custom highway block was placed without its front text face at "
                        + locationString(event.bukkitBlock()));
            }
            return;
        }
        MunicipalSignAxis.Axis axis = MunicipalSignAxis.fromProperties(event.blockState().getPropertiesAsString());
        if (kind == SignKind.STOP) {
            int defaultTrafficDirection = axis == MunicipalSignAxis.Axis.X
                    ? PieceOpenness.N : PieceOpenness.W;
            spawnStopLabel(event.bukkitBlock().getLocation(), defaultTrafficDirection, assembly, false);
            return;
        }
        List<TextDisplay> labels = spawnLabelDisplays(event.bukkitBlock().getLocation(), kind,
                axis, front, assembly);
        if (labels.size() != 2) {
            this.plugin.getLogger().warning("[MUNICIPAL-SIGNS] custom block placed without both text faces at "
                    + locationString(event.bukkitBlock()));
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCraftEngineBlockBroken(CustomBlockBreakEvent event) {
        SignKind kind = kindFromBlockId(event.customBlock().id().toString());
        if (kind == null) return;

        Block block = event.bukkitBlock();
        String assembly = assemblyId(block);
        LabelText label = findLabelText(block, assembly);
        boolean shouldDrop = event.dropItems();
        ItemStack replacementDrop = null;
        if (shouldDrop) {
            try {
                replacementDrop = createItem(kind, event.getPlayer(),
                        label.front() == null ? kind.defaultText : label.front(),
                        label.back() == null ? (label.front() == null ? kind.defaultText : label.front()) : label.back());
            } catch (RuntimeException failure) {
                this.plugin.getLogger().warning("[MUNICIPAL-SIGNS] Could not preserve sign label in the mined item at "
                        + locationString(block) + ": " + failure.getMessage());
            }
        }
        removeLabels(block, assembly);
        if (replacementDrop != null) {
            event.setDropItems(false);
            block.getWorld().dropItemNaturally(block.getLocation().add(0.5, 0.5, 0.5), replacementDrop);
        }
    }

    private ItemStack createItem(SignKind kind, org.bukkit.entity.Player player, String front, String back) {
        var definition = CraftEngineItems.byId(kind.itemId);
        if (definition == null) throw new IllegalStateException("CraftEngine item not loaded: " + kind.itemId);
        ItemStack item = definition.buildBukkitItem(player);
        ItemMeta meta = item.getItemMeta();
        if (meta == null) throw new IllegalStateException("CraftEngine item has no Bukkit ItemMeta: " + kind.itemId);
        PersistentDataContainer data = meta.getPersistentDataContainer();
        data.set(this.itemOwnerKey, PersistentDataType.STRING, ITEM_OWNER_VALUE);
        data.set(this.itemFrontTextKey, PersistentDataType.STRING, boundedText(front, kind.defaultText));
        data.set(this.itemBackTextKey, PersistentDataType.STRING, boundedText(back, kind.defaultText));
        item.setItemMeta(meta);
        return item;
    }

    /** Creates the CraftEngine block item given by /metrosign. */
    public ItemStack createPreviewItem(String requestedKind, org.bukkit.entity.Player player) {
        if (!this.ready) {
            throw new IllegalStateException("CraftEngine municipal sign blocks are not loaded yet.");
        }
        SignKind kind = SignKind.fromArgument(requestedKind);
        return createItem(kind, player, kind.defaultText, kind.defaultText);
    }

    private LabelText findLabelText(Block block, String assembly) {
        for (Entity entity : block.getChunk().getEntities()) {
            if (!(entity instanceof TextDisplay)) continue;
            PersistentDataContainer data = entity.getPersistentDataContainer();
            if (!belongsToBlock(data, block)) continue;
            return new LabelText(data.get(this.labelFrontTextKey, PersistentDataType.STRING),
                    data.get(this.labelBackTextKey, PersistentDataType.STRING));
        }
        return new LabelText(null, null);
    }

    private void removeLabels(Block block, String assembly) {
        for (Entity entity : block.getChunk().getEntities()) {
            PersistentDataContainer data = entity.getPersistentDataContainer();
            if (belongsToBlock(data, block)) entity.remove();
        }
    }

    private boolean belongsToBlock(PersistentDataContainer data, Block block) {
        return LABEL_OWNER_VALUE.equals(data.get(this.labelOwnerKey, PersistentDataType.STRING))
                && Integer.valueOf(block.getX()).equals(data.get(this.labelBlockXKey, PersistentDataType.INTEGER))
                && Integer.valueOf(block.getY()).equals(data.get(this.labelBlockYKey, PersistentDataType.INTEGER))
                && Integer.valueOf(block.getZ()).equals(data.get(this.labelBlockZKey, PersistentDataType.INTEGER));
    }

    private static boolean isMunicipalSignBlock(Block block) {
        var state = CraftEngineBlocks.getCustomBlockState(block);
        return state != null && kindFromBlockId(state.owner().value().id().toString()) != null;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityExplosion(EntityExplodeEvent event) {
        scheduleExplosionCleanup(event.blockList());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockExplosion(BlockExplodeEvent event) {
        scheduleExplosionCleanup(event.blockList());
    }

    private void scheduleExplosionCleanup(List<Block> affected) {
        if (!this.ready || affected == null || affected.isEmpty()) return;
        List<ExplodedSign> signs = new ArrayList<>();
        for (Block block : affected) {
            if (isMunicipalSignBlock(block)) {
                signs.add(new ExplodedSign(block.getWorld(), block.getX(), block.getY(), block.getZ()));
            }
        }
        if (signs.isEmpty()) return;
        Bukkit.getScheduler().runTask(this.plugin, () -> {
            for (ExplodedSign sign : signs) {
                World world = sign.world();
                if (!world.isChunkLoaded(sign.x() >> 4, sign.z() >> 4)) continue;
                Block block = world.getBlockAt(sign.x(), sign.y(), sign.z());
                removeLabels(block, assemblyId(world, sign.x(), sign.y(), sign.z()));
            }
        });
    }

    private static String assemblyId(Block block) {
        return assemblyId(block.getWorld(), block.getX(), block.getY(), block.getZ());
    }

    private static String assemblyId(World world, int x, int y, int z) {
        return world.getUID() + ":" + x + ":" + y + ":" + z;
    }

    private static String locationString(Block block) {
        return block.getWorld().getName() + " " + block.getX() + "," + block.getY() + "," + block.getZ();
    }

    private static SignKind kindFromBlockId(String id) {
        if (ROAD_BLOCK_ID.equals(id)) return SignKind.ROAD;
        if (STOP_BLOCK_ID.equals(id)) return SignKind.STOP;
        if (HIGHWAY_BLOCK_ID.equals(id)) return SignKind.HIGHWAY;
        return null;
    }

    private static boolean isSignBlockOfKind(Block block, SignKind kind) {
        var state = CraftEngineBlocks.getCustomBlockState(block);
        return state != null && kind.blockId.equals(state.owner().value().id().toString());
    }
    private static boolean isHighwaySignBlockFacing(Block block, Direction expected) {
        ImmutableBlockState state = CraftEngineBlocks.getCustomBlockState(block);
        if (state == null || !HIGHWAY_BLOCK_ID.equals(state.owner().value().id().toString())) {
            return false;
        }
        Property<Direction> facing = state.getProperty("facing");
        return facing != null && state.get(facing) == expected;
    }

    private enum SignKind {
        ROAD("road", "Street Name Sign", "ROAD", ROAD_BLOCK_ID, ROAD_ITEM_ID),
        STOP("stop", "Stop Sign", "STOP", STOP_BLOCK_ID, STOP_ITEM_ID),
        HIGHWAY("highway", "Highway Direction Sign", "HIGHWAY", HIGHWAY_BLOCK_ID, HIGHWAY_ITEM_ID);

        final String id;
        final String displayName;
        final String defaultText;
        final String blockId;
        final String itemId;

        SignKind(String id, String displayName, String defaultText, String blockId, String itemId) {
            this.id = id;
            this.displayName = displayName;
            this.defaultText = defaultText;
            this.blockId = blockId;
            this.itemId = itemId;
        }

        static SignKind fromArgument(String requested) {
            String normalized = requested == null ? "road" : requested.trim().toLowerCase(Locale.ROOT);
            return switch (normalized) {
                case "road", "street" -> ROAD;
                case "stop" -> STOP;
                case "highway" -> HIGHWAY;
                default -> throw new IllegalArgumentException(
                        "Unknown sign type '" + requested + "' (use road, stop or highway).");
            };
        }
    }

    private record RouteLabel(String id, String name, boolean axisX, int direction) { }
    private record SignPlan(int corner, List<RouteLabel> labels) { }

    private record PendingChunk(World world, int chunkX, int chunkZ, RoadShapes shapes, RoadType resolvedPiece) { }
    private record PendingCutoutStopSign(World world, int worldX, int worldZ,
                                         int trafficDirection, String assembly,
                                         int roadChunkX, int roadChunkZ,
                                         boolean roadChunkFinished) { }
    private record PendingLegacyStopRepair(World world, int worldX, int recordedY, int worldZ,
                                            int trafficDirection, String assembly, boolean cutoutStop) { }
    private record PendingHighwaySign(World world, int worldX, int worldY, int worldZ,
                                      int faceDirection, String text, String signStyle,
                                      boolean intersectionFacingPlacement) { }
    private record LabelText(String front, String back) { }
    private record ExplodedSign(World world, int x, int y, int z) { }
}
