package ch.k42.metropolis.grid.urbanGrid.signs;

import ch.k42.metropolis.grid.urbanGrid.UrbanGrid;
import ch.k42.metropolis.grid.urbanGrid.enums.RoadType;
import ch.k42.metropolis.grid.urbanGrid.highway.HighwayNetwork;
import ch.k42.metropolis.grid.urbanGrid.highway.HighwayNetworks;
import ch.k42.metropolis.grid.urbanGrid.layout.RoadShapes;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.momirealms.craftengine.bukkit.api.CraftEngineItems;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.type.Slab;
import org.bukkit.block.data.type.TrapDoor;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Places the user's block-built, chunk-sized highway signpost and its two
 * dedicated Blockbench highway signs. Road intersections continue to be
 * handled separately by MunicipalSignPlacer / RoadParcel.
 */
public final class HighwayOverheadSignPlacer {
    private static final String ITEM_ID = "metropolis:highway_sign";
    private static final String OWNER = "metropolis_highway_signpost_v1";
    private static final float LETTER_SCALE = 0.60f;
    private static final int[] DX = {0, 1, 0, -1};
    private static final int[] DZ = {-1, 0, 1, 0};
    private static final NamespacedKey OWNER_KEY = key("highway_signpost_owner");
    private static final NamespacedKey ASSEMBLY_KEY = key("highway_signpost_assembly");
    private static final NamespacedKey SLOT_KEY = key("highway_signpost_slot");

    private HighwayOverheadSignPlacer() { }

    private static NamespacedKey key(String name) {
        Plugin plugin = Bukkit.getPluginManager().getPlugin("Metropolis");
        if (plugin == null) throw new IllegalStateException("Metropolis plugin is not registered");
        return new NamespacedKey(plugin, name);
    }

    public static int placeIfJunction(Plugin plugin, UrbanGrid grid, Chunk chunk,
                                      RoadType piece, boolean streetJoins) {
        if (plugin == null || grid == null || chunk == null || piece == null
                || !plugin.isEnabled() || !Bukkit.isPrimaryThread()) return 0;

        World world = chunk.getWorld();
        int chunkX = chunk.getX();
        int chunkZ = chunk.getZ();
        removeLegacyOverheadAssemblies(plugin, chunk);
        HighwayNetwork.Snapshot mask = HighwayNetworks.forSeed(world.getSeed())
                .snapshot(chunkX - 3, chunkZ - 3, chunkX + 3, chunkZ + 3);
        HighwayNetwork.Shape shape = HighwayNetwork.shapeAt(mask, chunkX, chunkZ);
        if (!HighwayOverheadSignPolicy.isCandidate(piece, streetJoins, shape)) return 0;

        // The HighwayParcel itself is the one incoming directional lane.
        // Keep the gantry wholly inside this 16x16 chunk; the other highway
        // lane and the adjoining RoadParcel own separate sign placements.
        HighwayOverheadSignPolicy.Axis axis =
                HighwayOverheadSignPolicy.axis(mask, chunkX, chunkZ, piece, shape);
        int incomingDirection = HighwayOverheadSignPolicy.incomingTrafficDirection(piece, axis);
        String assembly = OWNER + ":" + world.getUID() + ":" + chunkX + ":" + chunkZ + ":" + incomingDirection;

        var definition = CraftEngineItems.byId(ITEM_ID);
        if (definition == null) {
            warnOnce(plugin, "missing-highway-item",
                    "CraftEngine item " + ITEM_ID + " is not registered; highway signposts are deferred.");
            return 0;
        }

        ItemStack modelItem;
        try {
            // CraftEngine's item builder accepts a nullable player context for
            // server-created display entities.
            modelItem = definition.buildBukkitItem();
        } catch (RuntimeException failure) {
            warnOnce(plugin, "highway-item-build",
                    "Could not build the CraftEngine highway sign item: " + failure.getMessage());
            return 0;
        }
        if (modelItem == null || modelItem.getType().isAir()) {
            warnOnce(plugin, "highway-item-empty", "CraftEngine returned an empty highway sign item.");
            return 0;
        }

        removePreviousDisplays(chunk, assembly);
        placeSupport(world, chunkX, chunkZ, incomingDirection);
        List<String> labels = destinationLabels(world, grid.roadShapes(), mask,
                chunkX, chunkZ, incomingDirection, streetJoins);
        if (labels.size() != 2) return 0;

        int[] laterals = HighwaySignpostLayout.signLaterals();
        int placed = 0;
        for (int slot = 0; slot < 2; slot++) {
            HighwaySignpostLayout.LocalPosition local =
                    HighwaySignpostLayout.map(incomingDirection, laterals[slot]);
            int worldX = (chunkX << 4) + local.x();
            int worldZ = (chunkZ << 4) + local.z();
            int worldY = HighwaySignpostLayout.worldY(HighwaySignpostLayout.SIGN_ROW);
            Block mount = world.getBlockAt(worldX, worldY, worldZ);
            if (mount.getType() != Material.SMOOTH_QUARTZ) {
                plugin.getLogger().warning("[HIGHWAY-SIGNS] Expected smooth-quartz mounting block at "
                        + world.getName() + " " + worldX + "," + worldY + "," + worldZ
                        + " but found " + mount.getType() + ".");
                continue;
            }
            placeModelAndText(plugin, chunk, mount, modelItem, incomingDirection, labels.get(slot),
                    assembly, slot);
            placed++;
        }
        return placed;
    }

    /**
     * Places the driver-right half of the highway signpost in the single
     * street lane approaching a highway T. This is a highway signpost, not
     * a municipal road-name post or a duplicate two-lane gantry.
     */
    public static int placeStreetApproachHalf(Plugin plugin, UrbanGrid grid, Chunk chunk,
                                               RoadType streetPiece) {
        if (plugin == null || grid == null || chunk == null || streetPiece == null
                || !plugin.isEnabled() || !Bukkit.isPrimaryThread()
                || !streetPiece.name().startsWith("STREET_")) return 0;
        World world = chunk.getWorld();
        int chunkX = chunk.getX(), chunkZ = chunk.getZ();
        int[] bits = {
                ch.k42.metropolis.grid.urbanGrid.enums.PieceOpenness.N,
                ch.k42.metropolis.grid.urbanGrid.enums.PieceOpenness.E,
                ch.k42.metropolis.grid.urbanGrid.enums.PieceOpenness.S,
                ch.k42.metropolis.grid.urbanGrid.enums.PieceOpenness.W
        };
        int open = ch.k42.metropolis.grid.urbanGrid.enums.PieceOpenness.sides(streetPiece);
        for (int direction = 0; direction < 4; direction++) {
            if ((open & bits[direction]) == 0) continue;
            int highwayX = chunkX + DX[direction];
            int highwayZ = chunkZ + DZ[direction];
            RoadType highwayPiece = grid.networkPieceAt(highwayX, highwayZ);
            if (highwayPiece == null || !highwayPiece.name().startsWith("HIGHWAY_")
                    || !ch.k42.metropolis.grid.urbanGrid.enums.PieceOpenness.opens(
                            highwayPiece, ch.k42.metropolis.grid.urbanGrid.enums.PieceOpenness.opposite(bits[direction]))) continue;
            HighwayRouteNames.Route route = HighwayRouteNames.routeAt(
                    world, highwayX, highwayZ, (direction + 2) & 3);
            if (route == null) {
                warnOnce(plugin, "missing-road-approach-route:" + highwayX + ":" + highwayZ,
                        "No authoritative highway route name for street approach " + world.getName()
                                + " [" + chunkX + "," + chunkZ + "] toward [" + highwayX + "," + highwayZ
                                + "]; refusing to invent a destination label.");
                return 0;
            }
            var definition = CraftEngineItems.byId(ITEM_ID);
            if (definition == null) {
                warnOnce(plugin, "missing-highway-item",
                        "CraftEngine item " + ITEM_ID + " is not registered; highway approach signpost is not placed.");
                return 0;
            }
            ItemStack modelItem = definition.buildBukkitItem();
            if (modelItem == null || modelItem.getType().isAir()) return 0;
            String assembly = OWNER + ":street-approach:" + world.getUID() + ":"
                    + chunkX + ":" + chunkZ + ":" + direction;
            removePreviousDisplays(chunk, assembly);
            placeRightHalfSupport(world, chunkX, chunkZ, direction);
            HighwaySignpostLayout.LocalPosition local = HighwaySignpostLayout.map(
                    direction, HighwaySignpostLayout.rightHalfSignLateral());
            Block mount = world.getBlockAt((chunkX << 4) + local.x(),
                    HighwaySignpostLayout.worldY(HighwaySignpostLayout.SIGN_ROW),
                    (chunkZ << 4) + local.z());
            if (mount.getType() != Material.SMOOTH_QUARTZ) {
                plugin.getLogger().severe("[HIGHWAY-SIGNS] Half-signpost mount missing at "
                        + world.getName() + " " + mount.getX() + "," + mount.getY() + "," + mount.getZ()
                        + ": found " + mount.getType());
                return 0;
            }
            placeModelAndText(plugin, chunk, mount, modelItem, direction,
                    "↑ Continue on " + route.name(), assembly, 0);
            return 1;
        }
        return 0;
    }

    /**
     * R99/R100 tagged their provisional overhead panels with a dedicated
     * TextDisplay owner marker. Use only that marker to find and remove the
     * old exact geometry; never discover or erase ordinary highway lighting.
     */
    private static void removeLegacyOverheadAssemblies(Plugin plugin, Chunk chunk) {
        NamespacedKey legacyOwnerKey = new NamespacedKey(plugin, "highway_overhead_owner");
        String legacyOwner = "metropolis_highway_overhead_sign";
        World world = chunk.getWorld();
        int baseX = chunk.getX() << 4;
        int baseZ = chunk.getZ() << 4;
        for (Entity entity : chunk.getEntities()) {
            if (!(entity instanceof TextDisplay display)) continue;
            PersistentDataContainer data = display.getPersistentDataContainer();
            if (!legacyOwner.equals(data.get(legacyOwnerKey, PersistentDataType.STRING))) continue;

            float yaw = Math.abs(display.getLocation().getYaw());
            boolean northSouth = yaw < 45.0f || Math.abs(yaw - 180.0f) < 45.0f;
            if (northSouth) {
                int panelZ = display.getLocation().getBlockZ();
                int centerX = baseX + 8;
                for (int poleX : new int[]{baseX + 1, baseX + 14}) {
                    if (verticalLegacyPole(world, poleX, panelZ)) {
                        clearLegacyNorthSouth(world, poleX, centerX, panelZ);
                    }
                }
            } else {
                int panelX = display.getLocation().getBlockX();
                int centerZ = baseZ + 8;
                for (int poleZ : new int[]{baseZ + 1, baseZ + 14}) {
                    if (verticalLegacyPole(world, panelX, poleZ)) {
                        clearLegacyEastWest(world, panelX, poleZ, centerZ);
                    }
                }
            }
            entity.remove();
        }
    }

    private static boolean verticalLegacyPole(World world, int x, int z) {
        int count = 0;
        for (int y = 65; y <= 76; y++) {
            if (world.getBlockAt(x, y, z).getType() == Material.POLISHED_ANDESITE) count++;
        }
        return count >= 8;
    }

    private static void clearLegacyNorthSouth(World world, int poleX, int centerX, int panelZ) {
        clearLegacyBlock(world, poleX, 64, panelZ, Material.SMOOTH_STONE_SLAB);
        for (int y = 65; y <= 76; y++) {
            clearLegacyBlock(world, poleX, y, panelZ, Material.POLISHED_ANDESITE);
        }
        int step = Integer.compare(centerX, poleX);
        for (int x = poleX; x != centerX + step; x += step) {
            clearLegacyBlock(world, x, 76, panelZ, Material.IRON_BLOCK);
        }
        clearLegacyBlock(world, centerX, 76, panelZ, Material.SEA_LANTERN);
        for (int dx : new int[]{-3, 3}) {
            clearLegacyBlock(world, centerX + dx, 74, panelZ, Material.IRON_BARS);
            clearLegacyBlock(world, centerX + dx, 75, panelZ, Material.IRON_BARS);
        }
        for (int dx = -3; dx <= 3; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                clearLegacyBlock(world, centerX + dx, 72 + dy, panelZ,
                        Math.abs(dx) == 3 || Math.abs(dy) == 1
                                ? Material.WHITE_CONCRETE : Material.GREEN_CONCRETE);
            }
        }
    }

    private static void clearLegacyEastWest(World world, int panelX, int poleZ, int centerZ) {
        clearLegacyBlock(world, panelX, 64, poleZ, Material.SMOOTH_STONE_SLAB);
        for (int y = 65; y <= 76; y++) {
            clearLegacyBlock(world, panelX, y, poleZ, Material.POLISHED_ANDESITE);
        }
        int step = Integer.compare(centerZ, poleZ);
        for (int z = poleZ; z != centerZ + step; z += step) {
            clearLegacyBlock(world, panelX, 76, z, Material.IRON_BLOCK);
        }
        clearLegacyBlock(world, panelX, 76, centerZ, Material.SEA_LANTERN);
        for (int dz : new int[]{-3, 3}) {
            clearLegacyBlock(world, panelX, 74, centerZ + dz, Material.IRON_BARS);
            clearLegacyBlock(world, panelX, 75, centerZ + dz, Material.IRON_BARS);
        }
        for (int dz = -3; dz <= 3; dz++) {
            for (int dy = -1; dy <= 1; dy++) {
                clearLegacyBlock(world, panelX, 72 + dy, centerZ + dz,
                        Math.abs(dz) == 3 || Math.abs(dy) == 1
                                ? Material.WHITE_CONCRETE : Material.GREEN_CONCRETE);
            }
        }
    }

    private static void clearLegacyBlock(World world, int x, int y, int z, Material expected) {
        Block block = world.getBlockAt(x, y, z);
        if (block.getType() == expected) block.setType(Material.AIR, false);
    }

    private static void placeSupport(World world, int chunkX, int chunkZ, int incoming) {
        placeSupportCells(world, chunkX, chunkZ, incoming, HighwaySignpostLayout.cells());
    }

    private static void placeRightHalfSupport(World world, int chunkX, int chunkZ, int incoming) {
        placeSupportCells(world, chunkX, chunkZ, incoming, HighwaySignpostLayout.rightHalfCells());
    }

    private static void placeSupportCells(World world, int chunkX, int chunkZ, int incoming,
                                          List<HighwaySignpostLayout.Cell> cells) {
        for (HighwaySignpostLayout.Cell cell : cells) {
            HighwaySignpostLayout.LocalPosition local =
                    HighwaySignpostLayout.map(incoming, cell.lateral());
            int x = (chunkX << 4) + local.x();
            int z = (chunkZ << 4) + local.z();
            int y = HighwaySignpostLayout.worldY(cell.row());
            Block block = world.getBlockAt(x, y, z);
            switch (cell.kind()) {
                case LOWER_IRON_TRAPDOOR -> setTrapdoor(block, TrapDoor.Half.BOTTOM);
                case UPPER_IRON_TRAPDOOR -> setTrapdoor(block, TrapDoor.Half.TOP);
                case POLISHED_TUFF_WALL -> block.setType(Material.POLISHED_TUFF_WALL, false);
                case SMOOTH_QUARTZ -> block.setType(Material.SMOOTH_QUARTZ, false);
                case POLISHED_TUFF -> block.setType(Material.POLISHED_TUFF, false);
                case DOUBLE_SMOOTH_STONE_SLAB -> setDoubleSlab(block);
            }
        }
    }

    private static void setTrapdoor(Block block, TrapDoor.Half half) {
        TrapDoor data = (TrapDoor) Material.IRON_TRAPDOOR.createBlockData();
        data.setHalf(half);
        data.setFacing(BlockFace.NORTH);
        data.setOpen(false);
        data.setPowered(false);
        block.setBlockData(data, false);
    }

    private static void setDoubleSlab(Block block) {
        Slab slab = (Slab) Material.SMOOTH_STONE_SLAB.createBlockData();
        slab.setType(Slab.Type.DOUBLE);
        block.setBlockData(slab, false);
    }

    private static List<String> destinationLabels(World world, RoadShapes shapes,
                                                   HighwayNetwork.Mask mask,
                                                   int chunkX, int chunkZ, int incomingDirection,
                                                   boolean streetJoins) {
        List<String> highwayNames = new ArrayList<>();
        String streetName = null;
        for (int direction = 0; direction < 4; direction++) {
            int nx = chunkX + DX[direction];
            int nz = chunkZ + DZ[direction];

            if (mask.at(nx, nz)) {
                HighwayRouteNames.Route highway = HighwayRouteNames.routeAt(
                        world, chunkX, chunkZ, direction);
                if (highway != null && !highwayNames.contains(highway.name())) {
                    highwayNames.add(highway.name());
                }
            }

            if (streetName == null && shapes != null) {
                RoadType adjacent = shapes.roadTypeAt(nx, nz);
                if (adjacent != null && adjacent.name().startsWith("STREET_")) {
                    CityStreetRouteIndex index = CityStreetRouteIndex.forChunk(world, nx, nz);
                    CityStreetRouteIndex.Route route = index == null ? null
                            : index.routeAt(nx, nz, (direction + 2) & 3);
                    if (route == null) {
                        route = CityStreetRouteIndex.fallbackRouteAt(
                                world, nx, nz, (direction + 2) & 3);
                    }
                    if (route != null) streetName = route.name();
                }
            }
        }

        HighwayRouteNames.Route through = HighwayRouteNames.routeAt(
                world, chunkX, chunkZ, incomingDirection);
        String highwayName = through != null ? through.name()
                : (highwayNames.isEmpty() ? "Highway" : highwayNames.get(0));
        // The joining street is not a fictional left-turn highway branch.
        // Its through blade explicitly names the current route and points straight.
        String left = streetJoins ? "↑ Continue on " + highwayName : "← " + highwayName;
        String right;
        if (streetName != null) {
            right = streetName + " →";
        } else {
            String second = highwayNames.size() > 1 ? highwayNames.get(1) : highwayName;
            right = "→ " + second;
        }
        if (streetJoins && streetName == null) right = "ROAD →";
        return List.of(left, right);
    }

    private static void placeModelAndText(Plugin plugin, Chunk chunk, Block mount,
                                          ItemStack modelItem, int incomingTrafficDirection,
                                          String label, String assembly, int slot) {
        World world = mount.getWorld();
        int faceDirection = HighwayOverheadSignPolicy.facingDirection(incomingTrafficDirection);
        int faceX = DX[faceDirection];
        int faceZ = DZ[faceDirection];
        double yaw = modelYaw(faceX, faceZ);
        Quaternionf rotation = new Quaternionf().rotationY((float) yaw);

        // The converted Blockbench model's yellow face is the local +X plane
        // at X=14.75; the item-model origin is centred at X=8. Its authored
        // face centre is therefore 6.75/16 blocks from the display origin.
        // Keep the face itself flush on the mounting block's oncoming-facing
        // side; using the old 5.5/16 offset buried the visible panel by 1.25
        // model units inside the support block.
        Vector3f faceOffset = new Vector3f(0.421875f, 0.0078125f, 0.0f)
                .rotate(rotation);
        Location mountCenter = mount.getLocation().add(0.5d, 0.5d, 0.5d);
        Location faceCenter = mountCenter.clone().add(faceX * 0.5d, 0.0d, faceZ * 0.5d);
        Location modelOrigin = faceCenter.clone().subtract(
                faceOffset.x(), faceOffset.y(), faceOffset.z());

        ItemDisplay model = world.spawn(modelOrigin, ItemDisplay.class);
        model.setItemStack(modelItem.clone());
        model.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
        model.setTransformation(new Transformation(new Vector3f(), rotation,
                new Vector3f(1.0f, 1.0f, 1.0f), new Quaternionf()));
        model.setPersistent(true);
        model.setGravity(false);
        model.setInvulnerable(true);
        model.setSilent(true);
        model.setViewRange(2.0f);
        mark(model, assembly, slot);

        float frontYaw = textYaw(faceX, faceZ);
        spawnLabel(world, faceCenter.clone().add(faceX * 0.018d, 0.0d, faceZ * 0.018d),
                frontYaw, label, assembly, slot);
        spawnLabel(world, faceCenter.clone().subtract(faceX * 0.018d, 0.0d, faceZ * 0.018d),
                frontYaw + 180.0f, label, assembly, slot);
    }

    private static void spawnLabel(World world, Location faceCenter, float yaw,
                                   String value, String assembly, int slot) {
        Location origin = faceCenter.clone().subtract(
                0.0d, 9.0d * (double) LETTER_SCALE / 80.0d, 0.0d);
        TextDisplay display = world.spawn(origin, TextDisplay.class);
        display.text(Component.text(value)
                .color(NamedTextColor.WHITE)
                .decoration(TextDecoration.BOLD, true)
                .decoration(TextDecoration.ITALIC, false));
        display.setAlignment(TextDisplay.TextAlignment.CENTER);
        display.setLineWidth(4096);
        display.setTextOpacity((byte) 255);
        display.setSeeThrough(false);
        display.setBillboard(Display.Billboard.FIXED);
        display.setRotation(yaw, 0.0f);
        display.setTransformation(new Transformation(new Vector3f(), new Quaternionf(),
                new Vector3f(LETTER_SCALE, LETTER_SCALE, LETTER_SCALE), new Quaternionf()));
        display.setPersistent(true);
        display.setGravity(false);
        display.setInvulnerable(true);
        display.setSilent(true);
        display.setViewRange(2.0f);
        mark(display, assembly, slot);
    }

    private static double modelYaw(int faceX, int faceZ) {
        if (faceX > 0) return 0.0d;
        if (faceX < 0) return Math.PI;
        return faceZ > 0 ? -Math.PI / 2.0d : Math.PI / 2.0d;
    }

    private static float textYaw(int faceX, int faceZ) {
        if (faceZ > 0) return 0.0f;
        if (faceZ < 0) return 180.0f;
        return faceX > 0 ? -90.0f : 90.0f;
    }

    private static void mark(Entity entity, String assembly, int slot) {
        PersistentDataContainer data = entity.getPersistentDataContainer();
        data.set(OWNER_KEY, PersistentDataType.STRING, OWNER);
        data.set(ASSEMBLY_KEY, PersistentDataType.STRING, assembly);
        data.set(SLOT_KEY, PersistentDataType.INTEGER, slot);
    }

    private static void removePreviousDisplays(Chunk chunk, String assembly) {
        for (Entity entity : chunk.getEntities()) {
            PersistentDataContainer data = entity.getPersistentDataContainer();
            if (OWNER.equals(data.get(OWNER_KEY, PersistentDataType.STRING))
                    && assembly.equals(data.get(ASSEMBLY_KEY, PersistentDataType.STRING))) {
                entity.remove();
            }
        }
    }

    private static void warnOnce(Plugin plugin, String key, String message) {
        String fullKey = "metropolis:highway-sign:" + key;
        if (WARNED.add(fullKey)) plugin.getLogger().warning("[HIGHWAY-SIGNS] " + message);
    }

    private static final java.util.Set<String> WARNED = java.util.concurrent.ConcurrentHashMap.newKeySet();
}
