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
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

/**
 * Plot editing workflow for MetropolisPlotworld.
 *
 * Original catalogue plots are selected from the persistent exact footprint
 * index, independent of chunk count. New plots are selected from a user's
 * WorldEdit cuboid selection. Saves go only to unincorporated-schematics.
 */
public final class CommandMetroPlot implements CommandExecutor, TabCompleter, Listener {
    private static final String PLOTWORLD_NAME = CommandMetro.PLOTWORLD_NAME;
    private static final long MAX_SELECTION_VOLUME = 16_000_000L;
    // Distinct from the resin-brick claim outline and unmistakable against concrete pads.
    private static final Material CUTOUT_MARKER_MATERIAL = Material.POLISHED_BLACKSTONE_BRICK_SLAB;
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final PlainTextComponentSerializer PLAIN = PlainTextComponentSerializer.plainText();

    private final MetropolisPlugin plugin;
    private final Map<UUID, SelectedPlot> selected = new ConcurrentHashMap<>();
    private final Map<UUID, PendingInput> pending = new ConcurrentHashMap<>();
    private final Set<UUID> resizing = ConcurrentHashMap.newKeySet();

    public CommandMetroPlot(MetropolisPlugin plugin) {
        this.plugin = plugin;
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("metropolis.command")) {
            sender.sendMessage("You do not have permission to use /metroplot.");
            return true;
        }
        if (args.length == 0) {
            sender.sendMessage("Usage: /metroplot select | resize <north|south|east|west> <chunks> | save [name] | tag <add|remove> [CONTEXT]");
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
        sender.sendMessage("Usage: /metroplot select | resize <north|south|east|west> <chunks> | save [name] | tag <add|remove> [CONTEXT]");
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) return matching(List.of("select", "resize", "save", "tag"), args[0]);
        if (args.length == 2 && "resize".equalsIgnoreCase(args[0])) {
            return matching(List.of("north", "south", "east", "west"), args[1]);
        }
        if (args.length == 3 && "resize".equalsIgnoreCase(args[0])) {
            return matching(List.of("1", "2", "3", "4", "8", "16"), args[2]);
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

        try {
            PlotworldPlotIndex.Plot asset = PlotworldPlotIndex.at(player.getWorld(), player.getLocation());
            if (asset != null && !asset.unclaimed) {
                SelectedPlot selectedPlot = SelectedPlot.original(player.getWorld(), asset);
                setWorldEditSelection(player, selectedPlot.min, selectedPlot.max);
                this.selected.put(player.getUniqueId(), selectedPlot);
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
            if (DBFunc.SERVER.equals(owner)) {
                player.sendMessage("That PlotSquared plot is reserved for a Metropolis schematic. Stand inside the schematic footprint to select the original asset instead.");
                return;
            }
            if (owner != null && !owner.equals(player.getUniqueId())) {
                player.sendMessage("That PlotSquared plot is already claimed by another player.");
                return;
            }

            Set<CuboidRegion> regions = base.getRegions();
            if (regions.size() != 1) {
                player.sendMessage("This PlotSquared merge is not one rectangle. Select a rectangular merged plot before saving it as a schematic.");
                return;
            }
            CuboidRegion plotRegion = regions.iterator().next();
            int minY = Math.min(PluginConfig.getBuildHeight() + 1, player.getWorld().getMaxHeight() - 2);
            int maxY = player.getWorld().getMaxHeight() - 2;
            BlockVector3 min = BlockVector3.at(plotRegion.getMinimumPoint().x(), minY,
                    plotRegion.getMinimumPoint().z());
            BlockVector3 max = BlockVector3.at(plotRegion.getMaximumPoint().x(), maxY,
                    plotRegion.getMaximumPoint().z());
            SelectedPlot selectedPlot = SelectedPlot.plotSquared(player.getWorld(), min, max, base.getId());
            validateRegion(player.getWorld(), new CuboidRegion(min, max));
            setWorldEditSelection(player, selectedPlot.min, selectedPlot.max);
            this.selected.put(player.getUniqueId(), selectedPlot);

            player.sendMessage("Selected PlotSquared plot " + base.getId() + " ("
                    + plotRegion.getWidth() + "×" + plotRegion.getLength() + " blocks; "
                    + (base.isMerged() ? "merged" : "single cell") + ").");
            player.sendMessage("This selection follows PlotSquared's actual plot boundaries. Use /metroplot resize <north|south|east|west> <chunks> to merge more PlotSquared cells before building.");
            player.sendMessage("Build inside the selected region, place cutout marker slabs on its edge, then use /metroplot save <name>.");
        } catch (Exception failure) {
            player.sendMessage("Could not select the PlotSquared plot under you: " + failure.getMessage());
            plugin.getLogger().warning("PlotSquared selection failed for " + player.getName() + ": " + failure);
        }
    }

    /**
     * Grow an unused future-build claim by whole chunks only. The claim may
     * expand only when every other active/reserved plot still has a full
     * 16-block street between its one-block outline and the resized claim.
     */
    private void resize(CommandSender sender, String rawDirection, String rawChunks) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Only a player can resize a future-build claim.");
            return;
        }
        SelectedPlot selection = requireSelected(player);
        if (selection == null) return;
        if (selection.original || selection.savedName != null) {
            player.sendMessage("Only an unused, unbuilt future-build claim can be resized.");
            return;
        }

        final int chunks;
        try {
            chunks = Integer.parseInt(rawChunks);
        } catch (NumberFormatException invalid) {
            player.sendMessage("Chunk count must be a whole number from 1 to 16.");
            return;
        }
        if (chunks < 1 || chunks > 16) {
            player.sendMessage("Chunk count must be a whole number from 1 to 16.");
            return;
        }
        String direction = rawDirection.toLowerCase(Locale.ROOT);
        if (!List.of("north", "south", "east", "west").contains(direction)) {
            player.sendMessage("Choose north, south, east, or west.");
            return;
        }
        if (!resizing.add(player.getUniqueId())) {
            player.sendMessage("A claim resize is already running for you.");
            return;
        }

        try {
            World world = player.getWorld();
            List<PlotworldPlotIndex.Plot> plots = PlotworldPlotIndex.read(world);
            PlotworldPlotIndex.Plot target = plots.stream()
                    .filter(plot -> plot.unclaimed
                            && plot.minX == selection.min.x()
                            && plot.minY == selection.min.y()
                            && plot.minZ == selection.min.z()
                            && plot.width == selection.max.x() - selection.min.x() + 1
                            && plot.height == selection.max.y() - selection.min.y() + 1
                            && plot.length == selection.max.z() - selection.min.z() + 1)
                    .findFirst().orElse(null);
            if (target == null) {
                resizing.remove(player.getUniqueId());
                player.sendMessage("The selected region is not an indexed unused future-build claim. Stand in the lot and run /metroplot select first.");
                return;
            }
            if (hasPlacedBlocksAboveFloor(world, target)) {
                resizing.remove(player.getUniqueId());
                player.sendMessage("Resize rejected: this claim already contains blocks above its grass floor. Resize must happen before building so existing work is never erased.");
                return;
            }

            int delta = Math.multiplyExact(chunks, 16);
            int minX = target.minX;
            int minZ = target.minZ;
            int width = target.width;
            int length = target.length;
            switch (direction) {
                case "west" -> { minX = Math.subtractExact(minX, delta); width = Math.addExact(width, delta); }
                case "east" -> width = Math.addExact(width, delta);
                case "north" -> { minZ = Math.subtractExact(minZ, delta); length = Math.addExact(length, delta); }
                case "south" -> length = Math.addExact(length, delta);
                default -> throw new IllegalArgumentException("Unknown resize direction");
            }
            long selectionVolume = (long) width * target.height * length;
            if (selectionVolume < 1L || selectionVolume > MAX_SELECTION_VOLUME) {
                resizing.remove(player.getUniqueId());
                player.sendMessage("That claim size would exceed WorldEdit's 16-million-block selection safety limit.");
                return;
            }

            PlotworldPlotIndex.Plot expanded = new PlotworldPlotIndex.Plot(
                    target.sourceName, target.schematicFileName, target.cacheConfigPath,
                    minX, target.minY, minZ, width, target.height, length, true);
            for (PlotworldPlotIndex.Plot other : plots) {
                if (other == target) continue;
                if (!hasOneChunkStreetClearance(expanded, other)) {
                    resizing.remove(player.getUniqueId());
                    player.sendMessage("Resize rejected: it would leave less than one full 16-block stone-brick street between this claim and '"
                            + other.sourceName + "'. Choose another direction or a smaller chunk increase.");
                    return;
                }
            }

            List<PlotworldPlotIndex.Plot> updated = new ArrayList<>(plots.size());
            for (PlotworldPlotIndex.Plot plot : plots) updated.add(plot == target ? expanded : plot);
            player.sendMessage("Resizing " + target.sourceName + " by " + chunks
                    + " chunk(s) toward " + direction + ". The claim index will update after the grass pad and resin-brick outline are placed.");
            paintResizedClaim(player, world, target, expanded, updated);
        } catch (Exception failure) {
            resizing.remove(player.getUniqueId());
            player.sendMessage("Could not resize this claim: " + failure.getMessage());
            plugin.getLogger().warning("Plot claim resize failed for " + player.getName() + ": " + failure);
        }
    }

    private static boolean hasPlacedBlocksAboveFloor(World world, PlotworldPlotIndex.Plot plot) {
        int floorY = Math.min(ch.k42.metropolis.plugin.PluginConfig.getBuildHeight(),
                world.getMaxHeight() - 2);
        int minX = plot.minX;
        int maxX = plot.minX + plot.width;
        int minZ = plot.minZ;
        int maxZ = plot.minZ + plot.length;
        for (int x = minX; x < maxX; x++) {
            for (int z = minZ; z < maxZ; z++) {
                if (world.getHighestBlockYAt(x, z) > floorY) return true;
            }
        }
        return false;
    }

    private static boolean hasOneChunkStreetClearance(PlotworldPlotIndex.Plot a,
                                                        PlotworldPlotIndex.Plot b) {
        long gapX = -1L;
        long gapZ = -1L;
        long aEndX = (long) a.minX + a.width;
        long bEndX = (long) b.minX + b.width;
        if (aEndX <= b.minX) {
            gapX = (long) b.minX - aEndX - 2L;
        } else if (bEndX <= a.minX) {
            gapX = (long) a.minX - bEndX - 2L;
        }
        long aEndZ = (long) a.minZ + a.length;
        long bEndZ = (long) b.minZ + b.length;
        if (aEndZ <= b.minZ) {
            gapZ = (long) b.minZ - aEndZ - 2L;
        } else if (bEndZ <= a.minZ) {
            gapZ = (long) a.minZ - bEndZ - 2L;
        }
        return gapX >= SchematicPlotLayout.GAP_BLOCKS
                || gapZ >= SchematicPlotLayout.GAP_BLOCKS;
    }

    private void paintResizedClaim(Player player, World world,
                                   PlotworldPlotIndex.Plot oldPlot,
                                   PlotworldPlotIndex.Plot expanded,
                                   List<PlotworldPlotIndex.Plot> updatedIndex) {
        // Generate and paint the full 16-block road halo as well as the
        // claim outline. This matters when an edge claim grows into chunks
        // outside the original plotworld filler rectangle.
        int borderMinX = expanded.minX - SchematicPlotLayout.GAP_BLOCKS - 1;
        int borderMaxX = expanded.minX + expanded.width + SchematicPlotLayout.GAP_BLOCKS;
        int borderMinZ = expanded.minZ - SchematicPlotLayout.GAP_BLOCKS - 1;
        int borderMaxZ = expanded.minZ + expanded.length + SchematicPlotLayout.GAP_BLOCKS;
        int minChunkX = Math.floorDiv(borderMinX, 16);
        int maxChunkX = Math.floorDiv(borderMaxX, 16);
        int minChunkZ = Math.floorDiv(borderMinZ, 16);
        int maxChunkZ = Math.floorDiv(borderMaxZ, 16);
        List<Long> chunks = new ArrayList<>();
        for (int cx = minChunkX; cx <= maxChunkX; cx++) {
            for (int cz = minChunkZ; cz <= maxChunkZ; cz++) {
                chunks.add(((long) cx << 32) ^ (cz & 0xffffffffL));
            }
        }
        chunks.sort(Comparator.comparingInt((Long key) -> (int) (key >> 32))
                .thenComparingInt(key -> (int) (long) key));

        Slab outline = (Slab) Bukkit.createBlockData(Material.RESIN_BRICK_SLAB);
        outline.setType(Slab.Type.BOTTOM);
        int floorY = Math.min(ch.k42.metropolis.plugin.PluginConfig.getBuildHeight(),
                world.getMaxHeight() - 2);
        int outlineY = Math.min(floorY + 1, world.getMaxHeight() - 1);

        new org.bukkit.scheduler.BukkitRunnable() {
            private int cursor;

            @Override
            public void run() {
                try {
                    if (cursor < chunks.size()) {
                        long key = chunks.get(cursor++);
                        int chunkX = (int) (key >> 32);
                        int chunkZ = (int) key;
                        world.getChunkAt(chunkX, chunkZ);
                        int baseX = chunkX << 4;
                        int baseZ = chunkZ << 4;
                        for (int dx = 0; dx < 16; dx++) {
                            for (int dz = 0; dz < 16; dz++) {
                                int x = baseX + dx;
                                int z = baseZ + dz;
                                boolean inside = x >= expanded.minX && x < expanded.minX + expanded.width
                                        && z >= expanded.minZ && z < expanded.minZ + expanded.length;
                                if (inside) {
                                    world.getBlockAt(x, floorY, z).setType(Material.GRASS_BLOCK, false);
                                    world.getBlockAt(x, outlineY, z).setType(Material.AIR, false);
                                } else if (isOutlineCell(expanded, x, z)) {
                                    world.getBlockAt(x, outlineY, z).setBlockData(outline, false);
                                } else if (isWithinRoadHalo(expanded, x, z)
                                        && !belongsToAnotherPlot(updatedIndex, expanded, x, z)) {
                                    world.getBlockAt(x, floorY, z).setType(Material.STONE_BRICKS, false);
                                }
                            }
                        }
                        if (cursor % 32 == 0 || cursor == chunks.size()) {
                            player.sendMessage("Claim resize terrain: " + cursor + "/" + chunks.size()
                                    + " chunks painted.");
                        }
                        return;
                    }

                    PlotworldPlotIndex.replaceAll(world, updatedIndex);
                    SelectedPlot resizedSelection = SelectedPlot.created(world,
                            BlockVector3.at(expanded.minX, expanded.minY, expanded.minZ),
                            BlockVector3.at(expanded.minX + expanded.width - 1,
                                    expanded.minY + expanded.height - 1,
                                    expanded.minZ + expanded.length - 1));
                    selected.put(player.getUniqueId(), resizedSelection);
                    if (player.isOnline() && player.getWorld().getUID().equals(world.getUID())) {
                        setWorldEditSelection(player, resizedSelection.min, resizedSelection.max);
                    }
                    updateOpenLotLabel(world, expanded);
                    resizing.remove(player.getUniqueId());
                    player.sendMessage("Claim resized to " + (expanded.width / 16.0) + "×"
                            + (expanded.length / 16.0) + " chunks. The unused claim has a grass floor.");
                    player.sendMessage("You can now build inside the updated WorldEdit selection.");
                    cancel();
                } catch (Exception failure) {
                    resizing.remove(player.getUniqueId());
                    player.sendMessage("Claim resize stopped before the index was changed: " + failure.getMessage());
                    plugin.getLogger().warning("Claim resize painting failed: " + failure);
                    cancel();
                }
            }
        }.runTaskTimer(plugin, 1L, 1L);
    }

    private static boolean isWithinRoadHalo(PlotworldPlotIndex.Plot plot, int x, int z) {
        int minX = plot.minX - SchematicPlotLayout.GAP_BLOCKS - 1;
        int maxX = plot.minX + plot.width + SchematicPlotLayout.GAP_BLOCKS;
        int minZ = plot.minZ - SchematicPlotLayout.GAP_BLOCKS - 1;
        int maxZ = plot.minZ + plot.length + SchematicPlotLayout.GAP_BLOCKS;
        return x >= minX && x <= maxX && z >= minZ && z <= maxZ;
    }

    private static boolean belongsToAnotherPlot(List<PlotworldPlotIndex.Plot> plots,
                                                PlotworldPlotIndex.Plot resized,
                                                int x, int z) {
        for (PlotworldPlotIndex.Plot plot : plots) {
            if (plot == resized) continue;
            int minX = plot.minX - 1;
            int maxX = plot.minX + plot.width;
            int minZ = plot.minZ - 1;
            int maxZ = plot.minZ + plot.length;
            if (x >= minX && x <= maxX && z >= minZ && z <= maxZ) return true;
        }
        return false;
    }

    private static boolean isOutlineCell(PlotworldPlotIndex.Plot plot, int x, int z) {
        int left = plot.minX - 1;
        int right = plot.minX + plot.width;
        int north = plot.minZ - 1;
        int south = plot.minZ + plot.length;
        return (z == north || z == south) && x >= left && x <= right
                || (x == left || x == right) && z >= north && z <= south;
    }

    private static void updateOpenLotLabel(World world, PlotworldPlotIndex.Plot plot) {
        int number;
        try {
            number = Integer.parseInt(plot.sourceName.substring(plot.sourceName.lastIndexOf('#') + 1).trim());
        } catch (RuntimeException missingNumber) {
            return;
        }
        String prefix = String.format(Locale.ROOT, "OPEN LOT #%03d", number);
        TextDisplay match = null;
        for (TextDisplay display : world.getEntitiesByClass(TextDisplay.class)) {
            if (PLAIN.serialize(display.text()).startsWith(prefix)) {
                match = display;
                break;
            }
        }
        if (match == null) {
            match = world.spawn(new org.bukkit.Location(world,
                    plot.minX + plot.width / 2.0, ch.k42.metropolis.plugin.PluginConfig.getBuildHeight() + 2.5,
                    plot.minZ - 3.0), TextDisplay.class);
            match.setAlignment(TextDisplay.TextAlignment.CENTER);
            match.setLineWidth(160);
            match.setDefaultBackground(true);
            match.setShadowed(true);
            match.setSeeThrough(true);
            match.setBillboard(org.bukkit.entity.Display.Billboard.CENTER);
            match.setInvulnerable(true);
            match.setGravity(false);
            match.setPersistent(true);
        } else {
            match.teleport(new org.bukkit.Location(world,
                    plot.minX + plot.width / 2.0, ch.k42.metropolis.plugin.PluginConfig.getBuildHeight() + 2.5,
                    plot.minZ - 3.0));
        }
        match.text(Component.text(String.format(Locale.ROOT,
                "OPEN LOT #%03d  UNCLAIMED FUTURE LOT\nRESERVED | %d×%d CHUNKS\n%d×1×%d",
                number, plot.width / 16, plot.length / 16, plot.width, plot.length)));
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
        if (requestedName.isBlank()) requestedName = plot.original ? plot.sourceName : null;
        if (requestedName == null) {
            PendingInput input = PendingInput.saveName(plot);
            this.pending.put(player.getUniqueId(), input);
            player.sendMessage("This is a new plot and has no original schematic name. Enter a name for the .schem file in chat, or type 'cancel'.");
            return;
        }
        saveSelected(player, plot, requestedName);
    }

    private void saveSelected(Player player, SelectedPlot plot, String requestedName) {
        Path destination = null;
        Path configDestination = null;
        boolean wroteSchematic = false;
        try {
            ensureSelectionStillMatches(player, plot);
            String safeName = safeFileName(requestedName);
            Path folder = unincorporatedFolder();
            Files.createDirectories(folder);
            destination = folder.resolve(safeName + ".schem");
            configDestination = folder.resolve(safeName + ".json");
            if (Files.exists(destination) || Files.exists(configDestination)) {
                player.sendMessage("Not saved: " + safeName
                        + " already has a schematic or CONFIG.json in plugins/Metropolis/unincorporated-schematics. "
                        + "Choose another name; existing work is never overwritten.");
                return;
            }

            // Marker slabs are authored on the outer edge of the plot at the
            // selection's bottom Y. They are removed from the exported .schem
            // but remain in the editable plotworld as visible authoring cues.
            CutoutScan cutouts = scanCutoutMarkers(player.getWorld(), plot);
            Region region = new CuboidRegion(plot.min, plot.max);
            Clipboard clipboard = new BlockArrayClipboard(region);
            clipboard.setOrigin(plot.min);
            ForwardExtentCopy copy = new ForwardExtentCopy(
                    BukkitAdapter.adapt(player.getWorld()), region, clipboard, plot.min);
            copy.setCopyingEntities(false);
            copy.setCopyingBiomes(false);
            Operations.complete(copy);
            for (BlockVector3 marker : cutouts.markerPositions) {
                clipboard.setBlock(marker, BlockTypes.AIR.getDefaultState());
            }

            // Original plots receive a renamed CONFIG copy beside the saved
            // schematic. Source import files and the active cache are untouched.
            // A new plot with markers gets a partial config that the tag wizard
            // can complete without discarding its detected cutout arrays.
            JsonObject savedConfig = null;
            if (plot.original) {
                savedConfig = readJsonObject(findOriginalConfig(plot));
                savedConfig.addProperty("buildName", safeName);
                JsonArray names = new JsonArray();
                names.add(destination.getFileName().toString());
                savedConfig.add("schematics", names);
                if (cutouts.hasMarkers()) {
                    applyCutoutScan(savedConfig, cutouts, isLandmarkCutoutConfig(savedConfig));
                }
            } else if (cutouts.hasMarkers()) {
                savedConfig = new JsonObject();
                savedConfig.addProperty("buildName", safeName);
                JsonArray names = new JsonArray();
                names.add(destination.getFileName().toString());
                savedConfig.add("schematics", names);
                // Metadata is chosen by the tag wizard after save. Retain all
                // four detected sides provisionally; finishNewConfig() will
                // write the correct schema once it knows whether this is a
                // normal build (front-only cutouts) or a LANDMARK.
                applyCutoutScan(savedConfig, cutouts, true);
            }

            ClipboardFormat format = ClipboardFormats.findByFile(destination.toFile());
            if (format == null) throw new IOException("WorldEdit cannot write Sponge .schem files on this server.");
            try (OutputStream output = Files.newOutputStream(destination,
                    StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
                 ClipboardWriter writer = format.getWriter(output)) {
                writer.write(clipboard);
                wroteSchematic = true;
            } catch (Exception failure) {
                Files.deleteIfExists(destination);
                throw failure;
            }

            if (savedConfig != null) {
                try {
                    writeJsonAtomically(configDestination, savedConfig);
                } catch (Exception failure) {
                    Files.deleteIfExists(destination);
                    Files.deleteIfExists(configDestination);
                    throw failure;
                }
            }

            plot.savedName = safeName;
            plot.cutoutScan = cutouts;
            player.sendMessage("Saved " + destination.toAbsolutePath());
            if (cutouts.hasMarkers()) {
                player.sendMessage("Detected " + cutouts.markerPositions.size() + " "
                        + CUTOUT_MARKER_MATERIAL + " cutout marker slabs. Marker blocks were removed from the exported .schem.");
                player.sendMessage("Updated CONFIG cutouts: " + cutouts.summary()
                        + " in " + configDestination.toAbsolutePath());
            } else {
                player.sendMessage("No cutout marker slabs were found; any existing CONFIG cutout fields were preserved.");
            }
            if (plot.original) {
                player.sendMessage("A separate CONFIG.json copy was saved beside this unincorporated schematic; "
                        + "the original import/done files and cache were not changed.");
            } else if (cutouts.hasMarkers()) {
                player.sendMessage("A partial CONFIG.json was saved with the cutouts. Use /metroplot tag add <CONTEXT> "
                        + "to complete the schematic type and context.");
            } else {
                player.sendMessage("The schematic is unincorporated. Use /metroplot tag add <CONTEXT> to create its CONFIG.json.");
            }
        } catch (Exception failure) {
            if (wroteSchematic && destination != null) {
                try { Files.deleteIfExists(destination); } catch (IOException ignored) { }
            }
            player.sendMessage("Could not save the selected plot: " + failure.getMessage());
            plugin.getLogger().warning("Plot save failed for " + player.getName() + ": " + failure);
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
        int y = plot.min.y();

        if (isCutoutMarker(world, minX, y, minZ)
                || isCutoutMarker(world, maxX, y, minZ)
                || isCutoutMarker(world, minX, y, maxZ)
                || isCutoutMarker(world, maxX, y, maxZ)) {
            throw new IOException("Cutout marker slabs cannot occupy plot corners. Start a marker run one block in from a corner.");
        }

        List<Integer> northIndices = new ArrayList<>();
        List<Integer> eastIndices = new ArrayList<>();
        List<Integer> southIndices = new ArrayList<>();
        List<Integer> westIndices = new ArrayList<>();
        List<BlockVector3> positions = new ArrayList<>();

        for (int x = minX + 1; x < maxX; x++) {
            if (isCutoutMarker(world, x, y, minZ)) {
                northIndices.add(x - minX);
                positions.add(BlockVector3.at(x, y, minZ));
            }
            if (isCutoutMarker(world, x, y, maxZ)) {
                southIndices.add(x - minX);
                positions.add(BlockVector3.at(x, y, maxZ));
            }
        }
        for (int z = minZ + 1; z < maxZ; z++) {
            if (isCutoutMarker(world, maxX, y, z)) {
                eastIndices.add(z - minZ);
                positions.add(BlockVector3.at(maxX, y, z));
            }
            if (isCutoutMarker(world, minX, y, z)) {
                westIndices.add(z - minZ);
                positions.add(BlockVector3.at(minX, y, z));
            }
        }

        return new CutoutScan(positions,
                CutoutMarkerLayout.spans(CutoutMarkerLayout.Side.NORTH, maxX - minX + 1, northIndices),
                CutoutMarkerLayout.spans(CutoutMarkerLayout.Side.EAST, maxZ - minZ + 1, eastIndices),
                CutoutMarkerLayout.spans(CutoutMarkerLayout.Side.SOUTH, maxX - minX + 1, southIndices),
                CutoutMarkerLayout.spans(CutoutMarkerLayout.Side.WEST, maxZ - minZ + 1, westIndices));
    }

    private static boolean isCutoutMarker(World world, int x, int y, int z) {
        return world.getBlockAt(x, y, z).getType() == CUTOUT_MARKER_MATERIAL;
    }

    /**
     * Normal schematics use the legacy single-side "cutouts" array for the
     * source NORTH/front side. The four fixed-side arrays are reserved for
     * LANDMARK configs, which are guaranteed to have roads around each side.
     */
    private static void applyCutoutScan(JsonObject config, CutoutScan scan,
                                        boolean landmark) throws IOException {
        if (scan == null || !scan.hasMarkers()) return;

        if (!landmark && (!scan.east.isEmpty() || !scan.south.isEmpty() || !scan.west.isEmpty())) {
            throw new IOException("Only LANDMARK schematics can author cutouts on all four sides. "
                    + "For an ordinary build, place cutout marker slabs on its NORTH/front edge only.");
        }

        for (String key : List.of("cutouts", "cutoutN", "cutoutE", "cutoutS", "cutoutW")) {
            config.remove(key);
        }
        if (landmark) {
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
                configPath = findOriginalConfig(plot);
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
            if (plot.original && plot.savedName == null) {
                syncMatchingCacheConfigs(plot.cacheConfigPath, configPath, root);
            }

            player.sendMessage((add ? "Added" : "Removed") + " custom build tag Clear: " + add
                    + " in " + configPath.toAbsolutePath());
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
                configPath = findOriginalConfig(plot);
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
            if (plot.original && plot.savedName == null) {
                syncMatchingCacheConfigs(plot.cacheConfigPath, configPath, root);
            }

            player.sendMessage((add ? "Added " : "Removed ") + context.name()
                    + " in " + configPath.toAbsolutePath());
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
        if (input.plot.cutoutScan != null && input.plot.cutoutScan.hasMarkers()) {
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
        Path cachedConfig = Path.of(plot.cacheConfigPath);
        if (!Files.isRegularFile(cachedConfig)) {
            throw new IOException("The cached CONFIG.json recorded for this plot no longer exists: " + cachedConfig);
        }

        List<Path> matches = new ArrayList<>();
        for (String rootName : List.of("import", "done")) {
            Path root = plugin.getDataFolder().toPath().resolve(rootName);
            if (!Files.isDirectory(root)) continue;
            try (Stream<Path> files = Files.walk(root)) {
                files.filter(Files::isRegularFile)
                        .filter(path -> path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".json"))
                        .filter(path -> sameBytes(path, cachedConfig))
                        .forEach(matches::add);
            }
        }
        if (matches.isEmpty()) {
            throw new IOException("Could not find the original CONFIG.json in plugins/Metropolis/import or done. "
                    + "The cached copy was not edited in place.");
        }
        if (matches.size() == 1) return matches.get(0);

        // A shared config may have been copied to multiple folders. Prefer the
        // original whose schematics array names this exact source schematic.
        List<Path> namedMatches = matches.stream().filter(path -> {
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
        throw new IOException("Multiple identical original CONFIG.json files match this schematic; refusing to guess which source config to edit.");
    }

    private void syncMatchingCacheConfigs(String cacheConfigPath, Path originalConfig, JsonObject updated) throws IOException {
        Path cacheRoot = plugin.getDataFolder().toPath().resolve("cache");
        if (!Files.isDirectory(cacheRoot)) return;
        byte[] oldBytes = Files.readAllBytes(Path.of(cacheConfigPath));
        String serialized = JSON.toJson(updated) + System.lineSeparator();
        try (Stream<Path> files = Files.walk(cacheRoot)) {
            for (Path path : files.filter(Files::isRegularFile)
                    .filter(file -> "CONFIG.json".equalsIgnoreCase(file.getFileName().toString())).toList()) {
                if (path.equals(Path.of(cacheConfigPath))) continue;
                if (Arrays.equals(Files.readAllBytes(path), oldBytes)) {
                    writeTextAtomically(path, serialized);
                }
            }
        }
        writeTextAtomically(Path.of(cacheConfigPath), serialized);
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
        if (plot == null) {
            player.sendMessage("Select a plot first with /metroplot select.");
            return null;
        }
        if (plot.worldId == null || !plot.worldId.equals(player.getWorld().getUID())
                || !isPlotworld(player.getWorld())) {
            player.sendMessage("You must remain in " + PLOTWORLD_NAME + " to work on the selected plot.");
            return null;
        }
        return plot;
    }

    private void ensureSelectionStillMatches(Player player, SelectedPlot plot) throws Exception {
        Region current = currentWorldEditSelection(player);
        if (!(current instanceof CuboidRegion)
                || !current.getMinimumPoint().equals(plot.min)
                || !current.getMaximumPoint().equals(plot.max)) {
            throw new IOException("Your WorldEdit selection no longer matches the selected plot. Run /metroplot select again.");
        }
        validateRegion(player.getWorld(), current);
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
        return plugin.getDataFolder().toPath().resolve("unincorporated-schematics");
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
        final String cacheConfigPath;
        final PlotId plotId;
        String savedName;
        CutoutScan cutoutScan;

        private SelectedPlot(UUID worldId, BlockVector3 min, BlockVector3 max, boolean original,
                             String sourceName, String schematicFileName, String cacheConfigPath,
                             PlotId plotId) {
            this.worldId = worldId;
            this.min = min;
            this.max = max;
            this.original = original;
            this.sourceName = sourceName;
            this.schematicFileName = schematicFileName;
            this.cacheConfigPath = cacheConfigPath;
            this.plotId = plotId;
            this.savedName = null;
        }

        static SelectedPlot original(World world, PlotworldPlotIndex.Plot plot) {
            BlockVector3 min = BlockVector3.at(plot.minX, plot.minY, plot.minZ);
            BlockVector3 max = BlockVector3.at(plot.minX + plot.width - 1,
                    plot.minY + plot.height - 1, plot.minZ + plot.length - 1);
            return new SelectedPlot(world.getUID(), min, max, true, plot.sourceName,
                    plot.schematicFileName, plot.cacheConfigPath, null);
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
