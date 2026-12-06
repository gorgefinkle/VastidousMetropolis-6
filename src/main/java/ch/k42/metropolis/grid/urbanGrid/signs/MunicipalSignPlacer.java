package ch.k42.metropolis.grid.urbanGrid.signs;

import ch.k42.metropolis.grid.urbanGrid.UrbanGrid;
import ch.k42.metropolis.plugin.MetropolisPlugin;
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Sign;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;
import org.bukkit.block.data.Rotatable;
import org.bukkit.block.sign.Side;
import org.bukkit.block.sign.SignSide;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Converts deliberately marked vanilla schematic signs into visible municipal sign assemblies.
 * Source signs are temporary flags; they are removed after their text and axis are transferred.
 *
 * /metrosign gives a tagged BARRIER stack as a command-only placement token. The event is
 * cancelled before a barrier is placed. The resulting sign is made from persistent vanilla
 * BlockDisplay/TextDisplay entities with invisible Interaction hitboxes. It has no Survival
 * item, recipe, or drop, but can be punched away.
 *
 * Sign panels are constrained to exactly two rotations: X-axis (0 degrees) or Z-axis (90 degrees).
 * No vanilla sign, log, piston, head, or command-block material is repurposed.
 */
public final class MunicipalSignPlacer implements Listener {
    private static final String ROAD_MARKER = "METRO_SIGN_ROAD_V1";
    private static final String HIGHWAY_MARKER = "METRO_SIGN_HIGHWAY_V1";
    private static final String OWNER_VALUE = "metropolis-virtual-municipal-sign-v1";
    private static final String LEGACY_OWNER_VALUE = "metropolis-physical-sign-block-v1";
    private static final Material PLACEMENT_TOKEN = Material.BARRIER;

    private static final float BOARD_WIDTH = 3.0f;
    private static final float BOARD_HEIGHT = 1.25f;
    private static final float BOARD_THICKNESS = 0.1875f;
    private static final float FRAME = 0.075f;
    private static final float FRAME_DEPTH = 0.0625f;
    private static final float FLOOR_BOARD_CENTER = 2.5f;

    private final MetropolisPlugin plugin;
    private final NamespacedKey ownerKey;
    private final NamespacedKey assemblyKey;
    private final NamespacedKey partKey;
    private final NamespacedKey kindKey;
    private final NamespacedKey axisKey;
    private final NamespacedKey supportXKey;
    private final NamespacedKey supportYKey;
    private final NamespacedKey supportZKey;
    private final NamespacedKey legacyOwnerKey;
    private final NamespacedKey legacyKindKey;

    public MunicipalSignPlacer(MetropolisPlugin plugin) {
        this.plugin = plugin;
        this.ownerKey = new NamespacedKey(plugin, "municipal_virtual_sign_owner");
        this.assemblyKey = new NamespacedKey(plugin, "municipal_virtual_sign_assembly");
        this.partKey = new NamespacedKey(plugin, "municipal_virtual_sign_part");
        this.kindKey = new NamespacedKey(plugin, "municipal_virtual_sign_kind");
        this.axisKey = new NamespacedKey(plugin, "municipal_virtual_sign_axis");
        this.supportXKey = new NamespacedKey(plugin, "municipal_virtual_sign_support_x");
        this.supportYKey = new NamespacedKey(plugin, "municipal_virtual_sign_support_y");
        this.supportZKey = new NamespacedKey(plugin, "municipal_virtual_sign_support_z");
        this.legacyOwnerKey = new NamespacedKey(plugin, "municipal_sign_block_owner");
        this.legacyKindKey = new NamespacedKey(plugin, "municipal_sign_block_type");
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        plugin.getLogger().info("[MUNICIPAL-SIGNS] vanilla display renderer; schematic sign flags; X/Z-only axis; command-only barrier token");
    }

    /** Called after the urban parcel has completed population; only explicit marker signs convert. */
    public int populate(Chunk chunk, UrbanGrid ignoredGrid) {
        return replaceMarkedSigns(chunk);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onExistingChunkLoad(ChunkLoadEvent event) {
        if (event.isNewChunk() || this.plugin.generatorForWorld(event.getWorld()) == null) return;
        World world = event.getWorld();
        int x = event.getChunk().getX();
        int z = event.getChunk().getZ();
        Bukkit.getScheduler().runTaskLater(this.plugin, () -> {
            if (this.plugin.isEnabled() && world.isChunkLoaded(x, z)) {
                replaceMarkedSigns(world.getChunkAt(x, z));
            }
        }, 1L);
    }

    private int replaceMarkedSigns(Chunk chunk) {
        if (chunk == null || !this.plugin.isEnabled()) return 0;
        int converted = 0;
        World world = chunk.getWorld();
        for (int localX = 0; localX < 16; localX++) {
            for (int localZ = 0; localZ < 16; localZ++) {
                for (int y = world.getMinHeight(); y < world.getMaxHeight(); y++) {
                    Block markerBlock = chunk.getBlock(localX, y, localZ);
                    if (!isSupportedSignMaterial(markerBlock.getType())
                            || !(markerBlock.getState() instanceof Sign marker)) continue;

                    SignKind kind = markerKind(marker);
                    boolean legacyPhysicalSign = false;
                    if (kind == null) {
                        kind = legacyKind(marker);
                        legacyPhysicalSign = kind != null;
                    }
                    if (kind == null) continue;

                    MunicipalSignAxis.Axis axis = MunicipalSignAxis.fromFacing(signFacing(markerBlock.getBlockData()));
                    boolean includePost = !legacyPhysicalSign
                            && !markerBlock.getType().name().endsWith("_WALL_SIGN");
                    String front = readSide(marker.getSide(Side.FRONT), !legacyPhysicalSign);
                    String back = readSide(marker.getSide(Side.BACK), false);
                    if (front.isBlank()) front = kind.defaultText;
                    if (back.isBlank()) back = front;

                    Block support = supportForMarker(markerBlock, includePost);
                    String assembly = "schematic:" + world.getUID() + ":"
                            + markerBlock.getX() + ":" + markerBlock.getY() + ":" + markerBlock.getZ();

                    if (!hasOwnedAssembly(world, markerBlock.getLocation(), assembly)) {
                        if (!spawnAssembly(markerBlock.getLocation(), support.getLocation(), assembly,
                                kind, axis, front, back, includePost)) {
                            plugin.getLogger().warning("Could not convert sign flag at " + world.getName()
                                    + " " + markerBlock.getX() + "," + markerBlock.getY() + "," + markerBlock.getZ()
                                    + "; marker retained for retry.");
                            continue;
                        }
                    }
                    markerBlock.setType(Material.AIR, false);
                    converted++;
                }
            }
        }
        if (converted > 0) {
            plugin.getLogger().info("[MUNICIPAL-SIGNS] converted " + converted + " sign marker(s) in chunk "
                    + chunk.getX() + "," + chunk.getZ());
        }
        return converted;
    }

    private static boolean isSupportedSignMaterial(Material material) {
        String name = material.name();
        return !name.contains("HANGING_SIGN")
                && (name.endsWith("_SIGN") || name.endsWith("_WALL_SIGN"));
    }

    private static BlockFace signFacing(BlockData data) {
        if (data instanceof Directional directional) return directional.getFacing();
        if (data instanceof Rotatable rotatable) return rotatable.getRotation();
        return BlockFace.SOUTH;
    }

    private static Block supportForMarker(Block marker, boolean includePost) {
        if (includePost) return marker.getRelative(BlockFace.DOWN);
        BlockData data = marker.getBlockData();
        if (data instanceof Directional directional) {
            return marker.getRelative(directional.getFacing().getOppositeFace());
        }
        return marker.getRelative(BlockFace.DOWN);
    }

    private static SignKind markerKind(Sign sign) {
        String marker = PlainTextComponentSerializer.plainText()
                .serialize(sign.getSide(Side.FRONT).line(0)).trim().toUpperCase(Locale.ROOT);
        return switch (marker) {
            case ROAD_MARKER -> SignKind.ROAD;
            case HIGHWAY_MARKER -> SignKind.HIGHWAY;
            default -> null;
        };
    }

    private SignKind legacyKind(Sign sign) {
        PersistentDataContainer data = sign.getPersistentDataContainer();
        if (!LEGACY_OWNER_VALUE.equals(data.get(this.legacyOwnerKey, PersistentDataType.STRING))) return null;
        String kind = data.get(this.legacyKindKey, PersistentDataType.STRING);
        if ("road".equalsIgnoreCase(kind)) return SignKind.ROAD;
        if ("highway".equalsIgnoreCase(kind)) return SignKind.HIGHWAY;
        return null;
    }

    private static String readSide(SignSide side, boolean skipMarkerLine) {
        List<String> lines = new ArrayList<>();
        for (int i = skipMarkerLine ? 1 : 0; i < 4; i++) {
            String text = PlainTextComponentSerializer.plainText().serialize(side.line(i)).trim();
            if (!text.isEmpty()) lines.add(text);
        }
        return String.join("\n", lines);
    }

    private boolean hasOwnedAssembly(World world, Location markerLocation, String assembly) {
        Location center = markerLocation.clone().add(0.5, 0.5, 0.5);
        for (Entity entity : world.getNearbyEntities(center, 4.0, 4.0, 4.0)) {
            PersistentDataContainer data = entity.getPersistentDataContainer();
            if (OWNER_VALUE.equals(data.get(this.ownerKey, PersistentDataType.STRING))
                    && assembly.equals(data.get(this.assemblyKey, PersistentDataType.STRING))) return true;
        }
        return false;
    }

    private boolean spawnAssembly(Location base, Location support, String assembly, SignKind kind,
                                  MunicipalSignAxis.Axis axis, String front, String back, boolean includePost) {
        List<Entity> created = new ArrayList<>();
        try {
            World world = base.getWorld();
            if (world == null) return false;
            float yaw = MunicipalSignAxis.yaw(axis);
            float centerY = (float) base.getY() + (includePost ? FLOOR_BOARD_CENTER : 0.5f);
            Location center = new Location(world, base.getBlockX() + 0.5, centerY, base.getBlockZ() + 0.5);

            if (includePost) spawnPost(created, base, assembly);
            spawnPanel(created, center, assembly, kind, yaw);
            spawnTextFaces(created, center, assembly, yaw, front, back);
            spawnHitboxes(created, center, assembly, axis);

            for (Entity entity : created) {
                PersistentDataContainer data = entity.getPersistentDataContainer();
                data.set(this.supportXKey, PersistentDataType.INTEGER, support.getBlockX());
                data.set(this.supportYKey, PersistentDataType.INTEGER, support.getBlockY());
                data.set(this.supportZKey, PersistentDataType.INTEGER, support.getBlockZ());
            }
            return true;
        } catch (RuntimeException failure) {
            for (Entity entity : created) if (entity.isValid()) entity.remove();
            plugin.getLogger().warning("Could not create municipal sign assembly " + assembly + ": " + failure);
            return false;
        }
    }

    private void spawnPost(List<Entity> created, Location base, String assembly) {
        BlockDisplay footing = base.getWorld().spawn(base, BlockDisplay.class);
        created.add(footing);
        footing.setBlock(Material.STONE_SLAB.createBlockData());
        footing.setTransformation(new Transformation(new Vector3f(0.075f, 0f, 0.075f), new Quaternionf(),
                new Vector3f(0.85f, 0.5f, 0.85f), new Quaternionf()));
        configureDisplay(footing, assembly, "post-footing");

        BlockDisplay mast = base.getWorld().spawn(base, BlockDisplay.class);
        created.add(mast);
        mast.setBlock(Material.IRON_BLOCK.createBlockData());
        mast.setTransformation(new Transformation(new Vector3f(0.42f, 0.25f, 0.42f), new Quaternionf(),
                new Vector3f(0.16f, 2.75f, 0.16f), new Quaternionf()));
        configureDisplay(mast, assembly, "post-mast");

        BlockDisplay clamp = base.getWorld().spawn(base, BlockDisplay.class);
        created.add(clamp);
        clamp.setBlock(Material.IRON_BLOCK.createBlockData());
        clamp.setTransformation(new Transformation(new Vector3f(0.25f, FLOOR_BOARD_CENTER - 0.08f, 0.25f), new Quaternionf(),
                new Vector3f(0.5f, 0.12f, 0.5f), new Quaternionf()));
        configureDisplay(clamp, assembly, "post-clamp");
    }

    private void spawnPanel(List<Entity> created, Location center, String assembly, SignKind kind, float yaw) {
        float width = BOARD_WIDTH, height = BOARD_HEIGHT, thickness = BOARD_THICKNESS;
        float frameZ = FRAME_DEPTH;
        Material face = kind == SignKind.ROAD ? Material.LIME_CONCRETE : Material.YELLOW_CONCRETE;

        spawnBlockPiece(created, center, face, yaw,
                new Vector3f(-width / 2f, -height / 2f, -thickness / 2f),
                new Vector3f(width, height, thickness), assembly, "panel-face");

        for (int sideIndex = 0; sideIndex < 2; sideIndex++) {
            float side = sideIndex == 0 ? 1f : -1f;
            float z = side * (thickness / 2f + frameZ / 2f + 0.001f) - frameZ / 2f;
            String prefix = "frame-" + sideIndex + "-";
            Vector3f horizontal = new Vector3f(width, FRAME, frameZ);
            Vector3f vertical = new Vector3f(FRAME, height, frameZ);
            spawnBlockPiece(created, center, Material.IRON_BLOCK, yaw,
                    new Vector3f(-width / 2f, height / 2f - FRAME, z), horizontal, assembly, prefix + "top");
            spawnBlockPiece(created, center, Material.IRON_BLOCK, yaw,
                    new Vector3f(-width / 2f, -height / 2f, z), horizontal, assembly, prefix + "bottom");
            spawnBlockPiece(created, center, Material.IRON_BLOCK, yaw,
                    new Vector3f(-width / 2f, -height / 2f, z), vertical, assembly, prefix + "left");
            spawnBlockPiece(created, center, Material.IRON_BLOCK, yaw,
                    new Vector3f(width / 2f - FRAME, -height / 2f, z), vertical, assembly, prefix + "right");
        }
    }

    private void spawnBlockPiece(List<Entity> created, Location center, Material material, float yaw,
                                 Vector3f translation, Vector3f scale, String assembly, String part) {
        BlockDisplay display = center.getWorld().spawn(center, BlockDisplay.class);
        created.add(display);
        display.setBlock(material.createBlockData());
        display.setRotation(yaw, 0f);
        display.setTransformation(new Transformation(translation, new Quaternionf(), scale, new Quaternionf()));
        configureDisplay(display, assembly, part);
    }

    private void spawnTextFaces(List<Entity> created, Location center, String assembly,
                                float yaw, String front, String back) {
        float normalX = -(float) Math.sin(Math.toRadians(yaw));
        float normalZ = (float) Math.cos(Math.toRadians(yaw));
        float offset = BOARD_THICKNESS / 2f + 0.012f;
        String safeFront = boundedText(front, "ROAD");
        String[] values = {safeFront, boundedText(back, safeFront)};

        for (int side = 0; side < 2; side++) {
            float sign = side == 0 ? 1f : -1f;
            float faceYaw = yaw + (side == 0 ? 0f : 180f);
            Location position = center.clone().add(normalX * offset * sign, 0, normalZ * offset * sign);
            TextDisplay text = center.getWorld().spawn(position, TextDisplay.class);
            created.add(text);
            text.text(Component.text(values[side]).color(NamedTextColor.WHITE)
                    .decoration(TextDecoration.BOLD, true).decoration(TextDecoration.ITALIC, false));
            text.setAlignment(TextDisplay.TextAlignment.CENTER);
            text.setLineWidth(72);
            text.setDefaultBackground(false);
            text.setTextOpacity((byte) 255);
            text.setShadowed(true);
            text.setSeeThrough(false);
            text.setBillboard(Display.Billboard.FIXED);
            text.setRotation(faceYaw, 0f);
            text.setTransformation(new Transformation(new Vector3f(), new Quaternionf(),
                    new Vector3f(0.66f, 0.66f, 0.66f), new Quaternionf()));
            configureDisplay(text, assembly, "panel-text-" + side);
        }
    }

    private static String boundedText(String value, String fallback) {
        String text = value == null ? "" : value.trim().replace('\r', ' ');
        if (text.isBlank()) text = fallback;
        String[] lines = text.split("\n", -1);
        if (lines.length > 3) text = String.join("\n", lines[0], lines[1], lines[2]);
        return text.length() > 72 ? text.substring(0, 72) : text;
    }

    private void spawnHitboxes(List<Entity> created, Location center, String assembly,
                               MunicipalSignAxis.Axis axis) {
        for (int i = 0; i < 4; i++) {
            float offset = (i - 1.5f) * 0.75f;
            Location location = center.clone();
            if (axis == MunicipalSignAxis.Axis.X) {
                location.add(offset, 0, 0);
            } else if (axis == MunicipalSignAxis.Axis.Z) {
                location.add(0, 0, offset);
            } else {
                throw new IllegalStateException("Unsupported municipal sign axis: " + axis);
            }

            Interaction hitbox = location.getWorld().spawn(location, Interaction.class);
            created.add(hitbox);
            hitbox.setInteractionWidth(0.75f);
            hitbox.setInteractionHeight(BOARD_HEIGHT);
            hitbox.setResponsive(true);
            hitbox.setPersistent(true);
            hitbox.setGravity(false);
            hitbox.setSilent(true);
            configureEntity(hitbox, assembly, "sign-hitbox-" + i);
        }
    }

    private void configureDisplay(Display display, String assembly, String part) {
        display.setBillboard(Display.Billboard.FIXED);
        display.setPersistent(true);
        display.setVisibleByDefault(true);
        display.setGravity(false);
        display.setInvulnerable(true);
        display.setSilent(true);
        display.setViewRange(1.0f);
        configureEntity(display, assembly, part);
    }

    private void configureEntity(Entity entity, String assembly, String part) {
        PersistentDataContainer data = entity.getPersistentDataContainer();
        data.set(this.ownerKey, PersistentDataType.STRING, OWNER_VALUE);
        data.set(this.assemblyKey, PersistentDataType.STRING, assembly);
        data.set(this.partKey, PersistentDataType.STRING, part);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlacementTokenUse(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND || event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        SignKind kind = kindFromItem(event.getItem());
        if (kind == null) return;

        event.setCancelled(true); // The barrier is only a token; never place it as a block.
        Block clicked = event.getClickedBlock();
        if (clicked == null) return;
        BlockFace face = event.getBlockFace();

        final Block support;
        final Block baseBlock;
        final MunicipalSignAxis.Axis axis;
        final boolean includePost;
        if (face == BlockFace.UP) {
            support = clicked;
            baseBlock = clicked.getRelative(BlockFace.UP);
            axis = MunicipalSignAxis.fromFacing(event.getPlayer().getFacing());
            includePost = true;
        } else if (face.getModY() == 0 && (face.getModX() != 0 || face.getModZ() != 0)) {
            support = clicked;
            baseBlock = clicked.getRelative(face);
            axis = MunicipalSignAxis.fromFacing(face);
            includePost = false;
        } else {
            event.getPlayer().sendMessage(Component.text(
                    "Place on the top or a horizontal side of a solid block.", NamedTextColor.RED));
            return;
        }

        boolean clear = baseBlock.isPassable() && baseBlock.getRelative(BlockFace.UP).isPassable();
        if (includePost) {
            clear &= baseBlock.getRelative(BlockFace.UP, 2).isPassable()
                    && baseBlock.getRelative(BlockFace.UP, 3).isPassable();
        }
        if (!support.getType().isSolid() || !clear) {
            event.getPlayer().sendMessage(Component.text("There is not enough clear space for that sign.", NamedTextColor.RED));
            return;
        }

        String assembly = "placed:" + event.getPlayer().getUniqueId() + ":" + UUID.randomUUID();
        Location base = baseBlock.getLocation();
        if (!spawnAssembly(base, support.getLocation(), assembly, kind, axis,
                kind.defaultText, kind.defaultText, includePost)) {
            event.getPlayer().sendMessage(Component.text("Could not place the municipal sign here.", NamedTextColor.RED));
            return;
        }
        if (event.getPlayer().getGameMode() != GameMode.CREATIVE) consumeOne(event.getPlayer(), event.getHand());
        event.getPlayer().sendMessage(Component.text(
                "Placed a Metropolis " + kind.displayName + ". Punch the panel to remove it; it will not drop an item.",
                NamedTextColor.GREEN));
    }

    private SignKind kindFromItem(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return null;
        PersistentDataContainer data = item.getItemMeta().getPersistentDataContainer();
        String owner = data.get(this.ownerKey, PersistentDataType.STRING);
        String kind = data.get(this.kindKey, PersistentDataType.STRING);
        if (!OWNER_VALUE.equals(owner)) {
            owner = data.get(this.legacyOwnerKey, PersistentDataType.STRING);
            kind = data.get(this.legacyKindKey, PersistentDataType.STRING);
        }
        if (!OWNER_VALUE.equals(owner) && !LEGACY_OWNER_VALUE.equals(owner)) return null;
        if ("road".equalsIgnoreCase(kind)) return SignKind.ROAD;
        if ("highway".equalsIgnoreCase(kind)) return SignKind.HIGHWAY;
        return null;
    }

    private static void consumeOne(Player player, EquipmentSlot hand) {
        ItemStack stack = hand == EquipmentSlot.OFF_HAND
                ? player.getInventory().getItemInOffHand()
                : player.getInventory().getItemInMainHand();
        if (stack == null || stack.getType().isAir()) return;
        if (stack.getAmount() <= 1) {
            if (hand == EquipmentSlot.OFF_HAND) player.getInventory().setItemInOffHand(null);
            else player.getInventory().setItemInMainHand(null);
        } else {
            stack.setAmount(stack.getAmount() - 1);
        }
    }

    /** Create a non-rotating command token. The barrier is never left in the world. */
    public ItemStack createPreviewItem(String requestedKind) {
        String normalized = requestedKind == null ? "road" : requestedKind.trim().toLowerCase(Locale.ROOT);
        SignKind kind = switch (normalized) {
            case "road", "street" -> SignKind.ROAD;
            case "highway" -> SignKind.HIGHWAY;
            default -> throw new IllegalArgumentException(
                    "Unknown sign type '" + requestedKind + "' (use road or highway).");
        };

        ItemStack item = new ItemStack(PLACEMENT_TOKEN);
        ItemMeta meta = item.getItemMeta();
        if (meta == null) throw new IllegalStateException("Could not create municipal sign placement token.");
        meta.displayName(Component.text("Metropolis " + kind.displayName + " (placement token)", NamedTextColor.WHITE)
                .decoration(TextDecoration.ITALIC, false));
        meta.lore(List.of(
                Component.text("Command-issued; not a Survival item", NamedTextColor.GRAY)
                        .decoration(TextDecoration.ITALIC, false),
                Component.text("Right-click a block top for a post", NamedTextColor.GRAY)
                        .decoration(TextDecoration.ITALIC, false),
                Component.text("Right-click a horizontal side for a wall sign", NamedTextColor.GRAY)
                        .decoration(TextDecoration.ITALIC, false),
                Component.text("Sign orientation is X or Z only; punch to remove", NamedTextColor.GRAY)
                        .decoration(TextDecoration.ITALIC, false)
        ));
        PersistentDataContainer data = meta.getPersistentDataContainer();
        data.set(this.ownerKey, PersistentDataType.STRING, OWNER_VALUE);
        data.set(this.kindKey, PersistentDataType.STRING, kind.id);
        item.setItemMeta(meta);
        return item;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onSignHitboxInteract(PlayerInteractEntityEvent event) {
        if (event.getRightClicked() instanceof Interaction hitbox && isOwnedHitbox(hitbox)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onSignHitboxAttack(PrePlayerAttackEntityEvent event) {
        Entity target = event.getAttacked();
        if (!(target instanceof Interaction hitbox) || !isOwnedHitbox(hitbox)) return;
        event.setCancelled(true);
        removeOwnedAssembly(hitbox);
    }

    private boolean isOwnedHitbox(Interaction hitbox) {
        PersistentDataContainer data = hitbox.getPersistentDataContainer();
        String part = data.get(this.partKey, PersistentDataType.STRING);
        return OWNER_VALUE.equals(data.get(this.ownerKey, PersistentDataType.STRING))
                && part != null && part.startsWith("sign-hitbox-");
    }

    private void removeOwnedAssembly(Entity trigger) {
        String assembly = trigger.getPersistentDataContainer().get(this.assemblyKey, PersistentDataType.STRING);
        if (assembly == null) return;
        World world = trigger.getWorld();
        int chunkX = trigger.getLocation().getBlockX() >> 4;
        int chunkZ = trigger.getLocation().getBlockZ() >> 4;
        Bukkit.getScheduler().runTask(this.plugin, () -> removeAssemblyInLoadedChunks(world, chunkX, chunkZ, assembly));
    }

    private void removeAssemblyInLoadedChunks(World world, int centerX, int centerZ, String assembly) {
        if (!this.plugin.isEnabled()) return;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                int x = centerX + dx, z = centerZ + dz;
                if (!world.isChunkLoaded(x, z)) continue;
                for (Entity entity : world.getChunkAt(x, z).getEntities()) {
                    PersistentDataContainer data = entity.getPersistentDataContainer();
                    if (OWNER_VALUE.equals(data.get(this.ownerKey, PersistentDataType.STRING))
                            && assembly.equals(data.get(this.assemblyKey, PersistentDataType.STRING))) {
                        entity.remove();
                    }
                }
            }
        }
    }

    private boolean isOwnedEntity(Entity entity) {
        return OWNER_VALUE.equals(entity.getPersistentDataContainer().get(this.ownerKey, PersistentDataType.STRING));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSupportBlockBreak(BlockBreakEvent event) {
        Block broken = event.getBlock();
        World world = broken.getWorld();
        int bx = broken.getX(), by = broken.getY(), bz = broken.getZ();
        Bukkit.getScheduler().runTask(this.plugin, () -> {
            if (!world.isChunkLoaded(bx >> 4, bz >> 4)) return;
            Set<String> assemblies = new HashSet<>();
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    int x = (bx >> 4) + dx, z = (bz >> 4) + dz;
                    if (!world.isChunkLoaded(x, z)) continue;
                    for (Entity entity : world.getChunkAt(x, z).getEntities()) {
                        if (!isOwnedEntity(entity)) continue;
                        PersistentDataContainer data = entity.getPersistentDataContainer();
                        Integer sx = data.get(this.supportXKey, PersistentDataType.INTEGER);
                        Integer sy = data.get(this.supportYKey, PersistentDataType.INTEGER);
                        Integer sz = data.get(this.supportZKey, PersistentDataType.INTEGER);
                        if (sx != null && sy != null && sz != null && sx == bx && sy == by && sz == bz) {
                            String assembly = data.get(this.assemblyKey, PersistentDataType.STRING);
                            if (assembly != null) assemblies.add(assembly);
                        }
                    }
                }
            }
            for (String assembly : assemblies) {
                for (Chunk chunk : world.getLoadedChunks()) {
                    for (Entity entity : chunk.getEntities()) {
                        PersistentDataContainer data = entity.getPersistentDataContainer();
                        if (isOwnedEntity(entity) && assembly.equals(
                                data.get(this.assemblyKey, PersistentDataType.STRING))) entity.remove();
                    }
                }
            }
        });
    }

    private enum SignKind {
        ROAD("road", "Road Sign", "ROAD"),
        HIGHWAY("highway", "Highway Sign", "HIGHWAY");

        final String id;
        final String displayName;
        final String defaultText;

        SignKind(String id, String displayName, String defaultText) {
            this.id = id;
            this.displayName = displayName;
            this.defaultText = defaultText;
        }
    }
}
