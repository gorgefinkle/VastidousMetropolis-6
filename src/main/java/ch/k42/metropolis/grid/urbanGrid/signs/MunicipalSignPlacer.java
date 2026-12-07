package ch.k42.metropolis.grid.urbanGrid.signs;

import ch.k42.metropolis.grid.urbanGrid.UrbanGrid;
import ch.k42.metropolis.grid.urbanGrid.layout.RoadShapes;
import ch.k42.metropolis.grid.urbanGrid.layout.WorldLayouts;
import ch.k42.metropolis.grid.urbanGrid.enums.PieceOpenness;
import ch.k42.metropolis.grid.urbanGrid.enums.RoadType;
import ch.k42.metropolis.grid.urbanGrid.parcel.StreetParcel;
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
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Display;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Entity;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockExplodeEvent;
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
 * used. Every automatic sign is a generated post with one or more CraftEngine
 * directional sign boards.
 */
public final class MunicipalSignPlacer implements Listener {
    private static final String ITEM_OWNER_VALUE = "metropolis-craftengine-municipal-sign-item-v1";
    private static final String LABEL_OWNER_VALUE = "metropolis-craftengine-municipal-sign-label-v1";
    private static final String AUTO_POST_OWNER_VALUE = "metropolis-auto-municipal-sign-post-v1";

    private static final int[] CORNER_X = {1, 14, 14, 1};
    private static final int[] CORNER_Z = {1, 1, 14, 14};
    private static final int[][] CORNER_DIRECTIONS = {
        {PieceOpenness.N, PieceOpenness.W},
        {PieceOpenness.N, PieceOpenness.E},
        {PieceOpenness.S, PieceOpenness.E},
        {PieceOpenness.S, PieceOpenness.W}
    };

    private static final String ROAD_BLOCK_ID = "metropolis:road_sign_block";
    private static final String HIGHWAY_BLOCK_ID = "metropolis:highway_sign_block";
    private static final String ROAD_ITEM_ID = "metropolis:road_sign";
    private static final String HIGHWAY_ITEM_ID = "metropolis:highway_sign";

    private static final float TEXT_SCALE = 0.50f;
    private static final int HIGHWAY_TEXT_LINE_WIDTH = 96;
    // The uploaded street-sign Blockbench model's green panel is the cuboid
    // [7,1,-12]..[8,15,28]: 40 model units wide, 14 high, and 1 unit thick.
    // TextDisplay line width is pixel-based, so 80px at 0.5 scale occupies
    // exactly the panel's 40 model units (2.5 blocks).
    private static final double STREET_FACE_WIDTH_MODEL_UNITS = 40.0d;
    private static final double STREET_FACE_HEIGHT_MODEL_UNITS = 14.0d;
    private static final double STREET_FACE_THICKNESS_MODEL_UNITS = 1.0d;
    private static final double MODEL_UNITS_PER_BLOCK = 16.0d;
    private static final int STREET_TEXT_LINE_WIDTH =
            (int) Math.round(STREET_FACE_WIDTH_MODEL_UNITS / TEXT_SCALE);
    private static final double DEFAULT_FONT_LINE_HEIGHT_PIXELS = 9.0d;
    private static final int STREET_TEXT_MAX_LINES = (int) Math.floor(
            STREET_FACE_HEIGHT_MODEL_UNITS / (DEFAULT_FONT_LINE_HEIGHT_PIXELS * TEXT_SCALE));
    private static final double LABEL_FACE_OFFSET = 0.035d;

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
    private final NamespacedKey autoPostOwnerKey;
    private final NamespacedKey autoPostAssemblyKey;
    private final NamespacedKey autoPostPartKey;

    private final Map<String, PendingChunk> pendingChunks = new LinkedHashMap<>();
    private final Set<String> warnedPlacementConditions = ConcurrentHashMap.newKeySet();
    private boolean ready;
    private boolean reloadEventSeen;
    private boolean loadedChunkBackfillComplete;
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
        this.autoPostOwnerKey = new NamespacedKey(plugin, "municipal_auto_sign_post_owner");
        this.autoPostAssemblyKey = new NamespacedKey(plugin, "municipal_auto_sign_post_assembly");
        this.autoPostPartKey = new NamespacedKey(plugin, "municipal_auto_sign_post_part");
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        refreshCraftEngineDefinitions(false);
        scheduleCraftEngineReadinessProbe();
        plugin.getLogger().info("[MUNICIPAL-SIGNS] CraftEngine directional blocks; iron-bar sign posts are placed from the generated road-topology plan.");
    }

    public boolean isReady() {
        return this.ready;
    }

    /**
     * CraftEngine may finish its startup reload before Metropolis registers
     * CraftEngineReloadEvent. Recheck its registry until the definitions are
     * actually available, then backfill already-loaded Metropolis chunks.
     */
    private void scheduleCraftEngineReadinessProbe() {
        final org.bukkit.scheduler.BukkitTask[] task = new org.bukkit.scheduler.BukkitTask[1];
        task[0] = Bukkit.getScheduler().runTaskTimer(this.plugin, () -> {
            if (!this.plugin.isEnabled()) {
                task[0].cancel();
                return;
            }
            refreshCraftEngineDefinitions(false);
            if (this.ready && backfillLoadedMetropolisChunks()) {
                task[0].cancel();
            }
        }, 20L, 20L);
    }

    private boolean backfillLoadedMetropolisChunks() {
        if (this.loadedChunkBackfillComplete) return true;
        boolean foundWorld = false;
        for (World world : Bukkit.getWorlds()) {
            if (world.getEnvironment() != World.Environment.NORMAL
                    || this.plugin.generatorForWorld(world) == null) continue;
            RoadShapes shapes = WorldLayouts.roadShapesFor(world.getSeed());
            if (shapes == null) continue;
            foundWorld = true;
            for (Chunk chunk : world.getLoadedChunks()) {
                queueChunk(chunk, shapes);
            }
        }
        if (!foundWorld) return false;
        this.loadedChunkBackfillComplete = true;
        processPendingChunks();
        return true;
    }

    private void refreshCraftEngineDefinitions(boolean report) {
        List<String> missing = new ArrayList<>();
        String lookupFailure = null;
        try {
            if (CraftEngineBlocks.byId(Key.of(ROAD_BLOCK_ID)) == null) missing.add(ROAD_BLOCK_ID + " (block)");
            if (CraftEngineBlocks.byId(Key.of(HIGHWAY_BLOCK_ID)) == null) missing.add(HIGHWAY_BLOCK_ID + " (block)");
            if (CraftEngineItems.byId(ROAD_ITEM_ID) == null) missing.add(ROAD_ITEM_ID + " (item)");
            if (CraftEngineItems.byId(HIGHWAY_ITEM_ID) == null) missing.add(HIGHWAY_ITEM_ID + " (item)");
        } catch (RuntimeException unavailableDuringReload) {
            lookupFailure = unavailableDuringReload.getClass().getSimpleName() + ": "
                    + String.valueOf(unavailableDuringReload.getMessage());
        }
        boolean loaded = missing.isEmpty() && lookupFailure == null;
        boolean wasReady = this.ready;
        this.ready = loaded;
        if (loaded) {
            this.readinessDiagnostic = "all four CraftEngine block/item registry IDs are present";
        } else if (lookupFailure != null) {
            this.readinessDiagnostic = "registry lookup threw " + lookupFailure
                    + (missing.isEmpty() ? "" : "; also missing " + String.join(", ", missing));
        } else {
            this.readinessDiagnostic = "missing registry IDs: " + String.join(", ", missing);
        }
        if (loaded && !wasReady) {
            this.plugin.getLogger().info("[MUNICIPAL-SIGNS] CraftEngine road/highway block and item definitions are ready.");
            processPendingChunks();
            backfillLoadedMetropolisChunks();
        } else if (report && !loaded) {
            this.plugin.getLogger().severe("[MUNICIPAL-SIGNS] CraftEngine reload completed but Metropolis sign definitions are unavailable: "
                    + this.readinessDiagnostic
                    + ". Check plugins/CraftEngine/resources/metropolis_signs/ and the CraftEngine reload log.");
        }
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

    /** Called after road schematic placement and post-population for a new chunk. */
    public int populate(Chunk chunk, UrbanGrid grid) {
        if (chunk == null || grid == null || !this.plugin.isEnabled()
                || !this.plugin.getConfig().getBoolean("generator.streetSigns.enabled", true)) return 0;
        return populatePlannedChunk(chunk, grid.roadShapes());
    }

    /** Topology-only catch-up for previously generated chunks when they load. */
    public int populateLoadedChunk(Chunk chunk) {
        if (chunk == null || !this.plugin.isEnabled()
                || !this.plugin.getConfig().getBoolean("generator.streetSigns.enabled", true)
                || chunk.getWorld().getEnvironment() != World.Environment.NORMAL) return 0;
        return populatePlannedChunk(chunk, WorldLayouts.roadShapesFor(chunk.getWorld().getSeed()));
    }

    private int populatePlannedChunk(Chunk chunk, RoadShapes shapes) {
        if (chunk == null || shapes == null || !this.plugin.isEnabled()
                || !this.plugin.getConfig().getBoolean("generator.streetSigns.enabled", true)) return 0;
        if (!this.ready) {
            queueChunk(chunk, shapes);
            return 0;
        }
        return placePlannedIntersectionSignPosts(chunk, shapes);
    }

    private void queueChunk(Chunk chunk, RoadShapes shapes) {
        String key = chunk.getWorld().getUID() + ":" + chunk.getX() + ":" + chunk.getZ();
        this.pendingChunks.put(key, new PendingChunk(chunk.getWorld(), chunk.getX(), chunk.getZ(), shapes));
    }

    private void processPendingChunks() {
        if (!this.ready || this.pendingChunks.isEmpty()) return;
        List<PendingChunk> pending = new ArrayList<>(this.pendingChunks.values());
        this.pendingChunks.clear();
        for (PendingChunk request : pending) {
            if (!request.world().isChunkLoaded(request.chunkX(), request.chunkZ())) continue;
            Bukkit.getScheduler().runTaskLater(this.plugin, () -> {
                if (!this.plugin.isEnabled() || !this.ready
                        || !request.world().isChunkLoaded(request.chunkX(), request.chunkZ())) return;
                placePlannedIntersectionSignPosts(
                        request.world().getChunkAt(request.chunkX(), request.chunkZ()), request.shapes());
            }, 1L);
        }
    }

    /**
     * Builds sign posts only at positions derived from the road-shape plan.
     * This does not inspect road blocks, search for wall/fence pillars, convert
     * marker signs, or scan a chunk for placement candidates. Each sign is a
     * post assembly with its own one- or two-block-tall route boards.
     */
    private int placePlannedIntersectionSignPosts(Chunk chunk, RoadShapes shapes) {
        if (chunk == null || shapes == null || !this.ready
                || chunk.getWorld().getEnvironment() != World.Environment.NORMAL) return 0;
        int chunkX = chunk.getX();
        int chunkZ = chunk.getZ();
        RoadType piece = shapes.roadTypeAt(chunkX, chunkZ);
        if (piece == null) return 0;
        boolean highway = piece.name().startsWith("HIGHWAY_");
        boolean street = piece.name().startsWith("STREET_");
        if (!highway && !street) return 0;

        List<SignPlan> plans = signPlans(chunk.getWorld(), chunkX, chunkZ, piece, highway);
        if (plans.isEmpty()) {
            int openness = PieceOpenness.sides(piece);
            if (Integer.bitCount(openness) >= 3 || hasPerpendicularPair(openness)
                    || Integer.bitCount(openness) == 1) {
                warnPlacementOnce("missing-route-" + (highway ? "highway" : "street"),
                        "A planned " + (highway ? "highway" : "street")
                        + " junction has no route-name labels in the deterministic route index; "
                        + "no sign assembly was placed. First occurrence: chunk "
                        + chunkX + "," + chunkZ + " piece " + piece + ".");
            }
            return 0;
        }
        SignKind kind = highway ? SignKind.HIGHWAY : SignKind.ROAD;
        int baseY = StreetParcel.ROAD_SURFACE_Y + 1;
        int placed = 0;

        for (SignPlan plan : plans) {
            int localX = CORNER_X[plan.corner()];
            int localZ = CORNER_Z[plan.corner()];
            int worldX = (chunkX << 4) + localX;
            int worldZ = (chunkZ << 4) + localZ;
            String assembly = autoAssemblyId(chunk.getWorld(), chunkX, chunkZ,
                    plan.corner(), localX, localZ, -1);
            placed += ensureGeneratedPost(chunk, worldX, baseY, worldZ,
                    assembly, kind, plan.labels());
        }

        if (placed > 0) {
            this.plugin.getLogger().info("[MUNICIPAL-SIGNS] placed " + placed
                    + " planned " + (highway ? "HIGHWAY" : "ROAD")
                    + " sign board(s) on generated sign posts in chunk " + chunkX + "," + chunkZ + ".");
        }
        return placed;
    }

    private boolean placeCraftEngineSign(Location location, SignKind kind, MunicipalSignAxis.Axis axis,
                                         String front, String back, String assembly) {
        Block signBlock = location.getBlock();
        if (isMunicipalSignBlock(signBlock) || !signBlock.isPassable()) return false;
        List<TextDisplay> labels = spawnLabelDisplays(location, kind, axis, front, back, assembly);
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

    private List<SignPlan> signPlans(World world, int chunkX, int chunkZ,
                                     RoadType piece, boolean highway) {
        int open = PieceOpenness.sides(piece);
        if (Integer.bitCount(open) < 1) return List.of();
        boolean junction = Integer.bitCount(open) >= 3;
        boolean corner = hasPerpendicularPair(open);
        boolean deadEnd = Integer.bitCount(open) == 1;
        if (!junction && !corner && !deadEnd) return List.of();

        List<SignPlan> plans = new ArrayList<>();
        if (deadEnd) {
            int direction = 1 << Integer.numberOfTrailingZeros(open);
            RouteLabel label = route(world, chunkX, chunkZ, direction, highway);
            if (label != null) plans.add(new SignPlan(deadEndCorner(direction), List.of(label)));
        } else {
            for (int cornerIndex = 0; cornerIndex < CORNER_DIRECTIONS.length; cornerIndex++) {
                int[] pair = CORNER_DIRECTIONS[cornerIndex];
                if ((open & pair[0]) == 0 || (open & pair[1]) == 0) continue;
                Map<String, RouteLabel> labels = new LinkedHashMap<>();
                for (int direction : pair) {
                    RouteLabel label = route(world, chunkX, chunkZ, direction, highway);
                    if (label != null) labels.putIfAbsent(label.id(), label);
                }
                if (!labels.isEmpty()) plans.add(new SignPlan(cornerIndex, List.copyOf(labels.values())));
            }
        }
        return List.copyOf(plans);
    }

    private RouteLabel route(World world, int x, int z, int direction, boolean highway) {
        if (highway) {
            HighwayRouteNames.Route route = HighwayRouteNames.routeAt(world, x, z, directionIndex(direction));
            if (route == null) return null;
            return new RouteLabel(route.id(), route.name(),
                    direction == PieceOpenness.E || direction == PieceOpenness.W, direction);
        }
        CityStreetRouteIndex index = CityStreetRouteIndex.forChunk(world, x, z);
        if (index == null) return null;
        CityStreetRouteIndex.Route route = index.routeAt(x, z, directionIndex(direction));
        if (route == null) return null;
        return new RouteLabel(route.id(), route.name(),
                route.axis() == CityStreetRouteIndex.Axis.X, direction);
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

    private int ensureGeneratedPost(Chunk chunk, int worldX, int baseY, int worldZ,
                                    String assembly, SignKind kind, List<RouteLabel> labels) {
        World world = chunk.getWorld();
        Block support = world.getBlockAt(worldX, baseY - 1, worldZ);
        if (!support.getType().isSolid()) {
            warnPlacementOnce("missing-support", "A planned sign-post anchor has no solid support at "
                    + locationString(support) + "; the exact topology anchor was skipped.");
            return 0;
        }
        if (!world.getBlockAt(worldX, baseY, worldZ).isPassable()
                || !world.getBlockAt(worldX, baseY + 1, worldZ).isPassable()) {
            warnPlacementOnce("blocked-mast-base", "A planned sign-post anchor is obstructed at "
                    + locationString(world.getBlockAt(worldX, baseY, worldZ))
                    + "; the exact topology anchor was skipped.");
            return 0;
        }

        int boardSpacing = kind == SignKind.ROAD ? 1 : 2;
        int boardCount = labels.size();
        for (int i = 0; i < boardCount; i++) {
            int boardY = baseY + 2 + i * boardSpacing;
            Block board = world.getBlockAt(worldX, boardY, worldZ);
            if (!isMunicipalSignBlock(board) && !board.isPassable()) {
                warnPlacementOnce("blocked-board-position", "A planned sign-board position is obstructed at "
                        + locationString(board) + "; the exact topology anchor was skipped.");
                return 0;
            }
            if (boardSpacing > 1 && !isMunicipalSignBlock(board)
                    && !board.getRelative(org.bukkit.block.BlockFace.UP).isPassable()) {
                warnPlacementOnce("blocked-highway-board-clearance", "A planned highway sign-board position lacks clearance at "
                        + locationString(board) + "; the exact topology anchor was skipped.");
                return 0;
            }
        }

        int alreadyPresent = 0;
        for (int i = 0; i < boardCount; i++) {
            int boardY = baseY + 2 + i * boardSpacing;
            if (isMunicipalSignBlock(world.getBlockAt(worldX, boardY, worldZ))) alreadyPresent++;
        }
        // A fully populated sign position is already complete. Do not
        // create a new mast beneath externally placed or previously migrated
        // boards merely because the old post-display assembly is absent.
        if (alreadyPresent == boardCount) return 0;
        if (!hasAutomaticPost(chunk, assembly)) {
            spawnAutomaticPost(world, worldX, baseY, worldZ, assembly, kind, boardCount);
        }

        int placed = 0;
        for (int i = 0; i < boardCount; i++) {
            RouteLabel label = labels.get(i);
            int boardY = baseY + 2 + i * boardSpacing;
            Block board = world.getBlockAt(worldX, boardY, worldZ);
            if (isMunicipalSignBlock(board)) continue;
            MunicipalSignAxis.Axis axis = label.axisX() ? MunicipalSignAxis.Axis.X : MunicipalSignAxis.Axis.Z;
            if (placeCraftEngineSign(board.getLocation(), kind, axis, label.name(), label.name(),
                    assembly + ":board:" + i)) placed++;
        }
        return placed;
    }

    private void warnPlacementOnce(String key, String message) {
        if (this.warnedPlacementConditions.add(key)) {
            this.plugin.getLogger().warning("[MUNICIPAL-SIGNS] " + message);
        }
    }

    private boolean hasAutomaticPost(Chunk chunk, String assembly) {
        for (Entity entity : chunk.getEntities()) {
            PersistentDataContainer data = entity.getPersistentDataContainer();
            if (AUTO_POST_OWNER_VALUE.equals(data.get(this.autoPostOwnerKey, PersistentDataType.STRING))
                    && assembly.equals(data.get(this.autoPostAssemblyKey, PersistentDataType.STRING))) return true;
        }
        return false;
    }

    private void spawnAutomaticPost(World world, int x, int baseY, int z,
                                    String assembly, SignKind kind, int boardCount) {
        Location base = new Location(world, x, baseY, z);
        // Match the earlier generated iron mast/footing/clamp sign post. The
        // road post remains a display-only assembly; no schematic marker blocks
        // or physical fence/wall blocks are inserted into the road.
        int boardSpacing = kind == SignKind.ROAD ? 1 : 2;
        float mastHeight = 2.95f + Math.max(0, boardCount - 1) * boardSpacing;
        BlockDisplay footing = world.spawn(base, BlockDisplay.class);
        footing.setBlock(Material.STONE_SLAB.createBlockData());
        footing.setTransformation(new Transformation(new Vector3f(0.075f, 0f, 0.075f),
                new Quaternionf(), new Vector3f(0.85f, 0.5f, 0.85f), new Quaternionf()));
        configureAutomaticPost(footing, assembly, "post-footing");

        BlockDisplay mast = world.spawn(base, BlockDisplay.class);
        mast.setBlock(Material.IRON_BARS.createBlockData());
        mast.setTransformation(new Transformation(new Vector3f(0.42f, 0.25f, 0.42f),
                new Quaternionf(), new Vector3f(0.16f, mastHeight, 0.16f), new Quaternionf()));
        configureAutomaticPost(mast, assembly, "post-mast");

        BlockDisplay clamp = world.spawn(base, BlockDisplay.class);
        clamp.setBlock(Material.IRON_BLOCK.createBlockData());
        clamp.setTransformation(new Transformation(new Vector3f(0.25f, 0.25f + mastHeight - 0.06f, 0.25f),
                new Quaternionf(), new Vector3f(0.5f, 0.12f, 0.5f), new Quaternionf()));
        configureAutomaticPost(clamp, assembly, "post-clamp");
    }

    private void configureAutomaticPost(BlockDisplay display, String assembly, String part) {
        display.setBillboard(Display.Billboard.FIXED);
        display.setPersistent(true);
        display.setGravity(false);
        display.setInvulnerable(true);
        display.setSilent(true);
        display.setViewRange(1.0f);
        PersistentDataContainer data = display.getPersistentDataContainer();
        data.set(this.autoPostOwnerKey, PersistentDataType.STRING, AUTO_POST_OWNER_VALUE);
        data.set(this.autoPostAssemblyKey, PersistentDataType.STRING, assembly);
        data.set(this.autoPostPartKey, PersistentDataType.STRING, part);
    }

    private static String autoAssemblyId(World world, int chunkX, int chunkZ,
                                         int corner, int localX, int localZ, int board) {
        return world.getUID() + ":auto-sign:" + chunkX + ":" + chunkZ + ":"
                + corner + ":" + localX + ":" + localZ + ":" + board;
    }

    private List<TextDisplay> spawnLabelDisplays(Location blockLocation, SignKind kind,
                                                  MunicipalSignAxis.Axis axis, String front,
                                                  String back, String assembly) {
        World world = blockLocation.getWorld();
        if (world == null) return List.of();
        Location center = blockLocation.clone().add(0.5, 0.5, 0.5);
        boolean street = kind == SignKind.ROAD;
        int lineWidth = street ? STREET_TEXT_LINE_WIDTH : HIGHWAY_TEXT_LINE_WIDTH;

        double normalX = axis == MunicipalSignAxis.Axis.Z ? 1.0d : 0.0d;
        double normalZ = axis == MunicipalSignAxis.Axis.X ? (street ? -1.0d : 1.0d) : 0.0d;
        float frontYaw = axis == MunicipalSignAxis.Axis.X ? (street ? 180.0f : 0.0f) : -90.0f;
        float backYaw = frontYaw + 180.0f;

        // On the street model the source panel is not centered on the item
        // model's X origin: it spans X=7..8, while the model origin is X=8.
        // Put each text face just outside its actual panel plane. The front
        // plane is X=8; the rear plane is X=7 (one model unit behind it).
        double frontOffset = LABEL_FACE_OFFSET;
        double backOffset = LABEL_FACE_OFFSET;
        if (street) {
            backOffset += STREET_FACE_THICKNESS_MODEL_UNITS / MODEL_UNITS_PER_BLOCK;
        }

        List<TextDisplay> created = new ArrayList<>(2);
        try {
            created.add(spawnLabel(center.clone().add(normalX * frontOffset, 0.0d,
                    normalZ * frontOffset), frontYaw, front, front, back, assembly,
                    blockLocation, lineWidth));
            created.add(spawnLabel(center.clone().add(-normalX * backOffset, 0.0d,
                    -normalZ * backOffset), backYaw, back, front, back, assembly,
                    blockLocation, lineWidth));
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

    private TextDisplay spawnLabel(Location location, float yaw, String textValue, String front, String back,
                                   String assembly, Location blockLocation, int lineWidth) {
        TextDisplay display = location.getWorld().spawn(location, TextDisplay.class);
        display.text(Component.text(boundedText(textValue, "ROAD"))
                .color(NamedTextColor.WHITE)
                .decoration(TextDecoration.BOLD, true)
                .decoration(TextDecoration.ITALIC, false));
        display.setAlignment(TextDisplay.TextAlignment.CENTER);
        display.setLineWidth(lineWidth);
        display.setDefaultBackground(false);
        display.setTextOpacity((byte) 255);
        display.setShadowed(true);
        display.setSeeThrough(false);
        display.setBillboard(Display.Billboard.FIXED);
        display.setRotation(yaw, 0.0f);
        display.setTransformation(new Transformation(new Vector3f(), new Quaternionf(),
                new Vector3f(TEXT_SCALE, TEXT_SCALE, TEXT_SCALE), new Quaternionf()));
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
        data.set(this.labelFrontTextKey, PersistentDataType.STRING, boundedText(front, "ROAD"));
        data.set(this.labelBackTextKey, PersistentDataType.STRING, boundedText(back, "ROAD"));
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

        ItemStack held = event.hand().name().equals("OFF_HAND")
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
        if (back == null || back.isBlank()) back = front;

        MunicipalSignAxis.Axis axis = MunicipalSignAxis.fromProperties(event.blockState().getPropertiesAsString());
        String assembly = assemblyId(event.bukkitBlock());
        List<TextDisplay> labels = spawnLabelDisplays(event.bukkitBlock().getLocation(), kind,
                axis, front, back, assembly);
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
            if (!LABEL_OWNER_VALUE.equals(data.get(this.labelOwnerKey, PersistentDataType.STRING))
                    || !assembly.equals(data.get(this.labelAssemblyKey, PersistentDataType.STRING))) continue;
            return new LabelText(data.get(this.labelFrontTextKey, PersistentDataType.STRING),
                    data.get(this.labelBackTextKey, PersistentDataType.STRING));
        }
        return new LabelText(null, null);
    }

    private void removeLabels(Block block, String assembly) {
        for (Entity entity : block.getChunk().getEntities()) {
            PersistentDataContainer data = entity.getPersistentDataContainer();
            if (LABEL_OWNER_VALUE.equals(data.get(this.labelOwnerKey, PersistentDataType.STRING))
                    && assembly.equals(data.get(this.labelAssemblyKey, PersistentDataType.STRING))) {
                entity.remove();
            }
        }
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
        if (HIGHWAY_BLOCK_ID.equals(id)) return SignKind.HIGHWAY;
        return null;
    }

    private enum SignKind {
        ROAD("road", "Road Sign", "ROAD", ROAD_BLOCK_ID, ROAD_ITEM_ID),
        HIGHWAY("highway", "Highway Sign", "HIGHWAY", HIGHWAY_BLOCK_ID, HIGHWAY_ITEM_ID);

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
                case "highway" -> HIGHWAY;
                default -> throw new IllegalArgumentException(
                        "Unknown sign type '" + requested + "' (use road or highway).");
            };
        }
    }

    private record RouteLabel(String id, String name, boolean axisX, int direction) { }
    private record SignPlan(int corner, List<RouteLabel> labels) { }

    private record PendingChunk(World world, int chunkX, int chunkZ, RoadShapes shapes) { }
    private record LabelText(String front, String back) { }
    private record ExplodedSign(World world, int x, int y, int z) { }
}
