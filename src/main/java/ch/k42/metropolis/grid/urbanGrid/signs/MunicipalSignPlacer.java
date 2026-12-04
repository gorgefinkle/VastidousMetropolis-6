package ch.k42.metropolis.grid.urbanGrid.signs;

import ch.k42.metropolis.grid.urbanGrid.UrbanGrid;
import ch.k42.metropolis.grid.urbanGrid.enums.PieceOpenness;
import ch.k42.metropolis.grid.urbanGrid.enums.RoadType;
import ch.k42.metropolis.grid.urbanGrid.parcel.StreetParcel;
import ch.k42.metropolis.generator.MetropolisGenerator;
import ch.k42.metropolis.plugin.MetropolisPlugin;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Objects;
import java.util.logging.Level;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Display;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.TextDisplay;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Interaction;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Places seed-stable municipal signs after road painting. The assembly uses always-visible vanilla
 * BlockDisplays for the footing, metal mast, lime panel and iron edging, with two-sided TextDisplays.
 * It does not depend on a custom item model or on client resource-pack status. Existing terrain and
 * non-Metropolis entities are never replaced.
 */
public final class MunicipalSignPlacer implements Listener {
    private static final int[][] CORNER_DIRECTIONS = {
        {PieceOpenness.N, PieceOpenness.W}, // NW
        {PieceOpenness.N, PieceOpenness.E}, // NE
        {PieceOpenness.S, PieceOpenness.E}, // SE
        {PieceOpenness.S, PieceOpenness.W}  // SW
    };
    private static final int[] CORNER_X = {1, 14, 14, 1};
    private static final int[] CORNER_Z = {1, 1, 14, 14};
    private static final String OWNER_VALUE = "metropolis-municipal-sign-v1";

    private final MetropolisPlugin plugin;
    private final NamespacedKey ownerKey;
    private final NamespacedKey assemblyKey;
    private final NamespacedKey partKey;
    private final NamespacedKey revisionKey;
    private final NamespacedKey wingKey;
    private final NamespacedKey hitboxMigrationKey;

    public MunicipalSignPlacer(MetropolisPlugin plugin) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.ownerKey = new NamespacedKey(plugin, "municipal_sign_owner");
        this.assemblyKey = new NamespacedKey(plugin, "municipal_sign_assembly");
        this.partKey = new NamespacedKey(plugin, "municipal_sign_part");
        this.revisionKey = new NamespacedKey(plugin, "municipal_sign_revision");
        this.wingKey = new NamespacedKey(plugin, "municipal_sign_wing");
        this.hitboxMigrationKey = new NamespacedKey(plugin, "municipal_sign_hitbox_migration_v1");
        plugin.getLogger().info("[MUNICIPAL-SIGNS] enabled="
                + plugin.getConfig().getBoolean("generator.streetSigns.enabled", true)
                + " renderer=visible-vanilla-block-displays");
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        // Purge owned pre-R41 note-block carriers from already-loaded chunks before they can
        // be resent to clients. Future chunks are covered by ChunkLoadEvent below.
        for (World loadedWorld : Bukkit.getWorlds()) {
            for (Chunk loadedChunk : loadedWorld.getLoadedChunks()) {
                this.removeLegacyNoteBlockCarriers(loadedChunk);
                this.expandMunicipalSignHitboxes(loadedChunk, false);
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onMunicipalSignChunkLoad(org.bukkit.event.world.ChunkLoadEvent event) {
        // Run before the chunk is sent. This removes the old visible note-block carriers
        // immediately on upgrade, even when the chunk is not repopulated yet.
        this.removeLegacyNoteBlockCarriers(event.getChunk());
        this.expandMunicipalSignHitboxes(event.getChunk(), event.isNewChunk());

        // R44 could skip complete sign assemblies while ResourcePackManager was still
        // disabled during startup. Repair already-generated chunks on load as well as
        // placing signs in the normal post-populate path, so an upgrade fixes old terrain.
        if (!event.isNewChunk() && event.getWorld().getEnvironment() == World.Environment.NORMAL
                && this.plugin.getConfig().getBoolean("generator.streetSigns.enabled", true)) {
            Chunk loaded = event.getChunk();
            World world = event.getWorld();
            int chunkX = loaded.getX(), chunkZ = loaded.getZ();
            this.plugin.getServer().getScheduler().runTaskLater(this.plugin, () -> {
                if (!this.plugin.isEnabled() || !world.isChunkLoaded(chunkX, chunkZ)) return;
                MetropolisGenerator generator = this.plugin.generatorForWorld(world);
                if (generator == null || generator.getGridProvider() == null) return;
                var grid = generator.getGridProvider().getGrid(chunkX, chunkZ);
                if (grid instanceof UrbanGrid urban) {
                    int repaired = this.populate(loaded, urban);
                    if (repaired > 0) {
                        this.plugin.getLogger().info("[MUNICIPAL-SIGNS] repaired " + repaired
                                + " sign assembly/assemblies in existing chunk " + chunkX + "," + chunkZ);
                    }
                }
            }, 1L);
        }
    }

    /**
     * R42 expands the panel to 1.25 blocks tall. Resize existing R41 hitboxes in-place so
     * previously generated cities remain clickable without requiring a repopulate pass.
     */
    private void expandMunicipalSignHitboxes(Chunk chunk, boolean newChunk) {
        PersistentDataContainer chunkData = chunk.getPersistentDataContainer();
        Byte migrated = chunkData.get(this.hitboxMigrationKey, PersistentDataType.BYTE);
        if (migrated != null && migrated.byteValue() == 1) return;
        if (newChunk) {
            chunkData.set(this.hitboxMigrationKey, PersistentDataType.BYTE, (byte) 1);
            return;
        }
        for (Entity entity : chunk.getEntities()) {
            if (!(entity instanceof Interaction hitbox)) continue;
            PersistentDataContainer data = hitbox.getPersistentDataContainer();
            if (!OWNER_VALUE.equals(data.get(this.ownerKey, PersistentDataType.STRING))) continue;
            String part = data.get(this.partKey, PersistentDataType.STRING);
            if (part == null || !part.startsWith("board-hitbox-")) continue;
            hitbox.setInteractionWidth(0.75f);
            hitbox.setInteractionHeight(1.25f);
            hitbox.setResponsive(true);
        }
        chunkData.set(this.hitboxMigrationKey, PersistentDataType.BYTE, (byte) 1);
    }

    /**
     * Legacy carrier records are chunk PDC entries keyed by local board coordinates. Only the
     * exact owned note-blocks recorded by Metropolis are removed; player-placed note blocks stay.
     * Old text entities in the same assembly are removed too, avoiding floating text without a board.
     */
    private void removeLegacyNoteBlockCarriers(Chunk chunk) {
        var chunkData = chunk.getPersistentDataContainer();
        Set<String> legacyAssemblies = new java.util.HashSet<>();
        for (NamespacedKey key : new java.util.HashSet<>(chunkData.getKeys())) {
            String rawKey = key.getKey();
            if (!key.getNamespace().equalsIgnoreCase(this.plugin.getName())
                    || !rawKey.startsWith("signblock_x")) continue;
            String[] parts = rawKey.split("_", -1);
            if (parts.length != 4 || !parts[1].startsWith("x")
                    || !parts[2].startsWith("y") || !parts[3].startsWith("z")) continue;
            try {
                int localX = Integer.parseInt(parts[1].substring(1));
                String encodedY = parts[2].substring(1);
                int localY = Integer.parseInt(encodedY.substring(1));
                if (encodedY.charAt(0) == 'n') localY = -localY;
                else if (encodedY.charAt(0) != 'p') continue;
                int localZ = Integer.parseInt(parts[3].substring(1));
                if (localX < 0 || localX > 15 || localZ < 0 || localZ > 15) continue;
                String record = chunkData.get(key, PersistentDataType.STRING);
                if (record == null) continue;
                int separator = record.indexOf('|');
                if (separator <= 0) continue;
                String assembly = record.substring(0, separator);
                Block board = chunk.getBlock(localX, localY, localZ);
                if (!"NOTE_BLOCK".equals(board.getType().name())) continue;
                legacyAssemblies.add(assembly);
                chunkData.remove(key);
                board.setType(Material.AIR, false);
            } catch (IllegalArgumentException malformedKey) {
                // Unknown chunk PDC values are not Metropolis sign records.
            }
        }
        if (legacyAssemblies.isEmpty()) return;
        for (Entity entity : chunk.getEntities()) {
            String assembly = entity.getPersistentDataContainer()
                    .get(this.assemblyKey, PersistentDataType.STRING);
            if (OWNER_VALUE.equals(entity.getPersistentDataContainer()
                    .get(this.ownerKey, PersistentDataType.STRING))
                    && legacyAssemblies.contains(assembly)) entity.remove();
        }
        this.plugin.getLogger().info("Removed " + legacyAssemblies.size()
                + " legacy municipal sign carrier assembly/assemblies from chunk "
                + chunk.getX() + "," + chunk.getZ() + " before client delivery.");
    }

    /** Called once after the road chunk's populate and postPopulate passes have both completed. */
    public int populate(Chunk chunk, UrbanGrid grid) {
        if (chunk == null || grid == null) return 0;
        if (!this.plugin.getConfig().getBoolean("generator.streetSigns.enabled", true)) {
            return 0;
        }
        // Physical iron-chain posts and hidden display assemblies are generated even
        // while ResourcePackManager is still starting. Displays stay hidden by default
        // and are shown only to players who report SUCCESSFULLY_LOADED for the merged pack.
        World world = chunk.getWorld();
        if (world.getEnvironment() != World.Environment.NORMAL) return 0;

        int chunkX = chunk.getX(), chunkZ = chunk.getZ();
        var shapes = grid.roadShapes();
        if (shapes == null) return 0;
        RoadType piece = shapes.roadTypeAt(chunkX, chunkZ);
        if (piece == null) return 0;
        boolean highway = piece.name().startsWith("HIGHWAY_");
        boolean street = piece.name().startsWith("STREET_");
        if (!highway && !street) return 0;

        int open = PieceOpenness.sides(piece);
        if (Integer.bitCount(open) < 1) return 0;
        boolean junction = Integer.bitCount(open) >= 3;
        boolean corner = hasPerpendicularPair(open);
        boolean deadEnd = Integer.bitCount(open) == 1;
        if (!junction && !corner && !deadEnd) return 0;

        List<SignPlan> plans = new ArrayList<>();
        if (deadEnd) {
            int direction = 1 << Integer.numberOfTrailingZeros(open);
            Map<String, RouteLabel> labels = new LinkedHashMap<>();
            RouteLabel label = route(world, chunkX, chunkZ, direction, highway);
            if (label != null) labels.put(label.id, label);
            if (!labels.isEmpty()) {
                int cornerIndex = deadEndCorner(direction);
                plans.add(new SignPlan(cornerIndex, labels));
            }
        } else {
            for (int cornerIndex = 0; cornerIndex < CORNER_DIRECTIONS.length; cornerIndex++) {
                int[] pair = CORNER_DIRECTIONS[cornerIndex];
                if ((open & pair[0]) == 0 || (open & pair[1]) == 0) continue;
                Map<String, RouteLabel> labels = new LinkedHashMap<>();
                for (int direction : pair) {
                    RouteLabel label = route(world, chunkX, chunkZ, direction, highway);
                    if (label != null) labels.putIfAbsent(label.id, label);
                }
                if (!labels.isEmpty()) plans.add(new SignPlan(cornerIndex, labels));
            }
        }

        int placed = 0;
        for (SignPlan plan : plans) {
            int localX = CORNER_X[plan.corner];
            int localZ = CORNER_Z[plan.corner];
            int blockX = (chunkX << 4) + localX;
            int blockZ = (chunkZ << 4) + localZ;
            int surfaceY = findRoadSurface(chunk, localX, localZ);
            if (surfaceY == Integer.MIN_VALUE || hasExistingSignOrObstruction(world, blockX, surfaceY, blockZ))
                continue;

            String assembly = world.getUID() + ":" + (highway ? "highway" : "street") + ":"
                    + chunkX + ":" + chunkZ + ":" + plan.corner;
            if (this.ensureAssembly(chunk, assembly, blockX, surfaceY + 1, blockZ, plan.labels, highway)) placed++;
        }
        return placed;
    }

    private RouteLabel route(World world, int x, int z, int direction, boolean highway) {
        if (highway) {
            HighwayRouteNames.Route route = HighwayRouteNames.routeAt(world, x, z, directionIndex(direction));
            if (route == null) return null;
            return new RouteLabel(route.id(), route.name(), direction == PieceOpenness.E || direction == PieceOpenness.W, direction);
        }
        CityStreetRouteIndex index = CityStreetRouteIndex.forChunk(world, x, z);
        if (index == null) return null;
        CityStreetRouteIndex.Route route = index.routeAt(x, z, directionIndex(direction));
        if (route == null) return null;
        return new RouteLabel(route.id(), route.name(), route.axis() == CityStreetRouteIndex.Axis.X, direction);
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

    private static int findRoadSurface(Chunk chunk, int localX, int localZ) {
        int reference = StreetParcel.ROAD_SURFACE_Y;
        for (int y = reference + 3; y >= reference - 3; y--) {
            Block support = chunk.getBlock(localX, y, localZ);
            Block above = chunk.getBlock(localX, y + 1, localZ);
            Block above2 = chunk.getBlock(localX, y + 2, localZ);
            if (support.getType().isSolid() && above.isPassable() && above2.isPassable()) return y;
        }
        return Integer.MIN_VALUE;
    }

    private boolean hasExistingSignOrObstruction(World world, int x, int surfaceY, int z) {
        for (int y = surfaceY + 1; y <= surfaceY + 3; y++) {
            Material material = world.getBlockAt(x, y, z).getType();
            String name = material.name();
            if (name.endsWith("_SIGN") || name.endsWith("_WALL_SIGN")
                    || name.endsWith("_HANGING_SIGN") || name.endsWith("_WALL_HANGING_SIGN"))
                return true;
        }
        Location check = new Location(world, x + 0.5, surfaceY + 1.0, z + 0.5);
        for (Entity entity : world.getNearbyEntities(check, 0.30, 3.0, 0.30)) {
            if (!(entity instanceof Display) && !(entity instanceof ArmorStand)) continue;
            String owner = entity.getPersistentDataContainer().get(this.ownerKey, PersistentDataType.STRING);
            if (!OWNER_VALUE.equals(owner)) return true;
        }
        return false;
    }

    /**
     * The display-built mast must not overwrite authored blocks. Existing R45 chain
     * segments are tolerated during migration and will be covered by the new visible mast.
     */
    private boolean postSpaceClear(World world, int x, int baseY, int z) {
        Material first = world.getBlockAt(x, baseY, z).getType();
        Material second = world.getBlockAt(x, baseY + 1, z).getType();
        return (first.isAir() || first == Material.IRON_CHAIN)
                && (second.isAir() || second == Material.IRON_CHAIN);
    }

    private boolean boardDisplaysMatch(List<Entity> owned, List<RouteLabel> labels, String revision) {
        if (owned.size() != 3 + labels.size() * 15) return false;
        int footing = 0, mast = 0, clamp = 0;
        for (Entity entity : owned) {
            PersistentDataContainer data = entity.getPersistentDataContainer();
            if (!revision.equals(data.get(this.revisionKey, PersistentDataType.STRING))) return false;
            String part = data.get(this.partKey, PersistentDataType.STRING);
            if ("post-footing".equals(part) && entity instanceof BlockDisplay) footing++;
            else if ("post-mast".equals(part) && entity instanceof BlockDisplay) mast++;
            else if ("post-clamp".equals(part) && entity instanceof BlockDisplay) clamp++;
        }
        if (footing != 1 || mast != 1 || clamp != 1) return false;

        for (RouteLabel label : labels) {
            int panels = 0, frames = 0, hitboxes = 0, textFaces = 0;
            for (Entity entity : owned) {
                PersistentDataContainer data = entity.getPersistentDataContainer();
                if (!label.id.equals(data.get(this.wingKey, PersistentDataType.STRING))) continue;
                String part = data.get(this.partKey, PersistentDataType.STRING);
                if (("board-panel-" + label.id).equals(part) && entity instanceof BlockDisplay) {
                    panels++;
                } else if (part != null && part.startsWith("board-frame-" + label.id + "-")
                        && entity instanceof BlockDisplay) {
                    frames++;
                } else if (part != null && part.startsWith("board-hitbox-" + label.id + "-")
                        && entity instanceof Interaction interaction) {
                    if (!interaction.isResponsive()
                            || Math.abs(interaction.getInteractionWidth() - 0.75f) > 0.01f
                            || Math.abs(interaction.getInteractionHeight() - 1.25f) > 0.01f) return false;
                    hitboxes++;
                } else if (part != null && part.startsWith("text-" + label.id + "-face-")
                        && entity instanceof TextDisplay) {
                    textFaces++;
                }
            }
            if (panels != 1 || frames != 8 || hitboxes != 4 || textFaces != 2) return false;
        }
        return true;
    }

    private boolean ensureAssembly(Chunk chunk, String assembly, int blockX, int baseY, int blockZ,
                                   Map<String, RouteLabel> labels, boolean highway) {
        List<Entity> owned = new ArrayList<>();
        for (Entity entity : chunk.getEntities()) {
            PersistentDataContainer data = entity.getPersistentDataContainer();
            if (OWNER_VALUE.equals(data.get(this.ownerKey, PersistentDataType.STRING))
                    && assembly.equals(data.get(this.assemblyKey, PersistentDataType.STRING))) {
                owned.add(entity);
            }
        }

        World world = chunk.getWorld();
        Block sidewalk = world.getBlockAt(blockX, baseY - 1, blockZ);
        if (!sidewalk.getType().isSolid() || !this.postSpaceClear(world, blockX, baseY, blockZ)) return false;

        List<RouteLabel> orderedLabels = new ArrayList<>(labels.values());
        for (int i = 0; i < orderedLabels.size(); i++) {
            float boardCenterY = baseY + 2.5f + i * 1.5f;
            int firstBoardY = (int) Math.floor(boardCenterY - 0.625f);
            int lastBoardY = (int) Math.floor(boardCenterY + 0.625f);
            for (int boardY = firstBoardY; boardY <= lastBoardY; boardY++) {
                if (!world.getBlockAt(blockX, boardY, blockZ).isPassable()) return false;
            }
        }

        String revision = this.revisionSignature(labels, highway);
        if (this.boardDisplaysMatch(owned, orderedLabels, revision)) return false;

        List<Entity> created = new ArrayList<>();
        try {
            Location anchor = new Location(world, blockX, baseY, blockZ);
            this.spawnPostStructure(created, anchor, assembly, orderedLabels.size());
            for (int i = 0; i < orderedLabels.size(); i++) {
                RouteLabel label = orderedLabels.get(i);
                float boardCenterY = baseY + 2.5f + i * 1.5f;
                float signYaw = label.axisX ? 0f : 90f;
                this.spawnBoardAndHitboxes(created, anchor, boardCenterY, assembly, label, signYaw);
                this.spawnTextFaces(created, anchor, boardCenterY, signYaw,
                        this.layoutText(label.name), assembly, label);
            }
            for (Entity entity : created) {
                entity.getPersistentDataContainer().set(this.revisionKey, PersistentDataType.STRING, revision);
            }
            for (Entity entity : owned) entity.remove();
            return true;
        } catch (RuntimeException failure) {
            for (Entity entity : created) if (entity.isValid()) entity.remove();
            this.plugin.getLogger().log(Level.WARNING,
                    "Could not place visible municipal sign assembly " + assembly
                            + "; previous owned assembly was retained", failure);
            return false;
        }
    }

    /** Fingerprint route labels and visible vanilla-block geometry for idempotent refreshes. */
    private String revisionSignature(Map<String, RouteLabel> labels, boolean highway) {
        StringBuilder value = new StringBuilder(highway ? "highway" : "street");
        labels.values().stream().sorted(java.util.Comparator.comparing(label -> label.id))
                .forEach(label -> value.append('|').append(label.id).append('=').append(label.name));
        for (String key : List.of("font", "textColor", "textScale", "viewRange")) {
            value.append('|').append(key).append('=')
                    .append(this.plugin.getConfig().getString("generator.streetSigns." + key, ""));
        }
        value.append("|assembly=always-visible-vanilla-blockdisplay-mast-lime-panel-iron-frame-v8");
        return Integer.toUnsignedString(value.toString().hashCode(), 36);
    }

    private void spawnPostStructure(List<Entity> created, Location base, String assembly, int boardCount) {
        BlockDisplay footing = base.getWorld().spawn(base, BlockDisplay.class);
        created.add(footing);
        footing.setBlock(Material.STONE_SLAB.createBlockData());
        footing.setTransformation(new Transformation(
                new Vector3f(0.075f, 0f, 0.075f), new Quaternionf(),
                new Vector3f(0.85f, 0.5f, 0.85f), new Quaternionf()));
        this.configureDisplay(footing, assembly, "post-footing", null);

        float mastHeight = 2.95f + Math.max(0, boardCount - 1) * 1.5f;
        BlockDisplay mast = base.getWorld().spawn(base, BlockDisplay.class);
        created.add(mast);
        mast.setBlock(Material.IRON_BLOCK.createBlockData());
        mast.setTransformation(new Transformation(
                new Vector3f(0.42f, 0.25f, 0.42f), new Quaternionf(),
                new Vector3f(0.16f, mastHeight, 0.16f), new Quaternionf()));
        this.configureDisplay(mast, assembly, "post-mast", null);

        BlockDisplay clamp = base.getWorld().spawn(base, BlockDisplay.class);
        created.add(clamp);
        clamp.setBlock(Material.IRON_BLOCK.createBlockData());
        clamp.setTransformation(new Transformation(
                new Vector3f(0.25f, 0.25f + mastHeight - 0.06f, 0.25f), new Quaternionf(),
                new Vector3f(0.5f, 0.12f, 0.5f), new Quaternionf()));
        this.configureDisplay(clamp, assembly, "post-clamp", null);
    }

    private void spawnBlockDisplay(List<Entity> created, Location center, Material material,
                                   float yaw, Vector3f translation, Vector3f scale,
                                   String assembly, String part, String wing) {
        BlockDisplay display = center.getWorld().spawn(center, BlockDisplay.class);
        created.add(display);
        display.setBlock(material.createBlockData());
        display.setRotation(yaw, 0f);
        display.setTransformation(new Transformation(translation, new Quaternionf(), scale, new Quaternionf()));
        this.configureDisplay(display, assembly, part, wing);
    }

    private void spawnBoardAndHitboxes(List<Entity> created, Location anchor, float centerY,
                                       String assembly, RouteLabel label, float boardYaw) {
        TextLayout layout = this.layoutText(label.name);
        Location center = new Location(anchor.getWorld(),
                anchor.getBlockX() + 0.5, centerY, anchor.getBlockZ() + 0.5);
        float width = layout.plateWidth;
        float height = 1.25f;
        float thickness = 0.1875f;
        float frame = 0.075f;
        float frameDepth = 0.0625f;

        this.spawnBlockDisplay(created, center, Material.LIME_CONCRETE, boardYaw,
                new Vector3f(-width / 2f, -height / 2f, -thickness / 2f),
                new Vector3f(width, height, thickness), assembly, "board-panel-" + label.id, label.id);

        // A separate iron border is placed just outside each face to avoid coplanar z-fighting.
        for (int face = 0; face < 2; face++) {
            float side = face == 0 ? 1f : -1f;
            float frameCenterZ = side * (thickness / 2f + frameDepth / 2f + 0.001f);
            float frameTranslationZ = frameCenterZ - frameDepth / 2f;
            Vector3f top = new Vector3f(-width / 2f, height / 2f - frame, frameTranslationZ);
            Vector3f bottom = new Vector3f(-width / 2f, -height / 2f, frameTranslationZ);
            Vector3f left = new Vector3f(-width / 2f, -height / 2f, frameTranslationZ);
            Vector3f right = new Vector3f(width / 2f - frame, -height / 2f, frameTranslationZ);
            Vector3f horizontal = new Vector3f(width, frame, frameDepth);
            Vector3f vertical = new Vector3f(frame, height, frameDepth);
            String facePrefix = "board-frame-" + label.id + "-" + face + "-";
            this.spawnBlockDisplay(created, center, Material.IRON_BLOCK, boardYaw,
                    top, horizontal, assembly, facePrefix + "top", label.id);
            this.spawnBlockDisplay(created, center, Material.IRON_BLOCK, boardYaw,
                    bottom, horizontal, assembly, facePrefix + "bottom", label.id);
            this.spawnBlockDisplay(created, center, Material.IRON_BLOCK, boardYaw,
                    left, vertical, assembly, facePrefix + "left", label.id);
            this.spawnBlockDisplay(created, center, Material.IRON_BLOCK, boardYaw,
                    right, vertical, assembly, facePrefix + "right", label.id);
        }

        for (int i = 0; i < 4; i++) {
            float offset = (i - 1.5f) * 0.75f;
            Location hitLocation = center.clone();
            if (label.axisX) hitLocation.add(offset, 0, 0);
            else hitLocation.add(0, 0, offset);
            Interaction hitbox = hitLocation.getWorld().spawn(hitLocation, Interaction.class);
            created.add(hitbox);
            hitbox.setInteractionWidth(0.75f);
            hitbox.setInteractionHeight(height);
            hitbox.setResponsive(true);
            hitbox.setPersistent(true);
            hitbox.setVisibleByDefault(true);
            hitbox.setGravity(false);
            hitbox.setSilent(true);
            PersistentDataContainer data = hitbox.getPersistentDataContainer();
            data.set(this.ownerKey, PersistentDataType.STRING, OWNER_VALUE);
            data.set(this.assemblyKey, PersistentDataType.STRING, assembly);
            data.set(this.partKey, PersistentDataType.STRING, "board-hitbox-" + label.id + "-" + i);
            data.set(this.wingKey, PersistentDataType.STRING, label.id);
        }
    }

    private void spawnTextFaces(List<Entity> created, Location anchor, float centerY, float yaw,
                                TextLayout layout, String assembly, RouteLabel label) {
        String[] lines = layout.text.split("\\n", -1);
        int maxWidth = 1;
        for (String line : lines) maxWidth = Math.max(maxWidth, measurePixels(line));
        float scale = 0.86f;

        String configuredColor = this.plugin.getConfig().getString("generator.streetSigns.textColor", "#FFFFFF");
        TextColor color = TextColor.fromHexString(configuredColor == null ? "#FFFFFF" : configuredColor);
        if (color == null) color = TextColor.color(0xFFFFFF);
        String configuredFont = this.plugin.getConfig().getString("generator.streetSigns.font", "minecraft:default");
        Key font;
        try {
            font = Key.key(configuredFont == null || configuredFont.isBlank() ? "minecraft:default" : configuredFont);
        } catch (IllegalArgumentException invalidFont) {
            font = Key.key("minecraft:default");
        }
        Component component = Component.text(layout.text).color(color).font(font);

        float normalOffset = 0.1875f / 2f + 0.012f; // outside the vanilla lime-concrete panel face
        float normalX = -(float) Math.sin(Math.toRadians(yaw));
        float normalZ = (float) Math.cos(Math.toRadians(yaw));
        for (int face = 0; face < 2; face++) {
            float side = face == 0 ? 1f : -1f;
            float faceYaw = yaw + (face == 0 ? 0f : 180f);
            Location position = new Location(anchor.getWorld(),
                    anchor.getX() + 0.5 + normalX * normalOffset * side,
                    centerY,
                    anchor.getZ() + 0.5 + normalZ * normalOffset * side);
            TextDisplay textDisplay = anchor.getWorld().spawn(position, TextDisplay.class);
            created.add(textDisplay);
            textDisplay.text(component);
            textDisplay.setAlignment(TextDisplay.TextAlignment.CENTER);
            textDisplay.setLineWidth(56);
            textDisplay.setDefaultBackground(false);
            textDisplay.setTextOpacity((byte) 255);
            textDisplay.setShadowed(true);
            textDisplay.setSeeThrough(false);
            textDisplay.setBillboard(Display.Billboard.FIXED);
            textDisplay.setRotation(faceYaw, 0f);
            textDisplay.setTransformation(new Transformation(
                    new Vector3f(), new Quaternionf(), new Vector3f(scale, scale, scale), new Quaternionf()));
            this.configureDisplay(textDisplay, assembly, "text-" + label.id + "-face-" + face, label.id);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onMunicipalSignWingInteract(PlayerInteractEntityEvent event) {
        Entity clicked = event.getRightClicked();
        if (clicked instanceof Interaction && this.isOwnedSignHitbox(clicked)) {
            // A board is a finished sign, not an item stand the player can manipulate.
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onMunicipalSignWingAttack(PrePlayerAttackEntityEvent event) {
        Entity target = event.getAttacked();
        if (!(target instanceof Interaction) || !this.isOwnedSignHitbox(target)) return;
        // Interaction entities record attacks rather than behaving like damageable blocks.
        // Cancel before vanilla attack audio/damage logic and remove just this board wing.
        event.setCancelled(true);
        this.removeOwnedSignWing(target);
    }

    private boolean isOwnedSignHitbox(Entity entity) {
        PersistentDataContainer data = entity.getPersistentDataContainer();
        String part = data.get(this.partKey, PersistentDataType.STRING);
        return OWNER_VALUE.equals(data.get(this.ownerKey, PersistentDataType.STRING))
                && part != null && part.startsWith("board-hitbox-");
    }

    private void removeOwnedSignWing(Entity hitbox) {
        PersistentDataContainer data = hitbox.getPersistentDataContainer();
        String assembly = data.get(this.assemblyKey, PersistentDataType.STRING);
        String wing = data.get(this.wingKey, PersistentDataType.STRING);
        if (assembly == null || wing == null) return;
        World world = hitbox.getWorld();
        int chunkX = hitbox.getLocation().getBlockX() >> 4;
        int chunkZ = hitbox.getLocation().getBlockZ() >> 4;
        this.plugin.getServer().getScheduler().runTask(this.plugin, () -> {
            if (!world.isChunkLoaded(chunkX, chunkZ)) return;
            for (Entity entity : world.getChunkAt(chunkX, chunkZ).getEntities()) {
                PersistentDataContainer entityData = entity.getPersistentDataContainer();
                if (OWNER_VALUE.equals(entityData.get(this.ownerKey, PersistentDataType.STRING))
                        && assembly.equals(entityData.get(this.assemblyKey, PersistentDataType.STRING))
                        && wing.equals(entityData.get(this.wingKey, PersistentDataType.STRING))) entity.remove();
            }
        });
    }

    private void configureDisplay(Display display, String assembly, String part, String wing) {
        display.setBillboard(Display.Billboard.FIXED);
        display.setPersistent(true);
        display.setVisibleByDefault(true);
        display.setGravity(false);
        display.setInvulnerable(true);
        display.setSilent(true);
        display.setViewRange((float) this.configDouble("viewRange", 1.0, 0.3, 3.0));
        PersistentDataContainer data = display.getPersistentDataContainer();
        data.set(this.ownerKey, PersistentDataType.STRING, OWNER_VALUE);
        data.set(this.assemblyKey, PersistentDataType.STRING, assembly);
        data.set(this.partKey, PersistentDataType.STRING, part);
        if (wing != null) data.set(this.wingKey, PersistentDataType.STRING, wing);
    }

    private TextLayout layoutText(String value) {
        return new TextLayout(abbreviateForBoard(value), 3.0f, 0.50f, 0.125f, false);
    }

    private static String abbreviateForBoard(String value) {
        String cleaned = value == null ? "" : value.trim().replace('\n', ' ').replace('\r', ' ')
                .toUpperCase(java.util.Locale.ROOT);
        if (cleaned.isEmpty()) cleaned = "UNNAMED ROAD";
        String[] words = cleaned.split("\\s+");
        String suffix = words.length > 1 ? words[words.length - 1] : "";
        suffix = switch (suffix) {
            case "STREET" -> "ST";
            case "AVENUE" -> "AVE";
            case "ROAD" -> "RD";
            case "BOULEVARD", "PARKWAY", "EXPRESSWAY", "BELTWAY" -> "BLVD";
            case "DRIVE" -> "DR";
            case "LANE" -> "LN";
            case "WAY" -> "WAY";
            case "COURT", "PLACE" -> "CT";
            case "HIGHWAY", "ROUTE" -> "HWY";
            default -> suffix;
        };
        String root = words[0];
        if (root.length() > 4) root = root.substring(0, 4);
        String rendered = suffix.isEmpty() ? root : root + " " + suffix;
        while (measurePixels(rendered) > 51 && root.length() > 2) {
            root = root.substring(0, root.length() - 1);
            rendered = suffix.isEmpty() ? root : root + " " + suffix;
        }
        return rendered;
    }

    private static String[] splitAtBestSpace(String text) {
        String[] words = text.split("\\s+");
        if (words.length < 2) return new String[]{text, ""};
        String bestA = words[0], bestB = String.join(" ", java.util.Arrays.copyOfRange(words, 1, words.length));
        int bestDifference = Math.abs(measurePixels(bestA) - measurePixels(bestB));
        StringBuilder left = new StringBuilder();
        for (int i = 1; i < words.length; i++) {
            if (i > 1) left.append(' ');
            left.append(words[i - 1]);
            String a = left.toString();
            String b = String.join(" ", java.util.Arrays.copyOfRange(words, i, words.length));
            int difference = Math.abs(measurePixels(a) - measurePixels(b));
            if (difference < bestDifference) {
                bestDifference = difference;
                bestA = a;
                bestB = b;
            }
        }
        return new String[]{bestA, bestB};
    }

    private static int measurePixels(String text) {
        int width = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == ' ') width += 4;
            else if ("ilI!|.,':;".indexOf(c) >= 0) width += 2;
            else if ("frt()[]{}-".indexOf(c) >= 0) width += 4;
            else if ("MW@%&".indexOf(c) >= 0) width += 7;
            else width += 5;
            if (i + 1 < text.length()) width += 1;
        }
        return width;
    }

    private static final class TextLayout {
        final String text;
        final float plateWidth;
        final float plateHeight;
        final float plateThickness;
        final boolean multiline;
        TextLayout(String text, float plateWidth, float plateHeight, float plateThickness, boolean multiline) {
            this.text = text;
            this.plateWidth = plateWidth;
            this.plateHeight = plateHeight;
            this.plateThickness = plateThickness;
            this.multiline = multiline;
        }
    }

    private static final class RouteLabel {
        final String id;
        final String name;
        final boolean axisX;
        final int direction;
        RouteLabel(String id, String name, boolean axisX, int direction) {
            this.id = id;
            this.name = name;
            this.axisX = axisX;
            this.direction = direction;
        }
    }

    private static final class SignPlan {
        final int corner;
        final Map<String, RouteLabel> labels;
        SignPlan(int corner, Map<String, RouteLabel> labels) {
            this.corner = corner;
            this.labels = labels;
        }
    }

    private double configDouble(String key, double fallback, double min, double max) {
        double value = this.plugin.getConfig().getDouble("generator.streetSigns." + key, fallback);
        return !Double.isFinite(value) ? fallback : Math.max(min, Math.min(max, value));
    }
}
