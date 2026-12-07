package ch.k42.metropolis.commands;

import ch.k42.metropolis.grid.urbanGrid.enums.ContextType;
import ch.k42.metropolis.grid.urbanGrid.enums.RoadType;
import ch.k42.metropolis.grid.urbanGrid.enums.SchematicType;
import ch.k42.metropolis.minions.Nimmersatt;
import ch.k42.metropolis.plugin.MetropolisPlugin;
import ch.k42.metropolis.plugin.PluginConfig;
import com.plotsquared.core.PlotSquared;
import com.plotsquared.core.database.DBFunc;
import com.plotsquared.core.plot.Plot;
import com.plotsquared.core.plot.PlotArea;
import com.plotsquared.core.plot.PlotId;
import com.plotsquared.core.plot.flag.implementations.ServerPlotFlag;
import com.plotsquared.core.location.Direction;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sk89q.worldedit.LocalSession;
import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.extent.clipboard.BlockArrayClipboard;
import com.sk89q.worldedit.extent.clipboard.Clipboard;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardFormat;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardFormats;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardWriter;
import com.sk89q.worldedit.function.operation.ForwardExtentCopy;
import com.sk89q.worldedit.function.operation.Operations;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.regions.CuboidRegion;
import com.sk89q.worldedit.regions.Region;
import com.sk89q.worldedit.regions.selector.CuboidRegionSelector;
import com.sk89q.worldedit.world.block.BlockTypes;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.data.type.Slab;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

/**
 * Plot editing workflow for MetropolisPlotworld.
 *
 * Original catalogue plots are selected from the persistent exact footprint
 * index, independent of chunk count. New plots are selected from a user's
 * WorldEdit cuboid selection. Saves go only to plugins/Metropolis/newimports.
 */
public final class CommandMetroPlot implements CommandExecutor, TabCompleter, Listener {
    private static final String PLOTWORLD_NAME = CommandMetro.PLOTWORLD_NAME;
    private static final long MAX_SELECTION_VOLUME = 16_000_000L;
    // Cutout markers are the existing PlotSquared border slabs with role colors:
    // crimson=START, birch=MIDDLE, warped=END. No extra/inset slab is placed.
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final PlainTextComponentSerializer PLAIN = PlainTextComponentSerializer.plainText();

    private final MetropolisPlugin plugin;
    private final PlotWorldEditProtection editProtection;
    private final PlotworldSelectionMarkerService selectionMarkers;
    private final Map<UUID, SelectedPlot> selected = new ConcurrentHashMap<>();
    private final Map<UUID, PendingInput> pending = new ConcurrentHashMap<>();
    private final Map<UUID, PendingCutout> pendingCutouts = new ConcurrentHashMap<>();
    private final Map<UUID, PendingMarkerEdit> pendingMarkerEdits = new ConcurrentHashMap<>();
    private final Set<UUID> resizing = ConcurrentHashMap.newKeySet();

    public CommandMetroPlot(MetropolisPlugin plugin, PlotWorldEditProtection editProtection) {
        this.plugin = plugin;
        this.editProtection = editProtection;
        this.selectionMarkers = new PlotworldSelectionMarkerService(plugin);
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    /**
     * Two-click cutout authoring on the existing PlotSquared perimeter row.
     * First right-click selects START, second right-click selects END and the
     * plugin fills the complete interval. Right-clicking an existing START or
     * END removes that whole interval. The slabs are never broken or replaced
     * by a second/inset line.
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onClaimBorderCutoutToggle(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND
                || event.getAction() != Action.RIGHT_CLICK_BLOCK
                || event.getClickedBlock() == null) return;

        Player player = event.getPlayer();
        if (!PLOTWORLD_NAME.equals(player.getWorld().getName())) return;
        org.bukkit.block.Block clicked = event.getClickedBlock();
        Material current = clicked.getType();
        if (!isBorderSlab(current) && !isCutoutMarker(current)) return;

        PlotArea area = PlotSquared.get().getPlotAreaManager()
                .getPlotArea(PLOTWORLD_NAME, PlotSquaredPlotworld.AREA_ID);
        if (area == null) return;
        PlotBoundary boundary = findBoundary(area, clicked.getX(), clicked.getY(), clicked.getZ());
        if (boundary == null || !canAuthorCutout(player, boundary.member, boundary.base)) return;
        event.setCancelled(true);

        PendingCutout pending = pendingCutouts.get(player.getUniqueId());
        BlockVector3 clickedPosition = BlockVector3.at(clicked.getX(), clicked.getY(), clicked.getZ());

        if (isCutoutMarker(current)) {
            if (pending != null && pending.worldId.equals(player.getWorld().getUID())
                    && pending.plotId.equals(boundary.base.getId())
                    && pending.side == boundary.side
                    && pending.first.equals(clickedPosition)
                    && current == Material.CRIMSON_SLAB) {
                // Selecting the same slab twice deliberately creates a
                // one-block cutout (START is its deterministic single marker).
                pendingCutouts.remove(player.getUniqueId());
                setSlabMaterial(clicked, Material.CRIMSON_SLAB);
                persistCutoutConfig(player, boundary, clickedPosition);
                player.sendMessage("Created a one-block cutout on the "
                        + boundary.side.name().toLowerCase(Locale.ROOT) + " edge.");
                return;
            }
            if (current == Material.BIRCH_SLAB) {
                player.sendMessage("That is an interior MIDDLE marker. Right-click the crimson START or warped END to remove the whole cutout span.");
                return;
            }
            if (pending != null) clearPendingCutout(player, pending);
            if (current == Material.CRIMSON_SLAB || current == Material.WARPED_SLAB) {
                int removed = removeCutoutRun(player.getWorld(), boundary, clickedPosition);
                if (removed > 0) persistCutoutConfig(player, boundary, clickedPosition);
                player.sendMessage("Removed the complete " + removed + "-block cutout span from the "
                        + boundary.side.name().toLowerCase(Locale.ROOT) + " edge. Border slabs restored.");
            }
            return;
        }

        if (pending == null) {
            PendingCutout selected = new PendingCutout(player.getWorld().getUID(),
                    boundary.base.getId(), boundary.side, clickedPosition, current);
            pendingCutouts.put(player.getUniqueId(), selected);
            setSlabMaterial(clicked, Material.CRIMSON_SLAB);
            player.sendMessage("Cutout first endpoint selected on the "
                    + boundary.side.name().toLowerCase(Locale.ROOT)
                    + " edge. Right-click the second endpoint on this same edge; the span will be filled automatically.");
            return;
        }

        if (!pending.worldId.equals(player.getWorld().getUID())
                || !pending.plotId.equals(boundary.base.getId())
                || pending.side != boundary.side) {
            player.sendMessage("The second endpoint must be on the same claimed plot edge as the first. Your first endpoint is still selected.");
            return;
        }

        Set<CuboidRegion> regions = boundary.base.getRegions();
        if (regions.size() != 1) {
            clearPendingCutout(player, pending);
            player.sendMessage("Cutout editing requires a single rectangular PlotSquared claim.");
            return;
        }
        List<org.bukkit.block.Block> edge = cutoutEdgeBlocks(player.getWorld(),
                regions.iterator().next(), boundary.side);
        int firstIndex = indexOf(edge, pending.first);
        int secondIndex = indexOf(edge, clickedPosition);
        if (firstIndex < 0 || secondIndex < 0 || firstIndex == secondIndex) {
            clearPendingCutout(player, pending);
            player.sendMessage("Those blocks are not two distinct valid positions on this claim edge. The selection was cleared.");
            return;
        }

        int low = Math.min(firstIndex, secondIndex);
        int high = Math.max(firstIndex, secondIndex);
        for (int i = low; i <= high; i++) {
            org.bukkit.block.Block block = edge.get(i);
            Material type = block.getType();
            boolean isFirstSelection = block.getX() == pending.first.x()
                    && block.getY() == pending.first.y() && block.getZ() == pending.first.z();
            if (!isBorderSlab(type) && !(isFirstSelection && type == Material.CRIMSON_SLAB)) {
                clearPendingCutout(player, pending);
                player.sendMessage("The selected span crosses an existing cutout or a non-border block. The first endpoint was cleared; choose a clear section of border.");
                return;
            }
        }

        // The side traversal order is the same order used by CutoutMarkerLayout
        // when serializing CONFIG startPoint/length values.
        List<CutoutMarkerLayout.MarkerType> markerTypes = CutoutMarkerLayout.markersBetweenEndpoints(
                edge.size(), firstIndex, secondIndex);
        for (int i = low; i <= high; i++) {
            Material role = switch (markerTypes.get(i - low)) {
                case START -> Material.CRIMSON_SLAB;
                case MIDDLE -> Material.BIRCH_SLAB;
                case END -> Material.WARPED_SLAB;
            };
            setSlabMaterial(edge.get(i), role);
        }
        pendingCutouts.remove(player.getUniqueId());
        persistCutoutConfig(player, boundary, clickedPosition);
        player.sendMessage("Created a " + (high - low + 1) + "-block cutout on the "
                + boundary.side.name().toLowerCase(Locale.ROOT)
                + " edge. START/MIDDLE/END markers filled automatically.");
    }

    private boolean canAuthorCutout(Player player, Plot member, Plot base) {
        if (member == null || base == null) return false;
        // Original schematic footprints are deliberately server-owned. An
        // operator standing at their border must still be able to author the
        // cutout that the schematic exporter writes back to CONFIG.
        if (player.isOp()) return true;
        UUID playerId = player.getUniqueId();
        UUID owner = base.getOwner();
        if (owner == null || DBFunc.SERVER.equals(owner)
                || base.isDenied(playerId) || member.isDenied(playerId)) return false;
        boolean ownerOrTrusted = owner.equals(playerId) || base.isAdded(playerId);
        return ownerOrTrusted && editProtection.isEditingEnabled(player);
    }

    private void clearPendingCutout(Player player, PendingCutout pending) {
        pendingCutouts.remove(player.getUniqueId());
        World world = Bukkit.getWorld(pending.worldId);
        if (world == null) return;
        org.bukkit.block.Block block = world.getBlockAt(pending.first.x(), pending.first.y(), pending.first.z());
        if (block.getType() == Material.CRIMSON_SLAB) setSlabMaterial(block, pending.originalMaterial);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onCutoutAuthorQuit(PlayerQuitEvent event) {
        PendingCutout pending = pendingCutouts.remove(event.getPlayer().getUniqueId());
        if (pending == null) return;
        World world = Bukkit.getWorld(pending.worldId);
        if (world == null) return;
        org.bukkit.block.Block block = world.getBlockAt(pending.first.x(), pending.first.y(), pending.first.z());
        if (block.getType() == Material.CRIMSON_SLAB) setSlabMaterial(block, pending.originalMaterial);
    }

    private static int indexOf(List<org.bukkit.block.Block> edge, BlockVector3 position) {
        for (int i = 0; i < edge.size(); i++) {
            org.bukkit.block.Block block = edge.get(i);
            if (block.getX() == position.x() && block.getY() == position.y()
                    && block.getZ() == position.z()) return i;
        }
        return -1;
    }

    private static int removeCutoutRun(World world, PlotBoundary boundary, BlockVector3 clicked) {
        Set<CuboidRegion> regions = boundary.base.getRegions();
        if (regions.size() != 1) return 0;
        List<org.bukkit.block.Block> edge = cutoutEdgeBlocks(world, regions.iterator().next(), boundary.side);
        int index = indexOf(edge, clicked);
        if (index < 0 || (edge.get(index).getType() != Material.CRIMSON_SLAB
                && edge.get(index).getType() != Material.WARPED_SLAB)) return 0;
        int start = index;
        int end = index;
        while (start > 0 && isCutoutMarker(edge.get(start - 1).getType())) start--;
        while (end + 1 < edge.size() && isCutoutMarker(edge.get(end + 1).getType())) end++;
        Material restore = borderMaterial(world, boundary, clicked);
        for (int i = start; i <= end; i++) setSlabMaterial(edge.get(i), restore);
        return end - start + 1;
    }

    private static List<org.bukkit.block.Block> cutoutEdgeBlocks(World world, CuboidRegion region, Direction side) {
        int minX = region.getMinimumPoint().x();
        int maxX = region.getMaximumPoint().x();
        int minZ = region.getMinimumPoint().z();
        int maxZ = region.getMaximumPoint().z();
        int y = PluginConfig.getBuildHeight() + 1;
        CutoutMarkerLayout.Side geometrySide = CutoutMarkerLayout.Side.valueOf(side.name());
        return CutoutMarkerLayout.borderEdgePositions(geometrySide, minX, minZ, maxX, maxZ).stream()
                .map(position -> world.getBlockAt(position.x(), y, position.z()))
                .toList();
    }

    private static boolean isCutoutMarker(Material material) {
        return material == Material.CRIMSON_SLAB
                || material == Material.BIRCH_SLAB
                || material == Material.WARPED_SLAB;
    }

    private static boolean isBorderSlab(Material material) {
        return material == Material.SANDSTONE_SLAB
                || material == Material.SMOOTH_STONE_SLAB
                || material == Material.RESIN_BRICK_SLAB;
    }

    private static PlotBoundary findBoundary(PlotArea area,
                                             int blockX, int blockY, int blockZ) {
        int floorY = PluginConfig.getBuildHeight();
        if (blockY != floorY + 1) return null;
        for (Direction side : List.of(Direction.WEST, Direction.EAST, Direction.NORTH, Direction.SOUTH)) {
            int sampleX = switch (side) {
                case WEST -> blockX + 1;
                case EAST -> blockX - 1;
                default -> blockX;
            };
            int sampleZ = switch (side) {
                case NORTH -> blockZ + 1;
                case SOUTH -> blockZ - 1;
                default -> blockZ;
            };
            PlotId id = area.getPlotManager().getPlotId(sampleX, floorY, sampleZ);
            if (id == null) continue;
            Plot member = area.getPlotAbs(id);
            if (member == null || member.isMerged(side)) continue;
            Plot base = member.getBasePlot(false);
            if (base == null) base = member;
            Set<CuboidRegion> regions = base.getRegions();
            if (regions.size() != 1) continue;
            CuboidRegion region = regions.iterator().next();
            int minX = region.getMinimumPoint().x();
            int maxX = region.getMaximumPoint().x();
            int minZ = region.getMinimumPoint().z();
            int maxZ = region.getMaximumPoint().z();
            boolean onSide = switch (side) {
                case WEST -> blockX == minX - 1 && blockZ > minZ && blockZ < maxZ;
                case EAST -> blockX == maxX + 1 && blockZ > minZ && blockZ < maxZ;
                case NORTH -> blockZ == minZ - 1 && blockX > minX && blockX < maxX;
                case SOUTH -> blockZ == maxZ + 1 && blockX > minX && blockX < maxX;
                default -> false;
            };
            if (onSide) return new PlotBoundary(member, base, side);
        }
        return null;
    }

    private static BlockVector3 insidePlotBorder(PlotBoundary boundary, BlockVector3 border) {
        return switch (boundary.side) {
            case NORTH -> border.add(0, 0, 1);
            case SOUTH -> border.add(0, 0, -1);
            case WEST -> border.add(1, 0, 0);
            case EAST -> border.add(-1, 0, 0);
        };
    }

    private static Material borderMaterial(World world, PlotBoundary boundary, BlockVector3 clicked) {
        BlockVector3 inside = insidePlotBorder(boundary, clicked);
        try {
            PlotworldPlotIndex.Plot indexed = PlotworldPlotIndex.atHorizontal(world, inside.x(), inside.z());
            // Resin is exclusive to source schematics. Empty/unclaimed plots
            // (including their server-owned outer border cells) always restore
            // to smooth stone, never resin or sandstone.
            return indexed != null && !indexed.unclaimed
                    ? Material.RESIN_BRICK_SLAB : Material.SMOOTH_STONE_SLAB;
        } catch (IOException failure) {
            return Material.SMOOTH_STONE_SLAB;
        }
    }

    /**
     * Every completed cutout edit updates its matching CONFIG immediately.
     * The immutable import tree remains untouched. A standalone sidecar in
     * newimports preserves this exact placed-schematic/source-config mapping,
     * so /metroplot save can reuse the visible schematic name without asking
     * for a new one.
     */
    private void persistCutoutConfig(Player player, PlotBoundary boundary, BlockVector3 borderPosition) {
        if (player == null || boundary == null || borderPosition == null) return;
        World world = player.getWorld();
        BlockVector3 inside = insidePlotBorder(boundary, borderPosition);
        try {
            PlotworldPlotIndex.Plot indexed = PlotworldPlotIndex.atHorizontal(world, inside.x(), inside.z());
            if (indexed == null || indexed.unclaimed) return;

            SelectedPlot original = SelectedPlot.original(world, indexed);
            CutoutScan cutouts = scanCutoutMarkers(world, original);
            Path workingConfig = copyOriginalConfigForAuthoring(original);
            JsonObject config = readJsonObject(workingConfig);
            applyCutoutScan(config, cutouts, isLandmarkCutoutConfig(config));

            String requested = original.savedName == null || original.savedName.isBlank()
                    ? safeFileName(original.sourceName) : safeFileName(original.savedName);
            Path folder = unincorporatedFolder();
            Files.createDirectories(folder);
            Path sidecar = folder.resolve(requested + ".json");
            if (Files.isRegularFile(sidecar)) {
                JsonObject existing = readJsonObject(sidecar);
                boolean sameSource = existing.has("_metropolisSourceConfigPath")
                        && original.sourceConfigPath.equals(
                                existing.get("_metropolisSourceConfigPath").getAsString());
                if (!sameSource && existing.has("schematics") && existing.get("schematics").isJsonArray()) {
                    for (JsonElement name : existing.getAsJsonArray("schematics")) {
                        if (!name.isJsonPrimitive()) continue;
                        String value = new File(name.getAsString()).getName();
                        if (value.equalsIgnoreCase(original.schematicFileName)
                                || value.equalsIgnoreCase(requested + ".schem")) {
                            sameSource = true;
                            break;
                        }
                    }
                }
                if (!sameSource) {
                    requested = requested + "-" + Integer.toUnsignedString(
                            original.sourceConfigPath.hashCode(), 36);
                    sidecar = folder.resolve(requested + ".json");
                    if (Files.isRegularFile(sidecar)) {
                        JsonObject collision = readJsonObject(sidecar);
                        boolean collisionOwned = collision.has("_metropolisSourceConfigPath")
                                && original.sourceConfigPath.equals(
                                        collision.get("_metropolisSourceConfigPath").getAsString());
                        if (!collisionOwned) {
                            throw new IOException("A different schematic already owns CONFIG "
                                    + sidecar.getFileName());
                        }
                    }
                }
            }

            JsonArray schematics = new JsonArray();
            Path savedSchematic = folder.resolve(requested + ".schem");
            schematics.add(Files.isRegularFile(savedSchematic)
                    ? savedSchematic.getFileName().toString() : original.schematicFileName);
            config.addProperty("buildName", requested);
            config.add("schematics", schematics);
            config.addProperty("_metropolisSourceConfigPath", original.sourceConfigPath);
            config.addProperty("_metropolisSourceSchematic", original.schematicFileName);
            writeJsonAtomically(workingConfig, config);
            writeJsonAtomically(sidecar, config);

            original.savedName = requested;
            selectionMarkers.setSavedName(world,
                    original.min.x(), original.min.y(), original.min.z(),
                    original.max.x(), original.max.y(), original.max.z(), requested);
            selected.put(player.getUniqueId(), original);
            player.sendMessage("Saved the cutout CONFIG for '" + original.sourceName
                    + "' automatically as " + sidecar.getFileName() + ".");
        } catch (Exception failure) {
            plugin.getLogger().warning("Could not auto-save PlotWorld cutout CONFIG: " + failure);
            player.sendMessage("The cutout slabs changed, but their CONFIG could not be saved: "
                    + failure.getMessage());
        }
    }

    private static void setSlabMaterial(org.bukkit.block.Block block, Material target) {
        org.bukkit.block.data.BlockData existing = block.getBlockData();
        Slab.Type slabType = existing instanceof Slab slab ? slab.getType() : Slab.Type.BOTTOM;
        boolean waterlogged = existing instanceof Slab slab && slab.isWaterlogged();
        block.setType(target, false);
        if (block.getBlockData() instanceof Slab replacement) {
            replacement.setType(slabType);
            replacement.setWaterlogged(waterlogged);
            block.setBlockData(replacement, false);
        }
    }

    private record PlotBoundary(Plot member, Plot base, Direction side) { }

    private record PendingCutout(UUID worldId, PlotId plotId, Direction side,
                                 BlockVector3 first, Material originalMaterial) { }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("metropolis.plotworld.command")) {
            sender.sendMessage("You do not have permission to use /metroplot.");
            return true;
        }
        if (args.length == 0) {
            sender.sendMessage("Usage: /metroplot edit [on|off|status] | road-destructible <on|off|status> | select | pos1 | pos2 | resize <north|south|east|west> <chunks> | save [name] | tag <add|remove> [CONTEXT]");
            return true;
        }
        if ("edit".equalsIgnoreCase(args[0]) && args.length <= 2) {
            toggleEditing(sender, args.length == 2 ? args[1] : null);
            return true;
        }
        if ("road-destructible".equalsIgnoreCase(args[0]) && args.length == 2) {
            setRoadDestructible(sender, args[1]);
            return true;
        }
        if ("select".equalsIgnoreCase(args[0]) && args.length == 1) {
            select(sender);
            return true;
        }
        if ("resize".equalsIgnoreCase(args[0]) && args.length == 3) {
            resize(sender, args[1], args[2]);
            return true;
        }
        if (("pos1".equalsIgnoreCase(args[0]) || "pos2".equalsIgnoreCase(args[0])) && args.length == 1) {
            selectPositionMarker(sender, args[0].toLowerCase(Locale.ROOT));
            return true;
        }
        // Backward-compatible aliases for R74-R78 operator muscle memory.
        if ("height".equalsIgnoreCase(args[0]) && args.length == 2) {
            String role = "lower".equalsIgnoreCase(args[1]) ? "pos1"
                    : "upper".equalsIgnoreCase(args[1]) ? "pos2" : null;
            if (role == null) sender.sendMessage("Usage: /metroplot pos1 | /metroplot pos2");
            else selectPositionMarker(sender, role);
            return true;
        }
        if ("save".equalsIgnoreCase(args[0])) {
            save(sender, args);
            return true;
        }
        if ("tag".equalsIgnoreCase(args[0]) && args.length >= 2
                && ("add".equalsIgnoreCase(args[1]) || "remove".equalsIgnoreCase(args[1]))
                && args.length <= 3) {
            tag(sender, "add".equalsIgnoreCase(args[1]), args.length == 3 ? args[2] : null);
            return true;
        }
        sender.sendMessage("Usage: /metroplot edit [on|off|status] | road-destructible <on|off|status> | select | pos1 | pos2 | resize <north|south|east|west> <chunks> | save [name] | tag <add|remove> [CONTEXT]");
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) return matching(List.of("edit", "road-destructible", "select", "pos1", "pos2", "resize", "save", "tag"), args[0]);
        if (args.length == 2 && "edit".equalsIgnoreCase(args[0])) return matching(List.of("on", "off", "status"), args[1]);
        if (args.length == 2 && "road-destructible".equalsIgnoreCase(args[0])) return matching(List.of("on", "off", "status"), args[1]);
        if (args.length == 2 && "height".equalsIgnoreCase(args[0])) return matching(List.of("lower", "upper"), args[1]);
        if (args.length == 2 && "resize".equalsIgnoreCase(args[0])) {
            return matching(List.of("north", "south", "east", "west"), args[1]);
        }
        if (args.length == 3 && "resize".equalsIgnoreCase(args[0])) {
            return matching(List.of("2", "4", "6", "8", "16", "32"), args[2]);
        }
        if (args.length == 2 && "tag".equalsIgnoreCase(args[0])) {
            return matching(List.of("add", "remove"), args[1]);
        }
        if (args.length == 3 && "tag".equalsIgnoreCase(args[0])
                && ("add".equalsIgnoreCase(args[1]) || "remove".equalsIgnoreCase(args[1]))) {
            List<String> tags = new ArrayList<>();
            tags.add("Clear");
            Arrays.stream(ContextType.values())
                    .filter(value -> value != ContextType.UNDEFINED
                            && value != ContextType.DENSERESIDENTIAL_PRIMARY)
                    .map(Enum::name).forEach(tags::add);
            return matching(tags, args[2]);
        }
        return List.of();
    }

    private static List<String> matching(List<String> values, String prefix) {
        String lower = prefix.toLowerCase(Locale.ROOT);
        return values.stream().filter(value -> value.toLowerCase(Locale.ROOT).startsWith(lower)).toList();
    }

    /** Select a non-physical POS marker for a relative X/Y/Z coordinate edit. */
    private void selectPositionMarker(CommandSender sender, String role) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Only a player can select a PlotWorld POS marker.");
            return;
        }
        SelectedPlot plot = requireSelected(player);
        if (plot == null) return;
        selectMarkerForEditing(player, plot, role);
    }

    private void selectMarkerForEditing(Player player, SelectedPlot plot, String role) {
        if (!"pos1".equals(role) && !"pos2".equals(role)) {
            player.sendMessage("Choose POS1 or POS2.");
            return;
        }
        World world = player.getWorld();
        try {
            selectionMarkers.ensure(world, plot.min.x(), plot.min.y(), plot.min.z(),
                    plot.max.x(), plot.max.y(), plot.max.z());
            PlotworldSelectionMarkerService.MarkerRef marker = selectionMarkers.find(world,
                    plot.min.x(), plot.min.y(), plot.min.z(),
                    plot.max.x(), plot.max.y(), plot.max.z(), role);
            if (marker == null) throw new IllegalStateException("The " + role.toUpperCase() + " display marker could not be found.");
            beginMarkerEdit(player, plot, marker);
        } catch (RuntimeException failure) {
            player.sendMessage("Could not select " + role.toUpperCase() + ": " + failure.getMessage());
        }
    }

    private void beginMarkerEdit(Player player, SelectedPlot plot,
                                 PlotworldSelectionMarkerService.MarkerRef marker) {
        if (!markerMatchesPlot(marker, plot)) {
            player.sendMessage("That POS marker does not belong to the schematic plot under you.");
            return;
        }
        pendingMarkerEdits.put(player.getUniqueId(), new PendingMarkerEdit(plot, marker));
        Location location = marker.interaction().getLocation();
        player.sendMessage(marker.role().toUpperCase(Locale.ROOT) + " selected at "
                + location.getBlockX() + "," + location.getBlockY() + "," + location.getBlockZ() + ".");
        player.sendMessage("Enter one relative axis offset, such as ~Y +4 or ~X -7. The other two coordinates stay unchanged. Type 'cancel' to stop.");
    }

    private static boolean markerMatchesPlot(PlotworldSelectionMarkerService.MarkerRef marker, SelectedPlot plot) {
        return marker.minX() == plot.min.x() && marker.minY() == plot.min.y()
                && marker.minZ() == plot.min.z() && marker.maxX() == plot.max.x()
                && marker.maxY() == plot.max.y() && marker.maxZ() == plot.max.z();
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onSelectionMarkerInteract(PlayerInteractAtEntityEvent event) {
        PlotworldSelectionMarkerService.MarkerRef marker = selectionMarkers.fromEntity(event.getRightClicked());
        if (marker == null) return;
        event.setCancelled(true);
        Player player = event.getPlayer();
        SelectedPlot plot = requireSelected(player);
        if (plot == null) return;
        beginMarkerEdit(player, plot, marker);
    }

    private void continueMarkerEdit(Player player, String answer) {
        PendingMarkerEdit pendingEdit = pendingMarkerEdits.get(player.getUniqueId());
        if (pendingEdit == null) return;
        if ("cancel".equalsIgnoreCase(answer)) {
            pendingMarkerEdits.remove(player.getUniqueId());
            player.sendMessage("POS marker edit cancelled; its position was not changed.");
            return;
        }
        String compact = answer.replaceAll("\\s+", "");
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("^~([xyz])([+-]\\d+)$", java.util.regex.Pattern.CASE_INSENSITIVE)
                .matcher(compact);
        if (!matcher.matches()) {
            player.sendMessage("Use one relative offset such as ~Y +4 or ~X -7, or type 'cancel'.");
            return;
        }
        PlotworldSelectionMarkerService.MarkerRef marker = pendingEdit.marker();
        Location current = marker.interaction().getLocation();
        int x = current.getBlockX();
        int y = current.getBlockY();
        int z = current.getBlockZ();
        int delta;
        try {
            delta = Integer.parseInt(matcher.group(2));
            switch (matcher.group(1).toLowerCase(Locale.ROOT)) {
                case "x" -> x = Math.addExact(x, delta);
                case "y" -> y = Math.addExact(y, delta);
                case "z" -> z = Math.addExact(z, delta);
                default -> throw new IllegalArgumentException("Use X, Y, or Z.");
            }
            selectionMarkers.move(marker, x, y, z);
            pendingMarkerEdits.remove(player.getUniqueId());
            player.sendMessage(marker.role().toUpperCase(Locale.ROOT) + " moved to "
                    + x + "," + y + "," + z + ". Use /metroplot save to export these 3D bounds.");
        } catch (ArithmeticException overflow) {
            player.sendMessage("That relative offset is outside the supported coordinate range. The marker was not moved.");
        } catch (IllegalArgumentException invalid) {
            player.sendMessage(invalid.getMessage() + " The marker was not moved.");
        } catch (RuntimeException failure) {
            pendingMarkerEdits.remove(player.getUniqueId());
            player.sendMessage("Could not move the POS marker: " + failure.getMessage());
        }
    }

    private void toggleEditing(CommandSender sender, String requested) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Only players can toggle PlotWorld editing.");
            return;
        }
        if (!isPlotworld(player.getWorld())) {
            player.sendMessage("Go to " + PLOTWORLD_NAME + " before toggling PlotWorld editing.");
            return;
        }
        if (requested == null) {
            editProtection.setEditingEnabled(player, !editProtection.isEditingEnabled(player));
        } else if ("on".equalsIgnoreCase(requested)) {
            editProtection.setEditingEnabled(player, true);
        } else if ("off".equalsIgnoreCase(requested)) {
            editProtection.setEditingEnabled(player, false);
        } else if (!"status".equalsIgnoreCase(requested)) {
            player.sendMessage("Usage: /metroplot edit [on|off|status]");
            return;
        }
        player.sendMessage("PlotWorld edit mode is "
                + (editProtection.isEditingEnabled(player) ? "ON" : "OFF") + ". "
                + (player.isOp()
                    ? "Operators bypass plot ownership and edit mode; the PlotSquared road remains protected."
                    : "You can edit only plots you own or where the owner added/trusted you in PlotSquared."));
    }

    private void setRoadDestructible(CommandSender sender, String requested) {
        if (!(sender instanceof Player player) || !player.isOp()) {
            sender.sendMessage("Only server operators may change PlotSquared road destructibility.");
            return;
        }
        if ("status".equalsIgnoreCase(requested)) {
            player.sendMessage("PlotSquared road destructible is "
                    + (editProtection.isRoadDestructible() ? "ON" : "OFF") + ".");
            return;
        }
        if ("on".equalsIgnoreCase(requested)) editProtection.setRoadDestructible(true);
        else if ("off".equalsIgnoreCase(requested)) editProtection.setRoadDestructible(false);
        else {
            player.sendMessage("Usage: /metroplot road-destructible <on|off|status>");
            return;
        }
        player.sendMessage("PlotSquared road destructible is now "
                + (editProtection.isRoadDestructible() ? "ON" : "OFF")
                + ". Operators may break/place road blocks only while it is ON.");
    }

    private void select(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Only a player can select a plot.");
            return;
        }
        if (!isPlotworld(player.getWorld())) {
            player.sendMessage("Go to " + PLOTWORLD_NAME + " before selecting a plot.");
            return;
        }
        if (!new java.io.File(player.getWorld().getWorldFolder(), ".metropolis-plotworld-complete").isFile()) {
            player.sendMessage("The PlotSquared plotworld is not marked complete yet; plot selection is disabled until generation finishes.");
            return;
        }
        if (!player.isOp() && !editProtection.isEditingEnabled(player)) {
            player.sendMessage("PlotWorld edit mode is OFF. Use /metroplot edit to turn it on before selecting a plot.");
            return;
        }

        try {
            PlotworldPlotIndex.Plot asset = PlotworldPlotIndex.at(player.getWorld(), player.getLocation());
            if (asset != null && !asset.unclaimed) {
                if (!player.isOp()) {
                    player.sendMessage("This is a server-reserved schematic plot. Only operators may select or edit original catalogue schematics.");
                    return;
                }
                SelectedPlot selectedPlot = SelectedPlot.original(player.getWorld(), asset);
                selectedPlot.savedName = selectionMarkers.savedName(player.getWorld(),
                        selectedPlot.min.x(), selectedPlot.min.y(), selectedPlot.min.z(),
                        selectedPlot.max.x(), selectedPlot.max.y(), selectedPlot.max.z());
                setWorldEditSelection(player, selectedPlot.min, selectedPlot.max);
                this.selected.put(player.getUniqueId(), selectedPlot);
                try {
                    selectionMarkers.ensure(player.getWorld(),
                            selectedPlot.min.x(), selectedPlot.min.y(), selectedPlot.min.z(),
                            selectedPlot.max.x(), selectedPlot.max.y(), selectedPlot.max.z());
                } catch (RuntimeException markerFailure) {
                    plugin.getLogger().warning("Could not restore PlotWorld height markers for "
                            + asset.sourceName + ": " + markerFailure.getMessage());
                }
                player.sendMessage("Selected original schematic plot '" + asset.sourceName + "' ("
                        + asset.width + "×" + asset.height + "×" + asset.length + " blocks).");
                player.sendMessage("Use /metroplot save to save under the original schematic name, or /metroplot save <name> for a renamed copy.");
                return;
            }
        } catch (IOException failure) {
            player.sendMessage("Could not read the schematic index: " + failure.getMessage());
            return;
        }

        // Every vacant lot is a native PlotSquared base plot (or merged group).
        // There is no separate Metro reserve-lot table or manually selected
        // block rectangle: resolve the cell directly from PlotSquared.
        try {
            PlotArea area = PlotSquared.get().getPlotAreaManager()
                    .getPlotArea(PLOTWORLD_NAME, PlotSquaredPlotworld.AREA_ID);
            if (area == null) {
                player.sendMessage("PlotSquared has not registered the finite Metropolis plot area. Check the PlotSquared startup log.");
                return;
            }
            PlotId standingId = area.getPlotManager().getPlotId(
                    player.getLocation().getBlockX(),
                    player.getLocation().getBlockY(),
                    player.getLocation().getBlockZ());
            if (standingId == null) {
                player.sendMessage("You are standing on a PlotSquared road, not a plot. Stand on a grass plot floor to select it.");
                return;
            }
            Plot standing = area.getPlotAbs(standingId);
            if (standing == null) {
                player.sendMessage("PlotSquared could not resolve the plot cell under you.");
                return;
            }
            Plot base = standing.getBasePlot(false);
            if (base == null) base = standing;
            UUID owner = base.getOwner();
            if (!editProtection.canEditPlot(player, base)) {
                if (owner == null) {
                    player.sendMessage("This PlotSquared plot is unclaimed. Claim it with PlotSquared first, then use /metroplot edit and /metroplot select.");
                } else {
                    player.sendMessage("You may select this plot only if you own it or its owner has added/trusted you in PlotSquared.");
                }
                return;
            }

            Set<CuboidRegion> regions = base.getRegions();
            if (regions.size() != 1) {
                player.sendMessage("This PlotSquared merge is not one rectangle. Select a rectangular merged plot before saving it as a schematic.");
                return;
            }
            CuboidRegion plotRegion = regions.iterator().next();
            int maxY = player.getWorld().getMaxHeight() - 2;
            int minY = selectionMinimumY(player.getWorld(), plotRegion);
            BlockVector3 min = BlockVector3.at(plotRegion.getMinimumPoint().x(), minY,
                    plotRegion.getMinimumPoint().z());
            BlockVector3 max = BlockVector3.at(plotRegion.getMaximumPoint().x(), maxY,
                    plotRegion.getMaximumPoint().z());
            SelectedPlot selectedPlot = SelectedPlot.plotSquared(player.getWorld(), min, max, base.getId());
            selectedPlot.savedName = selectionMarkers.savedName(player.getWorld(),
                    min.x(), min.y(), min.z(), max.x(), max.y(), max.z());
            validateRegion(player.getWorld(), new CuboidRegion(min, max));
            setWorldEditSelection(player, selectedPlot.min, selectedPlot.max);
            this.selected.put(player.getUniqueId(), selectedPlot);

            player.sendMessage("Selected PlotSquared plot " + base.getId() + " ("
                    + plotRegion.getWidth() + "×" + plotRegion.getLength() + " blocks; "
                    + (base.isMerged() ? "merged" : "single cell") + ").");
            player.sendMessage("This selection follows PlotSquared's actual plot boundaries. Use /metroplot resize <north|south|east|west> <chunks> to merge more PlotSquared cells before building.");
            player.sendMessage("Build inside the selected region. Right-click two eligible border slabs on one edge; the full cutout span is filled automatically. Right-click a crimson START or warped END to remove a span.");
            player.sendMessage("Right-click POS1/POS2 inside this schematic, or use /metroplot pos1 and /metroplot pos2 while standing in it. Enter a relative axis offset such as ~Y +4 or ~X -7; the markers stay inside the plot and are never copied into the .schem.");
            player.sendMessage("If no POS markers exist yet, Metropolis creates them at the schematic's opposing 3D corners.");
        } catch (Exception failure) {
            player.sendMessage("Could not select the PlotSquared plot under you: " + failure.getMessage());
            plugin.getLogger().warning("PlotSquared selection failed for " + player.getName() + ": " + failure);
        }
    }

    /** Grow an unused future-build claim by exact one-chunk PlotSquared cells. */
    /**
     * Grow an empty player plot by merging adjacent native PlotSquared cells.
     * Each cell is one 16x16 chunk; the user chooses the exact number of chunks.
     */
    private void resize(CommandSender sender, String rawDirection, String rawChunks) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Only a player can resize a PlotSquared claim.");
            return;
        }
        SelectedPlot selection = requireSelected(player);
        if (selection == null) return;
        if (selection.original || selection.savedName != null || selection.plotId == null) {
            player.sendMessage("Only an unsaved PlotSquared plot can be resized. Resize it before building and saving the schematic.");
            return;
        }

        final int chunks;
        try {
            chunks = Integer.parseInt(rawChunks);
        } catch (NumberFormatException invalid) {
            player.sendMessage("Enter a signed whole-number chunk change from -32 to 32 (not zero).");
            return;
        }
        if (chunks == 0 || chunks == Integer.MIN_VALUE || Math.abs((long) chunks) > 250_000L) {
            player.sendMessage("Enter a non-zero signed whole-number chunk change within the finite PlotSquared grid limit.");
            return;
        }
        boolean shrinking = chunks < 0;
        int cells = Math.abs(chunks);
        String direction = rawDirection.toLowerCase(Locale.ROOT);
        if (!List.of("north", "south", "east", "west").contains(direction)) {
            player.sendMessage("Choose north, south, east, or west.");
            return;
        }
        if (!resizing.add(player.getUniqueId())) {
            player.sendMessage("A PlotSquared resize is already running for you.");
            return;
        }

        try {
            World world = player.getWorld();
            PlotArea area = PlotSquared.get().getPlotAreaManager()
                    .getPlotArea(world.getName(), PlotSquaredPlotworld.AREA_ID);
            if (area == null) throw new IOException("The PlotSquared area is not loaded.");

            Plot selectedCell = area.getPlotAbs(selection.plotId);
            if (selectedCell == null) throw new IOException("PlotSquared no longer has the selected plot ID.");
            Plot base = selectedCell.getBasePlot(false);
            if (base == null) base = selectedCell;
            if (!player.isOp() && !player.getUniqueId().equals(base.getOwner())) {
                throw new IOException("Only the PlotSquared plot owner or an operator may resize a claim; trusted members may build but cannot expand the claim.");
            }
            if (base.isMerged() && base.getRegions().size() != 1) {
                throw new IOException("Only a rectangular PlotSquared merge can be resized.");
            }

            Set<Plot> connected = new HashSet<>(base.getConnectedPlots());
            if (connected.isEmpty()) connected.add(base);
            int minX = connected.stream().mapToInt(plot -> plot.getId().getX()).min().orElse(base.getId().getX());
            int maxX = connected.stream().mapToInt(plot -> plot.getId().getX()).max().orElse(base.getId().getX());
            int minZ = connected.stream().mapToInt(plot -> plot.getId().getY()).min().orElse(base.getId().getY());
            int maxZ = connected.stream().mapToInt(plot -> plot.getId().getY()).max().orElse(base.getId().getY());

            if (hasPlacedBlocksAboveFloor(world, selection.min, selection.max)) {
                throw new IOException("Resize must happen before building; blocks already exist above this plot's grass floor.");
            }

            if (shrinking) {
                int currentWidth = maxX - minX + 1;
                int currentDepth = maxZ - minZ + 1;
                if (("east".equals(direction) || "west".equals(direction)) && cells >= currentWidth) {
                    throw new IOException("The plot cannot shrink by " + cells
                            + " chunks from " + direction + "; at least one chunk must remain.");
                }
                if (("north".equals(direction) || "south".equals(direction)) && cells >= currentDepth) {
                    throw new IOException("The plot cannot shrink by " + cells
                            + " chunks from " + direction + "; at least one chunk must remain.");
                }
                int newMinX = minX, newMaxX = maxX, newMinZ = minZ, newMaxZ = maxZ;
                if ("east".equals(direction)) newMaxX -= cells;
                else if ("west".equals(direction)) newMinX += cells;
                else if ("north".equals(direction)) newMinZ += cells;
                else newMaxZ -= cells;
                shrinkClaimToPlotfloor(player, world, area, minX, maxX, minZ, maxZ,
                        newMinX, newMaxX, newMinZ, newMaxZ, direction, cells);
                minX = newMinX; maxX = newMaxX; minZ = newMinZ; maxZ = newMaxZ;
            } else {
                // Validate the entire expansion and its new outer plotfloor
                // before changing PlotSquared ownership or merge edges.
                preflightExpansion(player, world, area, minX, maxX, minZ, maxZ, direction, cells);
                for (Plot cell : connected) {
                    if (!cell.hasOwner()) cell.setOwner(player.getUniqueId());
                }

                for (int step = 0; step < cells; step++) {
                    int edgeX = switch (direction) {
                        case "east" -> maxX + 1;
                        case "west" -> minX - 1;
                        default -> Integer.MIN_VALUE;
                    };
                    int edgeZ = switch (direction) {
                        case "south" -> maxZ + 1;
                        case "north" -> minZ - 1;
                        default -> Integer.MIN_VALUE;
                    };

                    if ("east".equals(direction) || "west".equals(direction)) {
                        for (int z = minZ; z <= maxZ; z++) {
                            Plot inner = area.getPlotAbs(PlotId.of("east".equals(direction) ? maxX : minX, z));
                            Plot added = area.getPlotAbs(PlotId.of(edgeX, z));
                            mergeAddedCell(player, world, area, inner, added);
                        }
                        if ("east".equals(direction)) maxX = edgeX;
                        else minX = edgeX;
                    } else {
                        for (int x = minX; x <= maxX; x++) {
                            Plot inner = area.getPlotAbs(PlotId.of(x, "south".equals(direction) ? maxZ : minZ));
                            Plot added = area.getPlotAbs(PlotId.of(x, edgeZ));
                            mergeAddedCell(player, world, area, inner, added);
                        }
                        if ("south".equals(direction)) maxZ = edgeZ;
                        else minZ = edgeZ;
                    }
                }

                // The former empty plot just beyond the new claim becomes its
                // new concrete buffer. Existing server-owned plotfloor cells
                // are repainted so their resin edging faces the enlarged plot.
                reserveNewClaimBuffer(player, world, area, minX, maxX, minZ, maxZ, direction);
            }
            if (shrinking) {
                // Existing separator cells already form the ring; this pass
                // reasserts server ownership and repairs every slab edge after
                // the released cells have become plotfloor.
                reserveNewClaimBuffer(player, world, area, minX, maxX, minZ, maxZ, direction);
            }

            Plot updatedBase = area.getPlotAbs(PlotId.of(minX, minZ));
            if (updatedBase == null) throw new IOException("PlotSquared could not resolve the resized claim.");
            updatedBase = updatedBase.getBasePlot(false);
            Set<CuboidRegion> regions = updatedBase.getRegions();
            if (regions.size() != 1) {
                throw new IOException("PlotSquared did not produce one rectangular merged region after resizing.");
            }
            CuboidRegion region = regions.iterator().next();
            int minY = selectionMinimumY(world, region);
            int maxY = world.getMaxHeight() - 2;
            BlockVector3 min = BlockVector3.at(region.getMinimumPoint().x(), minY,
                    region.getMinimumPoint().z());
            BlockVector3 max = BlockVector3.at(region.getMaximumPoint().x(), maxY,
                    region.getMaximumPoint().z());
            validateRegion(world, new CuboidRegion(min, max));

            selectionMarkers.rebind(world,
                    selection.min.x(), selection.min.y(), selection.min.z(),
                    selection.max.x(), selection.max.y(), selection.max.z(),
                    min.x(), min.y(), min.z(), max.x(), max.y(), max.z());
            SelectedPlot resized = SelectedPlot.plotSquared(world, min, max, updatedBase.getId());
            resized.savedName = selectionMarkers.savedName(world, min.x(), min.y(), min.z(), max.x(), max.y(), max.z());
            selected.put(player.getUniqueId(), resized);
            setWorldEditSelection(player, min, max);
            player.sendMessage("PlotSquared claim " + (shrinking ? "reduced by " : "expanded by ")
                    + cells + " whole 16x16 chunk cell(s) toward " + direction + ".");
            player.sendMessage("The claim remains a rectangular PlotSquared region. Its newly exposed edge is wrapped by concrete plotfloor and resin-brick slabs.");
        } catch (Exception failure) {
            player.sendMessage("Could not resize the PlotSquared claim: " + failure.getMessage());
            plugin.getLogger().warning("PlotSquared claim resize failed for " + player.getName() + ": " + failure);
        } finally {
            resizing.remove(player.getUniqueId());
        }
    }

    private static void preflightExpansion(Player player, World world, PlotArea area,
                                           int minX, int maxX, int minZ, int maxZ,
                                           String direction, int cells) throws IOException {
        int newMinX = minX, newMaxX = maxX, newMinZ = minZ, newMaxZ = maxZ;
        switch (direction) {
            case "east" -> newMaxX = Math.addExact(maxX, cells);
            case "west" -> newMinX = Math.subtractExact(minX, cells);
            case "north" -> newMinZ = Math.subtractExact(minZ, cells);
            case "south" -> newMaxZ = Math.addExact(maxZ, cells);
            default -> throw new IOException("Choose north, south, east, or west.");
        }
        if (newMinX < area.getMin().getX() || newMaxX > area.getMax().getX()
                || newMinZ < area.getMin().getY() || newMaxZ > area.getMax().getY()) {
            throw new IOException("That resize would leave the finite PlotSquared area.");
        }

        int floorY = Math.min(PluginConfig.getBuildHeight(), world.getMaxHeight() - 2);
        for (int step = 1; step <= cells; step++) {
            int x = switch (direction) {
                case "east" -> maxX + step;
                case "west" -> minX - step;
                default -> Integer.MIN_VALUE;
            };
            int z = switch (direction) {
                case "south" -> maxZ + step;
                case "north" -> minZ - step;
                default -> Integer.MIN_VALUE;
            };
            if ("east".equals(direction) || "west".equals(direction)) {
                for (int row = minZ; row <= maxZ; row++) {
                    validateExpandableCell(player, world, area, x, row, floorY);
                }
            } else {
                for (int column = minX; column <= maxX; column++) {
                    validateExpandableCell(player, world, area, column, z, floorY);
                }
            }
        }

        // The entire new eight-neighbour perimeter is checked before any
        // ownership or merge metadata is changed. The concrete cells may be
        // consumed by the expanded claim; the next perimeter is reserved
        // after the merge succeeds.
        for (int z = newMinZ - 1; z <= newMaxZ + 1; z++) {
            for (int x = newMinX - 1; x <= newMaxX + 1; x++) {
                if (x >= newMinX && x <= newMaxX && z >= newMinZ && z <= newMaxZ) continue;
                validateReservablePlotfloor(player, world, area, x, z, floorY);
            }
        }
    }

    private static void validateExpandableCell(Player player, World world, PlotArea area,
                                                int plotX, int plotZ, int floorY) throws IOException {
        Plot cell = area.getPlotAbs(PlotId.of(plotX, plotZ));
        if (cell == null) throw new IOException("PlotSquared could not resolve adjacent cell " + plotX + ";" + plotZ + ".");
        Material surface = plotCellSurface(world, plotX, plotZ, floorY);
        UUID owner = cell.getOwner();
        if (DBFunc.SERVER.equals(owner)) {
            if (surface != Material.GRAY_CONCRETE
                    || !cell.getFlag(ServerPlotFlag.SERVER_PLOT_TRUE)) {
                throw new IOException("That direction touches a server-owned schematic plot, not an expendable plotfloor chunk.");
            }
        } else if (owner != null && !player.getUniqueId().equals(owner)) {
            throw new IOException("That direction touches another player's claim.");
        }
        if (surface != Material.GRAY_CONCRETE && surface != Material.GRASS_BLOCK) {
            throw new IOException("That direction is not an empty plot or concrete plotfloor buffer (found "
                    + surface + " at " + plotX + ";" + plotZ + ").");
        }
        if (surface == Material.GRASS_BLOCK) {
            CuboidRegion region = onlyPlotRegion(cell);
            if (hasPlacedBlocksAboveFloor(world,
                    BlockVector3.at(region.getMinimumPoint().x(), floorY + 1, region.getMinimumPoint().z()),
                    BlockVector3.at(region.getMaximumPoint().x(), world.getMaxHeight() - 2,
                            region.getMaximumPoint().z()))) {
                throw new IOException("The adjacent grass plot already contains blocks and cannot be absorbed.");
            }
        }
    }

    private static void validateReservablePlotfloor(Player player, World world, PlotArea area,
                                                     int plotX, int plotZ, int floorY) throws IOException {
        if (plotX < area.getMin().getX() || plotX > area.getMax().getX()
                || plotZ < area.getMin().getY() || plotZ > area.getMax().getY()) {
            throw new IOException("The expanded plot would not have a complete plotfloor border inside the finite map.");
        }
        Plot cell = area.getPlotAbs(PlotId.of(plotX, plotZ));
        if (cell == null) throw new IOException("PlotSquared could not resolve perimeter cell " + plotX + ";" + plotZ + ".");
        UUID owner = cell.getOwner();
        Material surface = plotCellSurface(world, plotX, plotZ, floorY);
        if (DBFunc.SERVER.equals(owner)) {
            if (surface != Material.GRAY_CONCRETE
                    || !cell.getFlag(ServerPlotFlag.SERVER_PLOT_TRUE)) {
                throw new IOException("A schematic-owned cell blocks the required plotfloor border at "
                        + plotX + ";" + plotZ + ".");
            }
            return;
        }
        if (owner != null) {
            throw new IOException("The required plotfloor border would overlap a player-owned plot at "
                    + plotX + ";" + plotZ + ".");
        }
        if (surface != Material.GRAY_CONCRETE && surface != Material.GRASS_BLOCK) {
            throw new IOException("The required plotfloor border is not empty at "
                    + plotX + ";" + plotZ + " (found " + surface + ").");
        }
        if (surface == Material.GRASS_BLOCK) {
            CuboidRegion region = onlyPlotRegion(cell);
            if (hasPlacedBlocksAboveFloor(world,
                    BlockVector3.at(region.getMinimumPoint().x(), floorY + 1, region.getMinimumPoint().z()),
                    BlockVector3.at(region.getMaximumPoint().x(), world.getMaxHeight() - 2,
                            region.getMaximumPoint().z()))) {
                throw new IOException("A future plot contains player blocks and cannot become the new plotfloor border.");
            }
        }
    }

    private static CuboidRegion onlyPlotRegion(Plot plot) throws IOException {
        Set<CuboidRegion> regions = plot.getRegions();
        if (regions.size() != 1) {
            throw new IOException("PlotSquared cell " + plot.getId() + " is not one rectangular 16x16 cell.");
        }
        CuboidRegion region = regions.iterator().next();
        if (region.getWidth() != 16 || region.getLength() != 16) {
            throw new IOException("PlotSquared cell " + plot.getId() + " is not exactly one 16x16 chunk.");
        }
        return region;
    }

    private static Material plotCellSurface(World world, int plotX, int plotZ, int floorY) {
        return world.getBlockAt((plotX - 1) * 16 + 8, floorY, (plotZ - 1) * 16 + 8).getType();
    }

    private static void shrinkClaimToPlotfloor(Player player, World world, PlotArea area,
                                                int minX, int maxX, int minZ, int maxZ,
                                                int newMinX, int newMaxX, int newMinZ, int newMaxZ,
                                                String direction, int cells) throws IOException {
        List<Plot> removed = new ArrayList<>();
        if ("east".equals(direction) || "west".equals(direction)) {
            int first = "east".equals(direction) ? maxX - cells + 1 : minX;
            int last = "east".equals(direction) ? maxX : minX + cells - 1;
            for (int x = first; x <= last; x++) {
                for (int z = minZ; z <= maxZ; z++) {
                    Plot plot = area.getPlotAbs(PlotId.of(x, z));
                    validateShrinkCell(player, world, plot, x, z);
                    removed.add(plot);
                }
            }
        } else {
            int first = "south".equals(direction) ? maxZ - cells + 1 : minZ;
            int last = "south".equals(direction) ? maxZ : minZ + cells - 1;
            for (int z = first; z <= last; z++) {
                for (int x = minX; x <= maxX; x++) {
                    Plot plot = area.getPlotAbs(PlotId.of(x, z));
                    validateShrinkCell(player, world, plot, x, z);
                    removed.add(plot);
                }
            }
        }

        // Disconnect all four sides of the cells being released. This breaks
        // both the retained/released boundary and internal edges of the strip
        // before any P2 unclaim changes its cached base plot.
        for (Plot plot : removed) {
            for (Direction directionValue : List.of(Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST)) {
                Plot neighbour = plot.getRelative(directionValue);
                if (neighbour == null) continue;
                if (plot.isMerged(directionValue)) plot.setMerged(directionValue, false);
                if (neighbour.isMerged(directionValue.opposite())) {
                    neighbour.setMerged(directionValue.opposite(), false);
                }
            }
        }

        int floorY = Math.min(PluginConfig.getBuildHeight(), world.getMaxHeight() - 2);
        for (Plot old : removed) {
            PlotId id = old.getId();
            if (old.hasOwner() && !old.unclaim()) {
                throw new IOException("PlotSquared refused to release cell " + id + ".");
            }
            Plot fresh = area.getPlotAbs(id);
            if (fresh == null) throw new IOException("PlotSquared did not recreate released cell " + id + ".");
            if (fresh.hasOwner()) {
                throw new IOException("Released cell " + id + " still has an owner after unclaim.");
            }
            fresh.setOwner(DBFunc.SERVER);
            if (!fresh.setFlag(ServerPlotFlag.SERVER_PLOT_TRUE)) {
                throw new IOException("Could not reserve released cell " + id + " as concrete plotfloor.");
            }
            paintPlotfloorCell(world, id.getX(), id.getY(),
                    floorY, newMinX, newMaxX, newMinZ, newMaxZ);
        }
    }

    private static void validateShrinkCell(Player player, World world, Plot plot,
                                           int plotX, int plotZ) throws IOException {
        if (plot == null) throw new IOException("PlotSquared could not resolve cell " + plotX + ";" + plotZ + ".");
        UUID owner = plot.getOwner();
        if (!player.isOp() && !player.getUniqueId().equals(owner)) {
            throw new IOException("Only your own claim can be shrunk; the released edge contains a cell you do not own.");
        }
        if (DBFunc.SERVER.equals(owner)) {
            throw new IOException("A server-owned schematic or plotfloor cell cannot be removed from this claim.");
        }
        Material surface = plotCellSurface(world, plotX, plotZ,
                Math.min(PluginConfig.getBuildHeight(), world.getMaxHeight() - 2));
        if (surface != Material.GRASS_BLOCK) {
            throw new IOException("Only empty grass plot cells can be released (found " + surface + ").");
        }
        CuboidRegion region = onlyPlotRegion(plot);
        int floorY = Math.min(PluginConfig.getBuildHeight(), world.getMaxHeight() - 2);
        if (hasPlacedBlocksAboveFloor(world,
                BlockVector3.at(region.getMinimumPoint().x(), floorY + 1, region.getMinimumPoint().z()),
                BlockVector3.at(region.getMaximumPoint().x(), world.getMaxHeight() - 2,
                        region.getMaximumPoint().z()))) {
            throw new IOException("The edge cell contains placed blocks and cannot be released.");
        }
    }

    private static void reserveNewClaimBuffer(Player player, World world, PlotArea area,
                                               int minX, int maxX, int minZ, int maxZ,
                                               String direction) throws IOException {
        int floorY = Math.min(PluginConfig.getBuildHeight(), world.getMaxHeight() - 2);
        for (int z = minZ - 1; z <= maxZ + 1; z++) {
            for (int x = minX - 1; x <= maxX + 1; x++) {
                if (x >= minX && x <= maxX && z >= minZ && z <= maxZ) continue;
                if (x < area.getMin().getX() || x > area.getMax().getX()
                        || z < area.getMin().getY() || z > area.getMax().getY()) {
                    throw new IOException("The resized claim cannot have a full plotfloor border beyond the finite map.");
                }
                reserveConcretePlotCell(player, world, area, x, z, floorY, minX, maxX, minZ, maxZ);
            }
        }
    }

    private static void reserveConcretePlotCell(Player player, World world, PlotArea area,
                                                 int plotX, int plotZ, int floorY,
                                                 int minX, int maxX, int minZ, int maxZ) throws IOException {
        Plot cell = area.getPlotAbs(PlotId.of(plotX, plotZ));
        if (cell == null) throw new IOException("PlotSquared could not resolve perimeter cell " + plotX + ";" + plotZ + ".");
        UUID owner = cell.getOwner();
        Material surface = plotCellSurface(world, plotX, plotZ, floorY);
        if (owner != null && !DBFunc.SERVER.equals(owner)) {
            throw new IOException("The resized plotfloor perimeter would overwrite a player-owned plot at "
                    + plotX + ";" + plotZ + ".");
        }
        if (DBFunc.SERVER.equals(owner) && surface != Material.GRAY_CONCRETE) {
            throw new IOException("A server-owned schematic blocks the required plotfloor perimeter at "
                    + plotX + ";" + plotZ + ".");
        }
        if (surface != Material.GRAY_CONCRETE && surface != Material.GRASS_BLOCK) {
            throw new IOException("Cannot convert a non-empty cell into plotfloor at " + plotX + ";" + plotZ + ".");
        }
        if (surface == Material.GRASS_BLOCK) {
            CuboidRegion region = onlyPlotRegion(cell);
            if (hasPlacedBlocksAboveFloor(world,
                    BlockVector3.at(region.getMinimumPoint().x(), floorY + 1, region.getMinimumPoint().z()),
                    BlockVector3.at(region.getMaximumPoint().x(), world.getMaxHeight() - 2,
                            region.getMaximumPoint().z()))) {
                throw new IOException("A player has built in the cell needed for the new plotfloor perimeter.");
            }
        }
        if (!DBFunc.SERVER.equals(owner)) cell.setOwner(DBFunc.SERVER);
        if (!cell.setFlag(ServerPlotFlag.SERVER_PLOT_TRUE)) {
            throw new IOException("Could not reserve plotfloor perimeter cell " + plotX + ";" + plotZ + ".");
        }
        paintPlotfloorCell(world, plotX, plotZ, floorY, minX, maxX, minZ, maxZ);
    }

    private static void paintPlotfloorCell(World world, int plotX, int plotZ, int floorY,
                                           int minPlotX, int maxPlotX, int minPlotZ, int maxPlotZ) {
        int minX = (plotX - 1) * 16;
        int minZ = (plotZ - 1) * 16;
        int stoneDepth = PlotworldStoneDepth.effectiveStoneDepth(floorY, world.getMinHeight());
        for (int x = minX; x < minX + 16; x++) {
            for (int z = minZ; z < minZ + 16; z++) {
                for (int y = floorY - 3 - stoneDepth; y < floorY; y++) {
                    world.getBlockAt(x, y, z).setType(Material.AIR, false);
                }
                world.getBlockAt(x, floorY, z).setType(Material.GRAY_CONCRETE, false);
                world.getBlockAt(x, floorY + 1, z).setType(Material.AIR, false);
            }
        }
        // The raised resin slab is placed on the concrete side of every
        // cardinal edge that meets the resized grass claim.
        if (plotX + 1 == minPlotX) {
            for (int z = minZ; z < minZ + 16; z++) {
                world.getBlockAt(minX + 15, floorY + 1, z).setType(Material.RESIN_BRICK_SLAB, false);
            }
        }
        if (plotX - 1 == maxPlotX) {
            for (int z = minZ; z < minZ + 16; z++) {
                world.getBlockAt(minX, floorY + 1, z).setType(Material.RESIN_BRICK_SLAB, false);
            }
        }
        if (plotZ + 1 == minPlotZ) {
            for (int x = minX; x < minX + 16; x++) {
                world.getBlockAt(x, floorY + 1, minZ + 15).setType(Material.RESIN_BRICK_SLAB, false);
            }
        }
        if (plotZ - 1 == maxPlotZ) {
            for (int x = minX; x < minX + 16; x++) {
                world.getBlockAt(x, floorY + 1, minZ).setType(Material.RESIN_BRICK_SLAB, false);
            }
        }
        // Diagonal corner caps connect the two raised slab lines at each
        // concrete buffer corner, rather than leaving a visual square gap.
        if (plotX + 1 == minPlotX && plotZ + 1 == minPlotZ) {
            world.getBlockAt(minX + 15, floorY + 1, minZ + 15).setType(Material.RESIN_BRICK_SLAB, false);
        }
        if (plotX - 1 == maxPlotX && plotZ + 1 == minPlotZ) {
            world.getBlockAt(minX, floorY + 1, minZ + 15).setType(Material.RESIN_BRICK_SLAB, false);
        }
        if (plotX + 1 == minPlotX && plotZ - 1 == maxPlotZ) {
            world.getBlockAt(minX + 15, floorY + 1, minZ).setType(Material.RESIN_BRICK_SLAB, false);
        }
        if (plotX - 1 == maxPlotX && plotZ - 1 == maxPlotZ) {
            world.getBlockAt(minX, floorY + 1, minZ).setType(Material.RESIN_BRICK_SLAB, false);
        }
    }

    private static void mergeAddedCell(Player player, World world, PlotArea area, Plot inner, Plot added) throws IOException {
        if (inner == null || added == null) {
            throw new IOException("PlotSquared could not resolve an adjacent base plot cell.");
        }
        UUID owner = added.getOwner();
        int floorY = Math.min(PluginConfig.getBuildHeight(), world.getMaxHeight() - 2);
        Material surface = plotCellSurface(world, added.getId().getX(), added.getId().getY(), floorY);
        boolean protectedPlotfloor = DBFunc.SERVER.equals(owner)
                && surface == Material.GRAY_CONCRETE
                && added.getFlag(ServerPlotFlag.SERVER_PLOT_TRUE);
        if (DBFunc.SERVER.equals(owner) && !protectedPlotfloor) {
            throw new IOException("That direction touches a server-owned schematic plot, not an expendable plotfloor chunk.");
        }
        if (owner != null && !DBFunc.SERVER.equals(owner) && !owner.equals(player.getUniqueId())) {
            throw new IOException("That direction touches another player's claim.");
        }

        CuboidRegion region = onlyPlotRegion(added);
        if (hasPlacedBlocksAboveFloor(world,
                BlockVector3.at(region.getMinimumPoint().x(), floorY + 1, region.getMinimumPoint().z()),
                BlockVector3.at(region.getMaximumPoint().x(), world.getMaxHeight() - 2,
                        region.getMaximumPoint().z()))) {
            throw new IOException("The adjacent plot cell already contains blocks; it cannot be absorbed.");
        }

        if (protectedPlotfloor) {
            // The server-owned cell is a reversible plotfloor buffer, not a
            // native PlotSquared road or schematic. Unclaim it through P2 so
            // its owned-plot cache entry is removed before recreating it as a
            // player claim; a raw owner UUID change would leave the stale
            // SERVER_PLOT row in PlotArea's owned-plot map.
            PlotId releasedId = added.getId();
            added.removeFlag(ServerPlotFlag.class);
            if (!added.unclaim()) {
                throw new IOException("PlotSquared refused to release concrete plotfloor cell " + releasedId + ".");
            }
            added = area.getPlotAbs(releasedId);
            if (added == null) throw new IOException("PlotSquared did not recreate plotfloor cell " + releasedId + ".");
            added.setOwner(player.getUniqueId());
            fillGrassPlotCell(world, releasedId.getX() - 1, releasedId.getY() - 1, floorY);
        } else if (!added.hasOwner()) {
            added.setOwner(player.getUniqueId());
        }
        if (!inner.hasOwner()) inner.setOwner(player.getUniqueId());
        PlotSquaredPlotworld.mergeAdjacentPlots(inner, added, false);
    }

    private static void fillGrassPlotCell(World world, int cellX, int cellZ, int floorY) {
        int minX = cellX * 16;
        int minZ = cellZ * 16;
        int stoneDepth = PlotworldStoneDepth.effectiveStoneDepth(floorY, world.getMinHeight());
        for (int x = minX; x < minX + 16; x++) {
            for (int z = minZ; z < minZ + 16; z++) {
                for (int y = floorY - 3 - stoneDepth; y < floorY - 3; y++) {
                    world.getBlockAt(x, y, z).setType(Material.STONE, false);
                }
                for (int y = floorY - 3; y < floorY; y++) {
                    world.getBlockAt(x, y, z).setType(Material.DIRT, false);
                }
                world.getBlockAt(x, floorY, z).setType(Material.GRASS_BLOCK, false);
                world.getBlockAt(x, floorY + 1, z).setType(Material.AIR, false);
            }
        }
    }

    private static boolean hasPlacedBlocksAboveFloor(World world, BlockVector3 min, BlockVector3 max) {
        int floorY = Math.min(PluginConfig.getBuildHeight(), world.getMaxHeight() - 2);
        // PlotSquared owns the one-block perimeter outline. Ignore that outer
        // ring and inspect only the usable floor interior; otherwise the P2
        // border itself would make every apparently empty plot look occupied.
        for (int x = min.x() + 1; x < max.x(); x++) {
            for (int z = min.z() + 1; z < max.z(); z++) {
                if (world.getHighestBlockYAt(x, z) > floorY) return true;
            }
        }
        return false;
    }

    private void setWorldEditSelection(Player player, BlockVector3 min, BlockVector3 max) {
        var world = BukkitAdapter.adapt(player.getWorld());
        LocalSession session = WorldEdit.getInstance().getSessionManager().get(BukkitAdapter.adapt(player));
        CuboidRegionSelector selector = new CuboidRegionSelector(world, min, max);
        selector.learnChanges();
        session.setRegionSelector(world, selector);
        selector.describeCUI(session, BukkitAdapter.adapt(player));
        selector.explainRegionAdjust(BukkitAdapter.adapt(player), session);
    }

    private Region currentWorldEditSelection(Player player) throws Exception {
        LocalSession session = WorldEdit.getInstance().getSessionManager().get(BukkitAdapter.adapt(player));
        var expectedWorld = BukkitAdapter.adapt(player.getWorld());
        if (!expectedWorld.equals(session.getSelectionWorld())) {
            throw new IOException("The active WorldEdit selection must be in " + PLOTWORLD_NAME + ".");
        }
        return session.getSelection(expectedWorld);
    }

    private void save(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Only a player can save a plot.");
            return;
        }
        SelectedPlot plot = requireSelected(player);
        if (plot == null) return;

        String requestedName = args.length >= 2 ? String.join(" ", Arrays.copyOfRange(args, 1, args.length)).trim() : "";
        if (requestedName.isBlank()) {
            requestedName = plot.savedName != null ? plot.savedName : (plot.original ? plot.sourceName : null);
        }
        if (requestedName == null) {
            PendingInput input = PendingInput.saveName(plot);
            this.pending.put(player.getUniqueId(), input);
            player.sendMessage("This is a new plot and has no original schematic name. Enter a name for the .schem file in chat, or type 'cancel'.");
            return;
        }
        saveSelected(player, plot, requestedName);
    }

    private void saveSelected(Player player, SelectedPlot plot, String requestedName) {
        if (!canEditSelectedPlot(player, plot)) return;
        Path folder = unincorporatedFolder();
        Path destination = null;
        Path configDestination = null;
        Path temporarySchematic = null;
        Path temporaryConfig = null;
        Path backupSchematic = null;
        Path backupConfig = null;
        boolean replacingOwnSave = false;
        boolean schematicMoved = false;
        boolean configMoved = false;
        boolean preserveBackups = false;
        try {
            ensureSelectionStillMatches(player, plot);
            String safeName = safeFileName(requestedName);
            Files.createDirectories(folder);
            destination = folder.resolve(safeName + ".schem");
            configDestination = folder.resolve(safeName + ".json");
            replacingOwnSave = plot.savedName != null && plot.savedName.equalsIgnoreCase(safeName);
            if ((Files.exists(destination) || Files.exists(configDestination)) && !replacingOwnSave) {
                player.sendMessage("Not saved: " + safeName
                        + " already has a schematic or CONFIG.json in plugins/Metropolis/newimports. "
                        + "Choose another name; files belonging to another save are never overwritten.");
                return;
            }

            PendingCutout incomplete = pendingCutouts.get(player.getUniqueId());
            if (incomplete != null) {
                throw new IOException("A cutout endpoint is still pending. Right-click the second endpoint to finish it before saving.");
            }
            CutoutScan cutouts = scanCutoutMarkers(player.getWorld(), plot);
            PlotworldSelectionMarkerService.Bounds positionBounds = selectionMarkers.bounds(player.getWorld(),
                    plot.min.x(), plot.min.y(), plot.min.z(), plot.max.x(), plot.max.y(), plot.max.z());
            if (positionBounds == null) {
                if (plot.original) {
                    selectionMarkers.ensure(player.getWorld(),
                            plot.min.x(), plot.min.y(), plot.min.z(),
                            plot.max.x(), plot.max.y(), plot.max.z());
                } else {
                    Region inferred = deriveNewPlotExportRegion(player.getWorld(), plot);
                    BlockVector3 inferredMin = inferred.getMinimumPoint();
                    BlockVector3 inferredMax = inferred.getMaximumPoint();
                    selectionMarkers.ensureAt(player.getWorld(),
                            plot.min.x(), plot.min.y(), plot.min.z(),
                            plot.max.x(), plot.max.y(), plot.max.z(),
                            new PlotworldSelectionMarkerService.Position(plot.min.x(), inferredMin.y(), plot.min.z()),
                            new PlotworldSelectionMarkerService.Position(plot.max.x(), inferredMax.y(), plot.max.z()));
                }
                positionBounds = selectionMarkers.bounds(player.getWorld(),
                        plot.min.x(), plot.min.y(), plot.min.z(), plot.max.x(), plot.max.y(), plot.max.z());
            }
            if (positionBounds == null) throw new IOException("Both POS1 and POS2 markers must exist before saving.");
            BlockVector3 min = BlockVector3.at(positionBounds.min().x(),
                    positionBounds.min().y(), positionBounds.min().z());
            BlockVector3 max = BlockVector3.at(positionBounds.max().x(),
                    positionBounds.max().y(), positionBounds.max().z());
            if (min.x() < plot.min.x() || max.x() > plot.max.x()
                    || min.z() < plot.min.z() || max.z() > plot.max.z()) {
                throw new IOException("POS1/POS2 must remain inside the selected schematic plot footprint.");
            }
            Region region = new CuboidRegion(min, max);
            validateRegion(player.getWorld(), region);

            BlockVector3 copyOrigin = region.getMinimumPoint();
            Clipboard clipboard = new BlockArrayClipboard(region);
            clipboard.setOrigin(copyOrigin);
            ForwardExtentCopy copy = new ForwardExtentCopy(
                    BukkitAdapter.adapt(player.getWorld()), region, clipboard, copyOrigin);
            // PlotWorld height markers are entities; no entities are ever copied into authored schematics.
            copy.setCopyingEntities(false);
            copy.setCopyingBiomes(false);
            Operations.complete(copy);
            for (BlockVector3 marker : cutouts.markerPositions) {
                // Cutout markers normally sit one block outside the plot footprint and
                // therefore are not in the clipboard. Keep this for legacy in-region data.
                if (region.contains(marker)) clipboard.setBlock(marker, BlockTypes.AIR.getDefaultState());
            }

            // Retain the latest metadata when resaving a new plot or when the
            // original schematic's authoring copy already carries tag edits.
            JsonObject savedConfig = null;
            if (plot.original) {
                Path previousConfig = plot.savedName == null ? null : folder.resolve(plot.savedName + ".json");
                if (previousConfig != null && Files.isRegularFile(previousConfig)) {
                    savedConfig = readJsonObject(previousConfig);
                } else {
                    savedConfig = readJsonObject(findWorkingOriginalConfig(plot));
                }
            } else {
                Path previousConfig = plot.savedName == null
                        ? configDestination : folder.resolve(plot.savedName + ".json");
                if (Files.isRegularFile(previousConfig)) {
                    savedConfig = readJsonObject(previousConfig);
                } else if (cutouts.hasMarkers()) {
                    savedConfig = new JsonObject();
                }
            }
            if (savedConfig != null) {
                savedConfig.remove("_metropolisSourceConfigPath");
                savedConfig.remove("_metropolisSourceSchematic");
                savedConfig.addProperty("buildName", safeName);
                JsonArray names = new JsonArray();
                names.add(destination.getFileName().toString());
                savedConfig.add("schematics", names);
                // A non-NORTH marker automatically uses directional CONFIG fields.
                // ClipboardDAO routes any such config to the all-sides LANDMARK pool.
                applyCutoutScan(savedConfig, cutouts, isLandmarkCutoutConfig(savedConfig));
            }

            temporarySchematic = folder.resolve("." + safeName + "." + UUID.randomUUID() + ".schem");
            temporaryConfig = folder.resolve("." + safeName + "." + UUID.randomUUID() + ".json");
            ClipboardFormat format = ClipboardFormats.findByFile(destination.toFile());
            if (format == null) throw new IOException("WorldEdit cannot write Sponge .schem files on this server.");
            try (OutputStream output = Files.newOutputStream(temporarySchematic,
                    StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
                 ClipboardWriter writer = format.getWriter(output)) {
                writer.write(clipboard);
            }
            if (savedConfig != null) writeJsonAtomically(temporaryConfig, savedConfig);

            // Replacing is permitted only for this exact plot's own last save.
            // Keep rollback copies until both the schematic and CONFIG commit.
            if (replacingOwnSave && Files.isRegularFile(destination)) {
                backupSchematic = folder.resolve("." + safeName + "." + UUID.randomUUID() + ".backup.schem");
                Files.copy(destination, backupSchematic);
            }
            if (replacingOwnSave && Files.isRegularFile(configDestination)) {
                backupConfig = folder.resolve("." + safeName + "." + UUID.randomUUID() + ".backup.json");
                Files.copy(configDestination, backupConfig);
            }

            try {
                moveReplace(temporarySchematic, destination);
                schematicMoved = true;
                if (savedConfig != null) {
                    moveReplace(temporaryConfig, configDestination);
                    configMoved = true;
                }
            } catch (Exception commitFailure) {
                try {
                    if (configMoved) {
                        if (backupConfig != null && Files.exists(backupConfig)) moveReplace(backupConfig, configDestination);
                        else Files.deleteIfExists(configDestination);
                    }
                    if (schematicMoved) {
                        if (backupSchematic != null && Files.exists(backupSchematic)) moveReplace(backupSchematic, destination);
                        else Files.deleteIfExists(destination);
                    }
                } catch (Exception rollbackFailure) {
                    commitFailure.addSuppressed(rollbackFailure);
                    preserveBackups = true;
                    plugin.getLogger().severe("PlotWorld save rollback was incomplete. Recovery backups were retained in " + folder + ".");
                }
                throw commitFailure;
            }

            plot.savedName = safeName;
            plot.cutoutScan = cutouts;
            try {
                selectionMarkers.setSavedName(player.getWorld(),
                        plot.min.x(), plot.min.y(), plot.min.z(),
                        plot.max.x(), plot.max.y(), plot.max.z(), safeName);
            } catch (RuntimeException markerFailure) {
                plugin.getLogger().warning("Schematic was saved, but PlotWorld marker metadata could not be restored: "
                        + markerFailure.getMessage());
            }

            player.sendMessage("Saved " + destination.toAbsolutePath());
            player.sendMessage("3D schematic bounds: POS1=" + min.x() + "," + min.y() + "," + min.z()
                    + " POS2=" + max.x() + "," + max.y() + "," + max.z()
                    + ". The glowing non-physical marker entities remain inside the plot and are never copied into the .schem.");
            if (cutouts.hasMarkers()) {
                player.sendMessage("Detected " + cutouts.markerPositions.size()
                        + " START/MIDDLE/END cutout border slabs. Marker blocks were removed from the exported .schem.");
                player.sendMessage("Updated CONFIG cutouts: " + cutouts.summary()
                        + " in " + configDestination.toAbsolutePath());
            } else if (savedConfig != null) {
                player.sendMessage("No cutout marker slabs were found; all previous cutout fields were cleared from the saved CONFIG.");
            }
            if (plot.original) {
                player.sendMessage("A separate CONFIG.json copy was saved in newimports; the original import source and cache were not changed.");
            } else if (savedConfig != null) {
                player.sendMessage("Updated this plot's CONFIG.json in newimports. Existing tags and other metadata were retained.");
            } else {
                player.sendMessage("The schematic is unincorporated. Use /metroplot tag add <CONTEXT> to create its CONFIG.json.");
            }
        } catch (Exception failure) {
            player.sendMessage("Could not save the selected plot: " + failure.getMessage());
            plugin.getLogger().warning("Plot save failed for " + player.getName() + ": " + failure);
        } finally {
            try { if (temporarySchematic != null) Files.deleteIfExists(temporarySchematic); } catch (IOException ignored) { }
            try { if (temporaryConfig != null) Files.deleteIfExists(temporaryConfig); } catch (IOException ignored) { }
            if (!preserveBackups) {
                try { if (backupSchematic != null) Files.deleteIfExists(backupSchematic); } catch (IOException ignored) { }
                try { if (backupConfig != null) Files.deleteIfExists(backupConfig); } catch (IOException ignored) { }
            }
        }
    }

    private static void moveReplace(Path source, Path destination) throws IOException {
        try {
            Files.move(source, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (java.nio.file.AtomicMoveNotSupportedException unsupported) {
            Files.move(source, destination, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /**
     * Find full-block marker runs on the four outer edges at the selection's
     * bottom Y. Corner markers are rejected because they belong to two faces.
     */
    private static CutoutScan scanCutoutMarkers(World world, SelectedPlot plot) throws IOException {
        int minX = plot.min.x();
        int maxX = plot.max.x();
        int minZ = plot.min.z();
        int maxZ = plot.max.z();
        int y = PluginConfig.getBuildHeight() + 1;

        // PlotSquared places the wall slab one block outside each plot region.
        // The four corner cells are deliberately excluded because they do not
        // belong unambiguously to a single road-facing side.
        if (isCutoutMarker(world, minX - 1, y, minZ - 1)
                || isCutoutMarker(world, maxX + 1, y, minZ - 1)
                || isCutoutMarker(world, minX - 1, y, maxZ + 1)
                || isCutoutMarker(world, maxX + 1, y, maxZ + 1)) {
            throw new IOException("Cutout marker slabs cannot occupy plot corners. Use a straight section of the claimed PlotSquared border.");
        }

        List<Integer> northIndices = new ArrayList<>();
        List<Integer> eastIndices = new ArrayList<>();
        List<Integer> southIndices = new ArrayList<>();
        List<Integer> westIndices = new ArrayList<>();
        List<BlockVector3> positions = new ArrayList<>();

        for (int x = minX + 1; x < maxX; x++) {
            if (isCutoutMarker(world, x, y, minZ - 1)) {
                northIndices.add(x - minX);
                positions.add(BlockVector3.at(x, y, minZ - 1));
            }
            if (isCutoutMarker(world, x, y, maxZ + 1)) {
                southIndices.add(x - minX);
                positions.add(BlockVector3.at(x, y, maxZ + 1));
            }
        }
        for (int z = minZ + 1; z < maxZ; z++) {
            if (isCutoutMarker(world, maxX + 1, y, z)) {
                eastIndices.add(z - minZ);
                positions.add(BlockVector3.at(maxX + 1, y, z));
            }
            if (isCutoutMarker(world, minX - 1, y, z)) {
                westIndices.add(z - minZ);
                positions.add(BlockVector3.at(minX - 1, y, z));
            }
        }

        return new CutoutScan(positions,
                CutoutMarkerLayout.spans(CutoutMarkerLayout.Side.NORTH, maxX - minX + 1, northIndices),
                CutoutMarkerLayout.spans(CutoutMarkerLayout.Side.EAST, maxZ - minZ + 1, eastIndices),
                CutoutMarkerLayout.spans(CutoutMarkerLayout.Side.SOUTH, maxX - minX + 1, southIndices),
                CutoutMarkerLayout.spans(CutoutMarkerLayout.Side.WEST, maxZ - minZ + 1, westIndices));
    }

    private static boolean isCutoutMarker(World world, int x, int y, int z) {
        return isCutoutMarker(world.getBlockAt(x, y, z).getType());
    }

    /**
     * Normal schematics use the legacy single-side "cutouts" array for the
     * source NORTH/front side. The four fixed-side arrays are reserved for
     * LANDMARK configs, which are guaranteed to have roads around each side.
     */
    private static void applyCutoutScan(JsonObject config, CutoutScan scan,
                                        boolean landmark) throws IOException {
        for (String key : List.of("cutouts", "cutoutN", "cutoutE", "cutoutS", "cutoutW")) {
            config.remove(key);
        }
        if (scan == null || !scan.hasMarkers()) return;

        // The legacy cutouts[] field remains the compact NORTH/front-only form.
        // Any explicitly authored side uses the directional fields; ClipboardDAO
        // already routes configs with any directional cutout to LANDMARK, where
        // all four road-facing edges are guaranteed to be available.
        boolean directional = landmark || !scan.east.isEmpty()
                || !scan.south.isEmpty() || !scan.west.isEmpty();
        if (directional) {
            addCutoutField(config, "cutoutN", scan.north);
            addCutoutField(config, "cutoutE", scan.east);
            addCutoutField(config, "cutoutS", scan.south);
            addCutoutField(config, "cutoutW", scan.west);
        } else {
            addCutoutField(config, "cutouts", scan.north);
        }
    }

    private static boolean isLandmarkCutoutConfig(JsonObject config) {
        JsonElement explicit = config.get("landmark");
        if (explicit != null && explicit.isJsonPrimitive()) {
            try {
                if (explicit.getAsBoolean()) return true;
            } catch (RuntimeException ignored) {
                // A malformed optional flag does not override the context.
            }
        }
        JsonElement contexts = config.get("context");
        if (contexts == null || !contexts.isJsonArray()) return false;
        for (JsonElement context : contexts.getAsJsonArray()) {
            if (context.isJsonPrimitive() && "LANDMARK".equalsIgnoreCase(context.getAsString())) {
                return true;
            }
        }
        return false;
    }
    private static void addCutoutField(JsonObject config, String key,
                                       List<CutoutMarkerLayout.Span> spans) {
        if (spans.isEmpty()) return;
        JsonArray result = new JsonArray();
        for (CutoutMarkerLayout.Span span : spans) {
            JsonObject item = new JsonObject();
            item.addProperty("startPoint", span.startPoint());
            item.addProperty("length", span.length());
            result.add(item);
        }
        config.add(key, result);
    }
    private void tag(CommandSender sender, boolean add, String rawTag) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Only a player can tag a plot.");
            return;
        }
        SelectedPlot plot = requireSelected(player);
        if (plot == null) return;
        if (plot.savedName == null && !plot.original) {
            player.sendMessage("Save this new plot first with /metroplot save <name>, then add its config tags.");
            return;
        }
        if (rawTag == null || rawTag.isBlank()) {
            PendingInput input = PendingInput.tagName(plot, add);
            this.pending.put(player.getUniqueId(), input);
            player.sendMessage("Enter a tag to " + (add ? "add" : "remove")
                    + ": Clear, or a ContextType such as RESIDENTIAL, LOWRISE, HIGHRISE, INDUSTRIAL, FARM, FOREST, PARK, STREET, HIGHWAY, LANDMARK. Type 'cancel' to stop.");
            return;
        }
        if ("clear".equalsIgnoreCase(rawTag.trim())) {
            applyClearTag(player, plot, add);
            return;
        }
        ContextType context;
        try {
            context = ContextType.valueOf(rawTag.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException invalid) {
            player.sendMessage("Unknown context tag '" + rawTag + "'. Valid tags: "
                    + validContextTags());
            return;
        }
        if (context == ContextType.UNDEFINED || context == ContextType.DENSERESIDENTIAL_PRIMARY) {
            player.sendMessage(context.name() + " is an internal context and cannot be assigned as a schematic tag.");
            return;
        }
        applyTag(player, plot, add, context);
    }

    private void applyClearTag(Player player, SelectedPlot plot, boolean add) {
        try {
            Path configPath;
            if (plot.original && plot.savedName == null) {
                configPath = copyOriginalConfigForAuthoring(plot);
            } else {
                configPath = unincorporatedFolder().resolve(plot.savedName + ".json");
                if (!Files.isRegularFile(configPath)) {
                    if (!add) {
                        player.sendMessage("This new plot has no CONFIG.json, so its Clear tag is already absent.");
                        return;
                    }
                    beginNewConfigWizard(player, plot, null, true);
                    return;
                }
            }

            JsonObject root = readJsonObject(configPath);
            JsonElement clearValue = root.has("Clear") ? root.get("Clear") : root.get("clear");
            boolean current = clearValue != null && clearValue.isJsonPrimitive()
                    && clearValue.getAsBoolean();
            if (current == add) {
                player.sendMessage("Clear is already " + (add ? "true" : "false") + " on this schematic.");
                return;
            }

            // The public config key is intentionally capitalized exactly as
            // authored: "Clear": true. Accept legacy lowercase when reading,
            // but normalize every write to the documented spelling.
            root.remove("clear");
            root.addProperty("Clear", add);
            writeJsonAtomically(configPath, root);

            player.sendMessage((add ? "Added" : "Removed") + " custom build tag Clear: " + add
                    + " in " + configPath.toAbsolutePath());
            if (plot.original && plot.savedName == null) player.sendMessage("The original import CONFIG was not modified; this edited copy is under plugins/Metropolis/newimports.");
            player.sendMessage("Road selection now prefers Clear variants per RoadType, with ordinary variants as per-type fallbacks after restart/reimport.");
            player.sendMessage("The active in-memory schematic index is unchanged until the next Metropolis restart/reimport.");
        } catch (Exception failure) {
            player.sendMessage("Could not update the Clear build tag: " + failure.getMessage());
            plugin.getLogger().warning("Plot Clear tag update failed for " + player.getName() + ": " + failure);
        }
    }

    private void applyTag(Player player, SelectedPlot plot, boolean add, ContextType context) {
        try {
            Path configPath;
            if (plot.original && plot.savedName == null) {
                configPath = copyOriginalConfigForAuthoring(plot);
            } else {
                configPath = unincorporatedFolder().resolve(plot.savedName + ".json");
                if (!Files.isRegularFile(configPath)) {
                    if (!add) {
                        player.sendMessage("This new plot does not have a CONFIG.json yet. Use /metroplot tag add to create one.");
                        return;
                    }
                    beginNewConfigWizard(player, plot, context.name(), false);
                    return;
                }
                JsonObject sidecar = readJsonObject(configPath);
                if (!sidecar.has("schematicType")) {
                    if (!add) {
                        player.sendMessage("Complete this schematic's type and context first with /metroplot tag add " + context.name() + ".");
                        return;
                    }
                    beginNewConfigWizard(player, plot, context.name(), false);
                    return;
                }
            }

            JsonObject root = readJsonObject(configPath);
            JsonArray contexts = root.has("context") && root.get("context").isJsonArray()
                    ? root.getAsJsonArray("context") : new JsonArray();
            Set<String> values = new java.util.LinkedHashSet<>();
            for (JsonElement item : contexts) {
                if (item.isJsonPrimitive()) values.add(item.getAsString().toUpperCase(Locale.ROOT));
            }

            boolean changed = add ? values.add(context.name()) : values.remove(context.name());
            if (!changed) {
                player.sendMessage("Tag " + context.name() + " is already " + (add ? "present" : "absent")
                        + " on this schematic.");
                return;
            }
            JsonArray updated = new JsonArray();
            values.stream().sorted().forEach(updated::add);
            root.add("context", updated);
            writeJsonAtomically(configPath, root);

            player.sendMessage((add ? "Added " : "Removed ") + context.name()
                    + " in " + configPath.toAbsolutePath());
            if (plot.original && plot.savedName == null) player.sendMessage("The original import CONFIG was not modified; this edited copy is under plugins/Metropolis/newimports.");
            player.sendMessage("The active in-memory schematic index is unchanged until the next Metropolis restart/reimport.");
        } catch (Exception failure) {
            player.sendMessage("Could not update the schematic config: " + failure.getMessage());
            plugin.getLogger().warning("Plot config tag update failed for " + player.getName() + ": " + failure);
        }
    }
    private void beginNewConfigWizard(Player player, SelectedPlot plot, String firstContext, boolean clear) {
        PendingInput input = PendingInput.newConfig(plot);
        if (firstContext != null && !firstContext.isBlank()) input.contexts.add(firstContext);
        input.clear = clear;
        this.pending.put(player.getUniqueId(), input);
        player.sendMessage("Creating a new CONFIG.json for '" + plot.savedName + "'.");
        if (clear) player.sendMessage("Custom build tag: Clear: true");
        player.sendMessage("Question 1/3: What schematic type is this? Reply BUILD, ROAD, HIGHWAY, or FILLER. Type 'cancel' to stop.");
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onWizardChat(AsyncChatEvent event) {
        Player player = event.getPlayer();
        PendingMarkerEdit markerEdit = this.pendingMarkerEdits.get(player.getUniqueId());
        if (markerEdit != null) {
            event.setCancelled(true);
            String markerAnswer = PLAIN.serialize(event.message()).trim();
            Bukkit.getScheduler().runTask(plugin, () -> continueMarkerEdit(player, markerAnswer));
            return;
        }
        PendingInput input = this.pending.get(player.getUniqueId());
        if (input == null) return;
        event.setCancelled(true);
        String answer = PLAIN.serialize(event.message()).trim();
        Bukkit.getScheduler().runTask(plugin, () -> continueWizard(player, answer));
    }

    private void continueWizard(Player player, String answer) {
        PendingInput input = this.pending.get(player.getUniqueId());
        if (input == null) return;
        if ("cancel".equalsIgnoreCase(answer)) {
            this.pending.remove(player.getUniqueId());
            player.sendMessage("Plot command cancelled.");
            return;
        }
        if (answer.isBlank()) {
            player.sendMessage("Please enter a value, or type 'cancel'.");
            return;
        }

        try {
            switch (input.step) {
                case SAVE_NAME -> {
                    this.pending.remove(player.getUniqueId());
                    saveSelected(player, input.plot, answer);
                }
                case TAG_NAME -> {
                    this.pending.remove(player.getUniqueId());
                    tag(player, input.add, answer);
                }
                case SCHEMATIC_TYPE -> {
                    input.schematicType = SchematicType.valueOf(answer.toUpperCase(Locale.ROOT));
                    if (input.schematicType != SchematicType.BUILD
                            && input.schematicType != SchematicType.ROAD
                            && input.schematicType != SchematicType.HIGHWAY
                            && input.schematicType != SchematicType.FILLER) {
                        throw new IllegalArgumentException("Use BUILD, ROAD, HIGHWAY, or FILLER.");
                    }
                    input.step = WizardStep.CONTEXTS;
                    player.sendMessage("Question 2/3: Enter one or more context tags separated by commas ("
                            + validContextTags() + "). The requested " + input.contexts + " tag is already included.");
                }
                case CONTEXTS -> {
                    for (String part : answer.split("[, ]+")) {
                        if (part.isBlank()) continue;
                        ContextType context = ContextType.valueOf(part.toUpperCase(Locale.ROOT));
                        if (context == ContextType.UNDEFINED || context == ContextType.DENSERESIDENTIAL_PRIMARY) {
                            throw new IllegalArgumentException(context.name() + " is internal and cannot be assigned.");
                        }
                        input.contexts.add(context.name());
                    }
                    if (input.contexts.isEmpty()) throw new IllegalArgumentException("At least one context tag is required.");
                    if (input.schematicType == SchematicType.ROAD || input.schematicType == SchematicType.HIGHWAY) {
                        input.step = WizardStep.ROAD_TYPE;
                        player.sendMessage("Question 3/3: Enter the exact RoadType piece for this schematic. "
                                + (input.schematicType == SchematicType.ROAD ? "Use a STREET_ value." : "Use a HIGHWAY_ value.")
                                + " Example values: STREET_I_NS, STREET_C_NE, HIGHWAY_SIDE_N, HIGHWAY_TURN_NE.");
                    } else {
                        finishNewConfig(player, input, RoadType.NONE);
                    }
                }
                case ROAD_TYPE -> {
                    RoadType roadType = RoadType.valueOf(answer.toUpperCase(Locale.ROOT));
                    boolean correctFamily = input.schematicType == SchematicType.ROAD
                            ? roadType.name().startsWith("STREET_")
                            : roadType.name().startsWith("HIGHWAY_");
                    if (!correctFamily) throw new IllegalArgumentException(
                            "That RoadType does not match schematic type " + input.schematicType + ".");
                    finishNewConfig(player, input, roadType);
                }
            }
        } catch (IllegalArgumentException invalid) {
            player.sendMessage("That answer is not valid: " + invalid.getMessage() + " Try again, or type 'cancel'.");
        } catch (Exception failure) {
            this.pending.remove(player.getUniqueId());
            player.sendMessage("Could not create the new schematic config: " + failure.getMessage());
            plugin.getLogger().warning("New plot config wizard failed: " + failure);
        }
    }

    private void finishNewConfig(Player player, PendingInput input, RoadType roadType) throws IOException {
        Path schematic = unincorporatedFolder().resolve(input.plot.savedName + ".schem");
        if (!Files.isRegularFile(schematic)) {
            throw new IOException("Save the plot schematic first; missing " + schematic.getFileName());
        }
        Path config = unincorporatedFolder().resolve(input.plot.savedName + ".json");
        JsonObject root = Files.isRegularFile(config) ? readJsonObject(config) : new JsonObject();
        if (root.has("schematicType")) {
            throw new IOException("A complete config already exists at " + config.getFileName() + "; it was not overwritten.");
        }
        root.addProperty("buildName", input.plot.savedName);
        JsonArray names = new JsonArray();
        names.add(schematic.getFileName().toString());
        root.add("schematics", names);
        root.addProperty("schematicType", input.schematicType.name());
        JsonArray contexts = new JsonArray();
        input.contexts.stream().sorted().forEach(contexts::add);
        root.add("context", contexts);
        root.addProperty("roadType", roadType.name());
        boolean existingClear = root.has("Clear") && root.get("Clear").isJsonPrimitive()
                && root.get("Clear").getAsBoolean();
        root.addProperty("Clear", input.clear || existingClear);
        if (!root.has("groundLevelY")) root.addProperty("groundLevelY", 0);
        if (!root.has("rotate")) root.addProperty("rotate", true);
        if (!root.has("roadFacing")) root.addProperty("roadFacing", true);
        if (input.plot.cutoutScan != null) {
            boolean landmarkCutouts = input.contexts.contains("LANDMARK") || isLandmarkCutoutConfig(root);
            applyCutoutScan(root, input.plot.cutoutScan, landmarkCutouts);
        }
        writeJsonAtomically(config, root);

        this.pending.remove(player.getUniqueId());
        player.sendMessage("Created " + config.toAbsolutePath());
        player.sendMessage("New schematic context tags: " + String.join(", ", input.contexts.stream().sorted().toList()));
        player.sendMessage("Clear: " + input.clear);
        player.sendMessage("The .schem and .json remain unincorporated; neither was added to the live generator cache.");
    }

    private Path findOriginalConfig(SelectedPlot plot) throws IOException {
        Path recordedConfig = Path.of(plot.sourceConfigPath);
        Path cacheRoot = plugin.getDataFolder().toPath().resolve("cache").toAbsolutePath().normalize();
        Path importRoot = plugin.getDataFolder().toPath().resolve("import").toAbsolutePath().normalize();
        Path recordedAbsolute = recordedConfig.toAbsolutePath().normalize();

        // R59+ PlotWorld indexes persist the original source JSON path. Earlier
        // R47-R58 indexes stored a cache/CONFIG.json copy and use the legacy
        // byte-match recovery below.
        if (Files.isRegularFile(recordedConfig) && recordedAbsolute.startsWith(importRoot)
                && !recordedAbsolute.startsWith(cacheRoot)) {
            return recordedConfig;
        }

        Path cachedConfig = recordedConfig;
        List<Path> matches = new ArrayList<>();
        if (Files.isRegularFile(cachedConfig) && Files.isDirectory(importRoot)) {
            try (Stream<Path> files = Files.walk(importRoot)) {
                files.filter(Files::isRegularFile)
                        .filter(path -> path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".json"))
                        .filter(path -> sameBytes(path, cachedConfig))
                        .forEach(matches::add);
            }
        }
        if (matches.size() == 1) return matches.get(0);

        // If an older index referred to done/ or cache/, recover by the source
        // schematic name rather than ever treating those folders as inputs.
        List<Path> candidates = matches;
        if (candidates.isEmpty() && Files.isDirectory(importRoot)) {
            try (Stream<Path> files = Files.walk(importRoot)) {
                candidates = files.filter(Files::isRegularFile)
                        .filter(path -> path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".json"))
                        .toList();
            }
        }
        List<Path> namedMatches = candidates.stream().filter(path -> {
            try {
                JsonObject json = readJsonObject(path);
                JsonArray names = json.has("schematics") && json.get("schematics").isJsonArray()
                        ? json.getAsJsonArray("schematics") : new JsonArray();
                for (JsonElement element : names) {
                    String value = new java.io.File(element.getAsString()).getName();
                    if (value.equalsIgnoreCase(plot.schematicFileName)) return true;
                }
            } catch (Exception ignored) {
                return false;
            }
            return false;
        }).toList();
        if (namedMatches.size() == 1) return namedMatches.get(0);
        if (namedMatches.isEmpty()) {
            throw new IOException("Could not locate the original CONFIG in the immutable plugins/Metropolis/import folder for schematic "
                    + plot.schematicFileName + ". No done/ or cache/ source fallback is allowed.");
        }
        throw new IOException("Multiple original CONFIG files in import/ name this schematic; refusing to guess which source config to use.");
    }

    private Path originalAuthoringConfigPath(SelectedPlot plot, Path source) throws IOException {
        String base = safeFileName(plot.sourceName == null ? plot.schematicFileName : plot.sourceName);
        String sourceKey = Integer.toUnsignedString(source.toAbsolutePath().normalize().toString().hashCode(), 36);
        return unincorporatedFolder().resolve(".authoring-configs")
                .resolve(base + "-" + sourceKey + ".json");
    }

    private Path findWorkingOriginalConfig(SelectedPlot plot) throws IOException {
        Path source = findOriginalConfig(plot);
        Path authored = originalAuthoringConfigPath(plot, source);
        return Files.isRegularFile(authored) ? authored : source;
    }

    private Path copyOriginalConfigForAuthoring(SelectedPlot plot) throws IOException {
        Path source = findOriginalConfig(plot);
        Path destination = originalAuthoringConfigPath(plot, source);
        Files.createDirectories(destination.getParent());
        if (!Files.isRegularFile(destination)) Files.copy(source, destination);
        return destination;
    }

    private static boolean sameBytes(Path left, Path right) {
        try {
            return Files.mismatch(left, right) == -1L;
        } catch (IOException failure) {
            return false;
        }
    }

    private static JsonObject readJsonObject(Path path) throws IOException {
        String raw = Files.readString(path, StandardCharsets.UTF_8);
        JsonElement parsed = JsonParser.parseString(Nimmersatt.friss(raw));
        if (!parsed.isJsonObject()) throw new IOException("The config root must be a JSON object.");
        return parsed.getAsJsonObject();
    }

    private static void writeJsonAtomically(Path path, JsonObject json) throws IOException {
        writeTextAtomically(path, JSON.toJson(json) + System.lineSeparator());
    }

    private static void writeTextAtomically(Path path, String text) throws IOException {
        Path temp = path.resolveSibling(path.getFileName().toString() + ".metroplot-tmp");
        Files.writeString(temp, text, StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
        try {
            Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (java.nio.file.AtomicMoveNotSupportedException unsupported) {
            Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private SelectedPlot requireSelected(Player player) {
        if (this.resizing.contains(player.getUniqueId())) {
            player.sendMessage("Your claim is still being resized; wait for the terrain pass to finish.");
            return null;
        }
        SelectedPlot plot = this.selected.get(player.getUniqueId());
        if (player.isOp() && isPlotworld(player.getWorld())) {
            // Operators can work on a schematic simply by standing inside its
            // indexed footprint. Prefer the asset directly under the player
            // even when another plot was selected earlier in the session.
            try {
                PlotworldPlotIndex.Plot asset = PlotworldPlotIndex.at(player.getWorld(), player.getLocation());
                boolean sameAsset = asset != null && !asset.unclaimed && plot != null && plot.original
                        && plot.min.x() == asset.minX && plot.min.y() == asset.minY && plot.min.z() == asset.minZ
                        && plot.max.x() == asset.minX + asset.width - 1
                        && plot.max.y() == asset.minY + asset.height - 1
                        && plot.max.z() == asset.minZ + asset.length - 1;
                if (asset != null && !asset.unclaimed && !sameAsset) {
                    plot = SelectedPlot.original(player.getWorld(), asset);
                    plot.savedName = selectionMarkers.savedName(player.getWorld(),
                            plot.min.x(), plot.min.y(), plot.min.z(),
                            plot.max.x(), plot.max.y(), plot.max.z());
                    setWorldEditSelection(player, plot.min, plot.max);
                    this.selected.put(player.getUniqueId(), plot);
                    selectionMarkers.ensure(player.getWorld(),
                            plot.min.x(), plot.min.y(), plot.min.z(),
                            plot.max.x(), plot.max.y(), plot.max.z());
                    player.sendMessage("Automatically selected schematic plot '" + asset.sourceName
                            + "' from your standing position.");
                }
            } catch (Exception failure) {
                player.sendMessage("Could not automatically select the schematic plot under you: "
                        + failure.getMessage());
                return null;
            }
        }
        if (plot == null) {
            player.sendMessage("Stand inside a schematic plot or use /metroplot select.");
            return null;
        }
        if (plot.worldId == null || !plot.worldId.equals(player.getWorld().getUID())
                || !isPlotworld(player.getWorld())) {
            player.sendMessage("You must remain in " + PLOTWORLD_NAME + " to work on the selected plot.");
            return null;
        }
        if (!canEditSelectedPlot(player, plot)) return null;
        return plot;
    }

    private boolean canEditSelectedPlot(Player player, SelectedPlot plot) {
        if (player.isOp()) return true;
        if (!editProtection.isEditingEnabled(player)) {
            player.sendMessage("PlotWorld edit mode is OFF. Use /metroplot edit to turn it on.");
            return false;
        }
        if (plot.original || plot.plotId == null) {
            player.sendMessage("Server-reserved schematic plots are editable only by operators.");
            return false;
        }
        PlotArea area = PlotSquared.get().getPlotAreaManager()
                .getPlotArea(PLOTWORLD_NAME, PlotSquaredPlotworld.AREA_ID);
        if (area == null) {
            player.sendMessage("The PlotSquared area is unavailable; editing is disabled.");
            return false;
        }
        Plot selectedCell = area.getPlotAbs(plot.plotId);
        if (selectedCell == null || !editProtection.canEditPlot(player, selectedCell)) {
            player.sendMessage("Your PlotSquared ownership or trusted permission for this plot is no longer valid.");
            return false;
        }
        return true;
    }

    private void ensureSelectionStillMatches(Player player, SelectedPlot plot) throws Exception {
        if (!canEditSelectedPlot(player, plot)) {
            throw new IOException("PlotWorld editing is disabled or this player no longer has permission for the selected plot.");
        }
        Region current = currentWorldEditSelection(player);
        if (!(current instanceof CuboidRegion)
                || !current.getMinimumPoint().equals(plot.min)
                || !current.getMaximumPoint().equals(plot.max)) {
            throw new IOException("Your WorldEdit selection no longer matches the selected plot. Run /metroplot select again.");
        }
        validateRegion(player.getWorld(), current);
    }

    private static int selectionMinimumY(World world, CuboidRegion footprint) throws IOException {
        int maxY = world.getMaxHeight() - 2;
        long horizontalArea = (long) footprint.getWidth() * footprint.getLength();
        if (horizontalArea <= 0L) throw new IOException("The PlotSquared claim has invalid horizontal dimensions.");
        long permittedHeight = MAX_SELECTION_VOLUME / horizontalArea;
        if (permittedHeight < 1L) {
            throw new IOException("This PlotSquared claim is too large for a safe WorldEdit selection. Reduce the claim size before selecting it.");
        }
        int minY = (int) Math.max(world.getMinHeight(), (long) maxY - permittedHeight + 1L);
        int floorY = Math.min(PluginConfig.getBuildHeight(), world.getMaxHeight() - 2);
        if (minY > floorY) {
            throw new IOException("This claim is too wide to include the generated floor and below-floor build space within the 16-million-block selection limit. Reduce its size before selecting it.");
        }
        return minY;
    }

    /**
     * New plot selections are deliberately broad enough to build underground.
     * At save time the clipboard is cropped to actual authored blocks, so the
     * generated 200-stone/3-dirt/grass substrate is not exported as part of a
     * building. Air below the generated floor is part of the authored extent:
     * it preserves basements/tunnels and makes the copied cuboid retain their
     * excavated volume along with the remaining stone walls and floors.
     */
    private static Region deriveNewPlotExportRegion(World world, SelectedPlot plot) throws IOException {
        int floorY = Math.min(PluginConfig.getBuildHeight(), world.getMaxHeight() - 2);
        int minY = Integer.MAX_VALUE;
        int maxY = Integer.MIN_VALUE;
        for (int x = plot.min.x(); x <= plot.max.x(); x++) {
            for (int z = plot.min.z(); z <= plot.max.z(); z++) {
                for (int y = world.getMinHeight(); y <= world.getMaxHeight() - 2; y++) {
                    Material material = world.getBlockAt(x, y, z).getType();
                    // PlotWorld's generated land substrate is solid below floorY.
                    // Air below that plane can therefore only be a carved cave,
                    // basement or tunnel; include it so the clipboard preserves
                    // the void and the surrounding generated stone inside its bounds.
                    if (material.isAir()) {
                        if (y < floorY) {
                            minY = Math.min(minY, y);
                            maxY = Math.max(maxY, y);
                        }
                        continue;
                    }
                    if (isGeneratedPlotSubstrate(material, y, floorY)) continue;
                    minY = Math.min(minY, y);
                    maxY = Math.max(maxY, y);
                }
            }
        }
        if (minY == Integer.MAX_VALUE) {
            throw new IOException("No authored structure blocks were found in this claim. Build the schematic first; generated grass/dirt/stone substrate alone is not exported.");
        }
        BlockVector3 min = BlockVector3.at(plot.min.x(), minY, plot.min.z());
        BlockVector3 max = BlockVector3.at(plot.max.x(), maxY, plot.max.z());
        CuboidRegion result = new CuboidRegion(min, max);
        validateRegion(world, result);
        return result;
    }

    private static boolean isGeneratedPlotSubstrate(Material material, int y, int floorY) {
        if (y == floorY && material == Material.GRASS_BLOCK) return true;
        if (y >= floorY - 3 && y < floorY && material == Material.DIRT) return true;
        return y < floorY - 3 && (material == Material.STONE
                || material == Material.DEEPSLATE || material == Material.BEDROCK);
    }

    private static void validateRegion(World world, Region region) throws IOException {
        if (region.getMinimumPoint().y() < world.getMinHeight()
                || region.getMaximumPoint().y() >= world.getMaxHeight()
                || region.getVolume() < 1L || region.getVolume() > MAX_SELECTION_VOLUME) {
            throw new IOException("The selection is outside plotworld build height or exceeds the 16-million-block safety limit.");
        }
    }

    private static boolean isPlotworld(World world) {
        return world != null && PLOTWORLD_NAME.equals(world.getName());
    }

    private Path unincorporatedFolder() {
        return plugin.getDataFolder().toPath().resolve("newimports");
    }

    private static String safeFileName(String supplied) throws IOException {
        String name = supplied == null ? "" : supplied.trim();
        name = name.replaceAll("[\\\\/:*?\"<>|]", "_")
                .replaceAll("\\s+", "_")
                .replaceAll("[. ]+$", "");
        if (name.isBlank() || name.equals(".") || name.equals("..")) {
            throw new IOException("Enter a valid non-empty schematic name.");
        }
        if (name.length() > 80) throw new IOException("Schematic names must be 80 characters or fewer.");
        return name;
    }

    private static String validContextTags() {
        return Arrays.stream(ContextType.values())
                .filter(value -> value != ContextType.UNDEFINED
                        && value != ContextType.DENSERESIDENTIAL_PRIMARY)
                .map(Enum::name).sorted().reduce((a, b) -> a + ", " + b).orElse("");
    }

    private static final class CutoutScan {
        final List<BlockVector3> markerPositions;
        final List<CutoutMarkerLayout.Span> north;
        final List<CutoutMarkerLayout.Span> east;
        final List<CutoutMarkerLayout.Span> south;
        final List<CutoutMarkerLayout.Span> west;

        CutoutScan(List<BlockVector3> markerPositions,
                   List<CutoutMarkerLayout.Span> north,
                   List<CutoutMarkerLayout.Span> east,
                   List<CutoutMarkerLayout.Span> south,
                   List<CutoutMarkerLayout.Span> west) {
            this.markerPositions = List.copyOf(markerPositions);
            this.north = List.copyOf(north);
            this.east = List.copyOf(east);
            this.south = List.copyOf(south);
            this.west = List.copyOf(west);
        }

        boolean hasMarkers() {
            return !markerPositions.isEmpty();
        }

        String summary() {
            List<String> parts = new ArrayList<>();
            appendSummary(parts, "N", north);
            appendSummary(parts, "E", east);
            appendSummary(parts, "S", south);
            appendSummary(parts, "W", west);
            return parts.isEmpty() ? "none" : String.join(", ", parts);
        }

        private static void appendSummary(List<String> parts, String side,
                                          List<CutoutMarkerLayout.Span> spans) {
            for (CutoutMarkerLayout.Span span : spans) {
                parts.add(side + " start=" + span.startPoint() + " length=" + span.length());
            }
        }
    }

    private static final class SelectedPlot {
        final UUID worldId;
        final BlockVector3 min;
        final BlockVector3 max;
        final boolean original;
        final String sourceName;
        final String schematicFileName;
        final String sourceConfigPath;
        final PlotId plotId;
        String savedName;
        CutoutScan cutoutScan;

        private SelectedPlot(UUID worldId, BlockVector3 min, BlockVector3 max, boolean original,
                             String sourceName, String schematicFileName, String sourceConfigPath,
                             PlotId plotId) {
            this.worldId = worldId;
            this.min = min;
            this.max = max;
            this.original = original;
            this.sourceName = sourceName;
            this.schematicFileName = schematicFileName;
            this.sourceConfigPath = sourceConfigPath;
            this.plotId = plotId;
            this.savedName = null;
        }

        static SelectedPlot original(World world, PlotworldPlotIndex.Plot plot) {
            BlockVector3 min = BlockVector3.at(plot.minX, plot.minY, plot.minZ);
            BlockVector3 max = BlockVector3.at(plot.minX + plot.width - 1,
                    plot.minY + plot.height - 1, plot.minZ + plot.length - 1);
            return new SelectedPlot(world.getUID(), min, max, true, plot.sourceName,
                    plot.schematicFileName, plot.sourceConfigPath, null);
        }

        static SelectedPlot created(World world, BlockVector3 min, BlockVector3 max) {
            return new SelectedPlot(world.getUID(), min, max, false, null, null, null, null);
        }

        static SelectedPlot plotSquared(World world, BlockVector3 min, BlockVector3 max, PlotId plotId) {
            return new SelectedPlot(world.getUID(), min, max, false, null, null, null, plotId);
        }
    }

    private enum WizardStep {
        SAVE_NAME,
        TAG_NAME,
        SCHEMATIC_TYPE,
        CONTEXTS,
        ROAD_TYPE
    }

    private record PendingMarkerEdit(SelectedPlot plot,
                                     PlotworldSelectionMarkerService.MarkerRef marker) { }

    private static final class PendingInput {
        WizardStep step;
        final SelectedPlot plot;
        final boolean add;
        final Set<String> contexts = new HashSet<>();
        SchematicType schematicType;
        boolean clear;

        private PendingInput(WizardStep step, SelectedPlot plot, boolean add) {
            this.step = step;
            this.plot = plot;
            this.add = add;
        }

        static PendingInput saveName(SelectedPlot plot) {
            return new PendingInput(WizardStep.SAVE_NAME, plot, true);
        }

        static PendingInput tagName(SelectedPlot plot, boolean add) {
            return new PendingInput(WizardStep.TAG_NAME, plot, add);
        }

        static PendingInput newConfig(SelectedPlot plot) {
            return new PendingInput(WizardStep.SCHEMATIC_TYPE, plot, true);
        }
    }
}
