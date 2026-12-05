package ch.k42.metropolis.grid.urbanGrid.signs;

import ch.k42.metropolis.grid.urbanGrid.UrbanGrid;
import ch.k42.metropolis.plugin.MetropolisPlugin;
import java.util.Locale;
import java.util.Objects;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.Sign;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;
import org.bukkit.block.data.Waterlogged;
import org.bukkit.block.sign.Side;
import org.bukkit.block.sign.SignSide;
import org.bukkit.entity.Item;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

/**
 * Replaces only explicitly marked wall-sign blocks authored in Metropolis schematics.
 *
 * The marker is the first line on the FRONT of the source wall sign:
 *   METRO_SIGN_ROAD_V1
 *   METRO_SIGN_HIGHWAY_V1
 *
 * ROAD and HIGHWAY become native wall-sign blocks using two reserved vanilla sign
 * materials. Their sign block entities retain native text editing, facing, break and
 * placement behavior. No posts, chains, display entities or procedural sign placement
 * are created here.
 */
public final class MunicipalSignPlacer implements Listener {
    private static final String ROAD_MARKER = "METRO_SIGN_ROAD_V1";
    private static final String HIGHWAY_MARKER = "METRO_SIGN_HIGHWAY_V1";
    private static final String OWNER_VALUE = "metropolis-physical-sign-block-v1";

    // These two wall-sign materials are dedicated Metropolis block carriers:
    // crimson = ROAD, warped = HIGHWAY. Other sign materials remain ordinary signs.
    private static final Material ROAD_WALL_SIGN = Material.CRIMSON_WALL_SIGN;
    private static final Material HIGHWAY_WALL_SIGN = Material.WARPED_WALL_SIGN;
    private static final Material ROAD_SIGN_ITEM = Material.CRIMSON_SIGN;
    private static final Material HIGHWAY_SIGN_ITEM = Material.WARPED_SIGN;

    private final MetropolisPlugin plugin;
    private final NamespacedKey ownerKey;
    private final NamespacedKey kindKey;
    private final NamespacedKey frontLineKeys[] = new NamespacedKey[4];
    private final NamespacedKey backLineKeys[] = new NamespacedKey[4];
    private final NamespacedKey roadItemModel;
    private final NamespacedKey highwayItemModel;

    public MunicipalSignPlacer(MetropolisPlugin plugin) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.ownerKey = new NamespacedKey(plugin, "municipal_sign_block_owner");
        this.kindKey = new NamespacedKey(plugin, "municipal_sign_block_type");
        this.roadItemModel = new NamespacedKey(plugin, "road_sign");
        this.highwayItemModel = new NamespacedKey(plugin, "highway_sign");
        for (int i = 0; i < 4; i++) {
            this.frontLineKeys[i] = new NamespacedKey(plugin, "municipal_sign_front_" + i);
            this.backLineKeys[i] = new NamespacedKey(plugin, "municipal_sign_back_" + i);
        }
        plugin.getServer().getPluginManager().registerEvents(this, plugin);

    }

    /** Called at the end of Metropolis chunk population; never places a new sign. */
    public int populate(Chunk chunk, UrbanGrid ignoredGrid) {
        return replaceMarkedSignBlocks(chunk);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onExistingChunkLoad(ChunkLoadEvent event) {
        if (event.isNewChunk() || this.plugin.generatorForWorld(event.getWorld()) == null) return;
        scheduleChunkScan(event.getChunk(), 1L);
    }

    private void scheduleChunkScan(Chunk chunk, long delay) {
        var world = chunk.getWorld();
        int chunkX = chunk.getX();
        int chunkZ = chunk.getZ();
        Bukkit.getScheduler().runTaskLater(this.plugin, () -> {
            if (!this.plugin.isEnabled() || !world.isChunkLoaded(chunkX, chunkZ)) return;
            this.replaceMarkedSignBlocks(world.getChunkAt(chunkX, chunkZ));
        }, delay);
    }

    private int replaceMarkedSignBlocks(Chunk chunk) {
        if (chunk == null || !this.plugin.isEnabled()) return 0;
        int replaced = 0;
        int minY = chunk.getWorld().getMinHeight();
        int maxY = chunk.getWorld().getMaxHeight();
        for (int localX = 0; localX < 16; localX++) {
            for (int localZ = 0; localZ < 16; localZ++) {
                for (int y = minY; y < maxY; y++) {
                    Block block = chunk.getBlock(localX, y, localZ);
                    if (!isWallSign(block.getType())) continue;
                    if (!(block.getState() instanceof Sign sign)) continue;
                    PersistentDataContainer data = sign.getPersistentDataContainer();
                    if (OWNER_VALUE.equals(data.get(this.ownerKey, PersistentDataType.STRING))) continue;

                    SignKind kind = markerKind(sign);
                    if (kind != null && this.replaceMarker(block, sign, kind)) replaced++;
                }
            }
        }
        if (replaced > 0) {
            this.plugin.getLogger().info("[MUNICIPAL-SIGN-BLOCKS] replaced " + replaced
                    + " marked ROAD/HIGHWAY sign block(s) in chunk "
                    + chunk.getX() + "," + chunk.getZ());
        }
        return replaced;
    }

    private static boolean isWallSign(Material material) {
        return material.name().endsWith("_WALL_SIGN");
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

    private boolean replaceMarker(Block block, Sign originalSign, SignKind kind) {
        BlockData originalData = block.getBlockData();
        if (!(originalData instanceof Directional originalFacing)) return false;

        BlockData replacementData = kind.wallSign.createBlockData();
        if (!(replacementData instanceof Directional replacementFacing)) return false;
        replacementFacing.setFacing(originalFacing.getFacing());
        if (originalData instanceof Waterlogged originalWater
                && replacementData instanceof Waterlogged replacementWater) {
            replacementWater.setWaterlogged(originalWater.isWaterlogged());
        }

        // Preserve the exact block coordinate and wall-facing orientation.
        block.setBlockData(replacementData, false);
        if (!(block.getState() instanceof Sign replacementSign)) {
            this.plugin.getLogger().warning("Could not create replacement sign block at "
                    + block.getWorld().getName() + " " + block.getX() + "," + block.getY() + "," + block.getZ());
            return false;
        }

        copySide(originalSign.getSide(Side.FRONT), replacementSign.getSide(Side.FRONT), true);
        copySide(originalSign.getSide(Side.BACK), replacementSign.getSide(Side.BACK), false);
        replacementSign.setWaxed(originalSign.isWaxed());

        PersistentDataContainer data = replacementSign.getPersistentDataContainer();
        data.set(this.ownerKey, PersistentDataType.STRING, OWNER_VALUE);
        data.set(this.kindKey, PersistentDataType.STRING, kind.id);
        saveSignText(data, replacementSign);
        if (!replacementSign.update(true, false)) {
            this.plugin.getLogger().warning("Replacement sign block state failed to persist at "
                    + block.getWorld().getName() + " " + block.getX() + "," + block.getY() + "," + block.getZ());
            return false;
        }
        return true;
    }

    private static void copySide(SignSide from, SignSide to, boolean removeMarkerLine) {
        to.setColor(from.getColor());
        to.setGlowingText(from.isGlowingText());
        for (int i = 0; i < 4; i++) {
            Component line;
            if (removeMarkerLine) {
                line = i == 3 ? Component.empty() : from.line(i + 1);
            } else {
                line = from.line(i);
            }
            to.line(i, line);
        }
    }

    private void saveSignText(PersistentDataContainer data, Sign sign) {
        for (int i = 0; i < 4; i++) {
            data.set(this.frontLineKeys[i], PersistentDataType.STRING,
                    PlainTextComponentSerializer.plainText().serialize(sign.getSide(Side.FRONT).line(i)));
            data.set(this.backLineKeys[i], PersistentDataType.STRING,
                    PlainTextComponentSerializer.plainText().serialize(sign.getSide(Side.BACK).line(i)));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCustomSignPlaced(BlockPlaceEvent event) {
        SignKind kind = kindFromItem(event.getItemInHand());
        if (kind == null || event.getBlockPlaced().getType() != kind.wallSign) return;

        Block placed = event.getBlockPlaced();
        if (!(placed.getState() instanceof Sign sign)) return;
        PersistentDataContainer data = sign.getPersistentDataContainer();
        data.set(this.ownerKey, PersistentDataType.STRING, OWNER_VALUE);
        data.set(this.kindKey, PersistentDataType.STRING, kind.id);

        ItemMeta itemMeta = event.getItemInHand().getItemMeta();
        if (itemMeta != null) {
            PersistentDataContainer itemData = itemMeta.getPersistentDataContainer();
            boolean hasSavedText = itemData.has(this.frontLineKeys[0], PersistentDataType.STRING)
                    || itemData.has(this.backLineKeys[0], PersistentDataType.STRING);
            if (hasSavedText) restoreSignText(itemData, sign);
        }
        saveSignText(data, sign);
        sign.update(true, false);
    }

    private void restoreSignText(PersistentDataContainer from, Sign to) {
        SignSide front = to.getSide(Side.FRONT);
        SignSide back = to.getSide(Side.BACK);
        for (int i = 0; i < 4; i++) {
            String frontText = from.get(this.frontLineKeys[i], PersistentDataType.STRING);
            String backText = from.get(this.backLineKeys[i], PersistentDataType.STRING);
            if (frontText != null) front.line(i, Component.text(frontText));
            if (backText != null) back.line(i, Component.text(backText));
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCustomSignDropped(BlockDropItemEvent event) {
        if (!(event.getBlockState() instanceof Sign sign)) return;
        SignKind kind = this.kindOf(sign);
        if (kind == null) return;

        for (Item drop : new java.util.ArrayList<>(event.getItems())) drop.remove();
        event.getItems().clear();
        event.getBlock().getWorld().dropItemNaturally(
                event.getBlock().getLocation().add(0.5, 0.5, 0.5), createCustomItem(sign, kind));
    }

    private SignKind kindOf(Sign sign) {
        PersistentDataContainer data = sign.getPersistentDataContainer();
        if (!OWNER_VALUE.equals(data.get(this.ownerKey, PersistentDataType.STRING))) return null;
        String stored = data.get(this.kindKey, PersistentDataType.STRING);
        if (SignKind.ROAD.id.equals(stored)) return SignKind.ROAD;
        if (SignKind.HIGHWAY.id.equals(stored)) return SignKind.HIGHWAY;
        return null;
    }

    private SignKind kindFromItem(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return null;
        PersistentDataContainer data = item.getItemMeta().getPersistentDataContainer();
        if (!OWNER_VALUE.equals(data.get(this.ownerKey, PersistentDataType.STRING))) return null;
        String stored = data.get(this.kindKey, PersistentDataType.STRING);
        if (SignKind.ROAD.id.equals(stored)) return SignKind.ROAD;
        if (SignKind.HIGHWAY.id.equals(stored)) return SignKind.HIGHWAY;
        return null;
    }

    /**
     * Creates a tagged item for manual preview or placement. "street" is accepted
     * as an alias for the ordinary ROAD sign; "highway" selects the highway model.
     * The returned item has the same PDC ownership and model metadata as a sign
     * recovered from the world, so placing it creates a fully managed sign block.
     */
    public ItemStack createPreviewItem(String requestedKind) {
        String normalized = requestedKind == null ? "road" : requestedKind.trim().toLowerCase(Locale.ROOT);
        SignKind kind = switch (normalized) {
            case "road", "street" -> SignKind.ROAD;
            case "highway" -> SignKind.HIGHWAY;
            default -> throw new IllegalArgumentException("Unknown sign type '" + requestedKind + "' (use road or highway).");
        };
        return createCustomItem(kind);
    }

    private ItemStack createCustomItem(Sign sign, SignKind kind) {
        ItemStack result = createCustomItem(kind);
        ItemMeta meta = result.getItemMeta();
        if (meta == null) return result;
        PersistentDataContainer itemData = meta.getPersistentDataContainer();
        for (int i = 0; i < 4; i++) {
            itemData.set(this.frontLineKeys[i], PersistentDataType.STRING,
                    PlainTextComponentSerializer.plainText().serialize(sign.getSide(Side.FRONT).line(i)));
            itemData.set(this.backLineKeys[i], PersistentDataType.STRING,
                    PlainTextComponentSerializer.plainText().serialize(sign.getSide(Side.BACK).line(i)));
        }
        result.setItemMeta(meta);
        return result;
    }

    private ItemStack createCustomItem(SignKind kind) {
        ItemStack result = new ItemStack(kind.item);
        ItemMeta meta = result.getItemMeta();
        if (meta == null) return result;
        meta.setItemModel(kind == SignKind.ROAD ? this.roadItemModel : this.highwayItemModel);
        meta.displayName(Component.text(kind.displayName));
        PersistentDataContainer itemData = meta.getPersistentDataContainer();
        itemData.set(this.ownerKey, PersistentDataType.STRING, OWNER_VALUE);
        itemData.set(this.kindKey, PersistentDataType.STRING, kind.id);
        result.setItemMeta(meta);
        return result;
    }

    private enum SignKind {
        ROAD("road", "Road Sign", ROAD_WALL_SIGN, ROAD_SIGN_ITEM),
        HIGHWAY("highway", "Highway Sign", HIGHWAY_WALL_SIGN, HIGHWAY_SIGN_ITEM);

        final String id;
        final String displayName;
        final Material wallSign;
        final Material item;

        SignKind(String id, String displayName, Material wallSign, Material item) {
            this.id = id;
            this.displayName = displayName;
            this.wallSign = wallSign;
            this.item = item;
        }

    }

}
