package ch.k42.metropolis.commands;

import ch.k42.metropolis.grid.urbanGrid.clipboard.ClipboardProvider;
import ch.k42.metropolis.grid.urbanGrid.clipboard.FileClipboard;
import ch.k42.metropolis.grid.urbanGrid.config.SchematicConfig;
import ch.k42.metropolis.grid.urbanGrid.enums.ContextType;
import ch.k42.metropolis.grid.urbanGrid.enums.SchematicType;
import ch.k42.metropolis.plugin.PluginConfig;
import ch.k42.metropolis.plugin.MetropolisPlugin;
import com.sk89q.worldedit.EditSession;
import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardFormat;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardFormats;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardReader;
import com.sk89q.worldedit.function.operation.Operation;
import com.sk89q.worldedit.function.operation.ForwardExtentCopy;
import com.sk89q.worldedit.function.operation.Operations;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.regions.Region;
import com.sk89q.worldedit.regions.CuboidRegion;
import com.sk89q.worldedit.util.SideEffect;
import com.sk89q.worldedit.util.SideEffectSet;
import com.sk89q.worldedit.session.ClipboardHolder;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Difficulty;
import org.bukkit.GameRule;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.data.type.Slab;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import net.kyori.adventure.text.Component;

/** Root for /metro subcommands. The claim workflow is intentionally separate. */
public final class CommandMetro implements CommandExecutor {
    public static final String PLOTWORLD_NAME = "plotworld";
    private static final String COMPLETE_MARKER = ".metropolis-plotworld-complete";
    private static final String ACTIVE_MARKER = ".metropolis-plotworld-in-progress";
    // Deterministic asset order, fixed-size paste atoms, time-bounded tick batches.
    private static final long PLOTWORLD_TICK_BUDGET_NANOS = 4_000_000L;
    private static final int MAX_PLOTWORLD_ATOMS_PER_TICK = 48;
    private static final int PASTE_ATOM_HEIGHT = 16;

    private final MetropolisPlugin plugin;
    private boolean building;
    private PlotworldBuild activePlotworldBuild;
    private final Set<UUID> pendingForceTeleportPlayers = new LinkedHashSet<>();

    public CommandMetro(MetropolisPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("metropolis.command")) {
            sender.sendMessage("You do not have permission to use /metro.");
            return true;
        }
        if ((args.length != 1 && args.length != 2)
                || !"plotworld".equalsIgnoreCase(args[0])
                || (args.length == 2 && !"-f".equalsIgnoreCase(args[1]))) {
            sender.sendMessage("Usage: /metro plotworld [-f]");
            return true;
        }
        if (building) {
            if (args.length == 2) {
                requestForceTeleport(sender);
            } else {
                sender.sendMessage("The schematic plotworld is already being built. Use /metro plotworld -f to teleport as soon as its safe spawn is ready.");
            }
            return true;
        }
        startPlotworld(sender, args.length == 2);
        return true;
    }

    private void requestForceTeleport(CommandSender requester) {
        if (!(requester instanceof Player player)) {
            requester.sendMessage("Plotworld: -f can only teleport a player; the build continues unchanged.");
            return;
        }
        if (activePlotworldBuild != null) {
            activePlotworldBuild.requestForceTeleport(player);
            return;
        }
        pendingForceTeleportPlayers.add(player.getUniqueId());
        player.sendMessage("Plotworld: -f request queued. You will be teleported as soon as the plotworld and safe spawn are ready; placement can continue afterward.");
    }

    private void startPlotworld(CommandSender sender, boolean forceTeleport) {
        if (building) {
            sender.sendMessage("The schematic plotworld is already being built.");
            return;
        }

        File worldFolder = new File(Bukkit.getWorldContainer(), PLOTWORLD_NAME);
        World existing = Bukkit.getWorld(PLOTWORLD_NAME);
        File completeMarker = new File(worldFolder, COMPLETE_MARKER);
        if (existing != null || worldFolder.exists()) {
            if (completeMarker.isFile()) {
                if (existing != null && !(existing.getGenerator() instanceof PlotworldChunkGenerator)) {
                    if (!existing.getPlayers().isEmpty() || !Bukkit.unloadWorld(existing, true)) {
                        sender.sendMessage("The saved plotworld is loaded with a different generator and cannot be safely reattached while players are inside it.");
                        return;
                    }
                    existing = null;
                }
                if (existing == null) {
                    WorldCreator saved = new WorldCreator(PLOTWORLD_NAME);
                    saved.environment(World.Environment.NORMAL);
                    saved.generateStructures(false);
                    saved.generator(new PlotworldChunkGenerator(plugin));
                    existing = Bukkit.createWorld(saved);
                }
                if (existing != null) {
                    sender.sendMessage("The plotworld already exists. Existing edits were preserved.");
                    teleport(sender, existing);
                } else {
                    sender.sendMessage("The saved plotworld exists, but Paper could not load it. Check the server log.");
                }
            } else {
                // A previous build may have been interrupted after the player
                // already entered the world. Never strand players by demanding
                // deletion of that folder: load the saved partial world with
                // the same generator and let them return to inspect their work.
                if (existing != null && !(existing.getGenerator() instanceof PlotworldChunkGenerator)) {
                    sender.sendMessage("The existing partial plotworld is loaded with a different generator. It was left untouched; no files were deleted.");
                    return;
                }
                if (existing == null) {
                    WorldCreator partial = new WorldCreator(PLOTWORLD_NAME);
                    partial.environment(World.Environment.NORMAL);
                    partial.generateStructures(false);
                    partial.generator(new PlotworldChunkGenerator(plugin));
                    existing = Bukkit.createWorld(partial);
                }
                if (existing != null) {
                    boolean interrupted = new File(worldFolder, ACTIVE_MARKER).isFile();
                    sender.sendMessage("The plotworld is incomplete" + (interrupted ? " (an in-progress marker remains)" : " (no completion marker exists)")
                            + ". Existing edits were preserved. Opening the saved partial world; nothing was deleted and schematic placement was not restarted.");
                    teleport(sender, existing);
                } else {
                    sender.sendMessage("The partial plotworld folder was preserved, but Paper could not load it. Check the server log; do not delete the folder.");
                }
            }
            return;
        }

        this.building = true;
        pendingForceTeleportPlayers.clear();
        activePlotworldBuild = null;
        if (forceTeleport && sender instanceof Player player) {
            pendingForceTeleportPlayers.add(player.getUniqueId());
        }
        sender.sendMessage("Plotworld: scanning schematic cache and matching original source files. Progress will be reported to chat and the server console.");
        plugin.getLogger().info("Plotworld: beginning schematic cache inventory scan.");

        // Cache enumeration and original-file hashing are filesystem work. Do
        // not hold the Paper main thread while scanning thousands of schematics.
        org.bukkit.scheduler.BukkitTask discoveryProgress = null;
        try {
            discoveryProgress = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
                String message = "Plotworld: still scanning cache folders and hashing original schematic files.";
                sender.sendMessage(message);
                plugin.getLogger().info(message);
            }, 100L, 200L);
            final org.bukkit.scheduler.BukkitTask progressTask = discoveryProgress;
            Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
                try {
                    ClipboardProvider provider = plugin.getClipboardProvider();
                    List<File> schematics = provider == null ? List.of() : provider.getInitialSchematicFiles();
                    validatePlotworldSources(schematics);
                    List<File> discovered = List.copyOf(schematics);
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        progressTask.cancel();
                        if (!plugin.isEnabled()) {
                            building = false;
                            pendingForceTeleportPlayers.clear();
                            return;
                        }
                        String message = "Plotworld: discovered " + discovered.size()
                                + " source schematics; beginning dimension measurement.";
                        sender.sendMessage(message);
                        plugin.getLogger().info(message);
                        PlotworldBuild build = new PlotworldBuild(sender, discovered,
                                new LinkedHashSet<>(pendingForceTeleportPlayers));
                        activePlotworldBuild = build;
                        pendingForceTeleportPlayers.clear();
                        build.runTaskTimer(plugin, 1L, 1L);
                    });
                } catch (Exception failure) {
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        progressTask.cancel();
                        building = false;
                        pendingForceTeleportPlayers.clear();
                        activePlotworldBuild = null;
                        String message = "Plotworld source scan failed; no world was created: " + failure.getMessage();
                        sender.sendMessage(message);
                        plugin.getLogger().severe(message);
                        plugin.getLogger().severe("Plotworld source scan exception: " + failure);
                    });
                }
            });
        } catch (RuntimeException schedulingFailure) {
            if (discoveryProgress != null) discoveryProgress.cancel();
            building = false;
            pendingForceTeleportPlayers.clear();
            activePlotworldBuild = null;
            sender.sendMessage("Plotworld source scan could not be scheduled: " + schedulingFailure.getMessage());
            plugin.getLogger().severe("Plotworld source scan could not be scheduled: " + schedulingFailure);
        }
    }

    /**
     * Validate the complete source inventory before creating the world. A
     * missing file, invalid config, duplicate source, or unsupported format
     * must not leave a half-built plotworld that needs manual folder removal.
     * Clipboard payloads are parsed immediately before their individual paste
     * so all clipboard data is never retained as a second in-memory copy.
     */
    private static void validatePlotworldSources(List<File> schematics) throws IOException {
        if (schematics == null || schematics.isEmpty()) {
            throw new IOException("No imported schematics were found. Check plugins/Metropolis/cache and the WorldEdit dependency.");
        }

        Set<String> seen = new HashSet<>();
        for (File schematic : schematics) {
            if (schematic == null || !schematic.isFile() || !schematic.canRead() || schematic.length() == 0L) {
                throw new IOException("Missing, unreadable, or empty schematic source: " + schematic);
            }
            String canonical = schematic.getCanonicalPath();
            if (!seen.add(canonical)) {
                throw new IOException("The same original schematic was selected more than once: " + canonical);
            }
            if (ClipboardFormats.findByFile(schematic) == null) {
                throw new IOException("Unsupported schematic format: " + schematic.getName());
            }
            File configFile = new File(schematic.getParentFile(), "CONFIG.json");
            if (!configFile.isFile() || SchematicConfig.fromFile(configFile) == null) {
                throw new IOException("Missing or invalid CONFIG.json beside " + schematic.getName());
            }
        }
    }

    private static void configureWorld(World world) {
        world.setDifficulty(Difficulty.PEACEFUL);
        world.setSpawnFlags(false, false);
        world.setTime(6000L);
        world.setStorm(false);
        world.setThundering(false);
        world.setGameRule(GameRule.DO_DAYLIGHT_CYCLE, false);
        world.setGameRule(GameRule.DO_WEATHER_CYCLE, false);
        world.setGameRule(GameRule.DO_MOB_SPAWNING, false);
        world.setGameRule(GameRule.DO_FIRE_TICK, false);
        world.setSpawnLocation(8, PluginConfig.getBuildHeight() + 1, 8);
        world.getChunkAt(0, 0);
    }

    private static void teleport(CommandSender sender, World world) {
        if (sender instanceof Player player && player.getWorld() != world) {
            player.teleport(world.getSpawnLocation());
        }
    }

    private final class PlotworldBuild extends org.bukkit.scheduler.BukkitRunnable {
        private final CommandSender sender;
        private final List<File> files;
        private final Set<UUID> forceTeleportPlayers;
        private final List<PlotEntry> prepared = new ArrayList<>();
        private final List<PlotEntry> activePlots = new ArrayList<>();
        private final List<ReservedEntry> reservedPlots = new ArrayList<>();
        private final Map<Long, List<FloorRect>> claimedFootprintsByChunk = new HashMap<>();
        private final List<Long> fillerChunkQueue = new ArrayList<>();

        private int minFootprintChunkX = Integer.MAX_VALUE;
        private int maxFootprintChunkX = Integer.MIN_VALUE;
        private int minFootprintChunkZ = Integer.MAX_VALUE;
        private int maxFootprintChunkZ = Integer.MIN_VALUE;

        private volatile int prepareIndex;
        private boolean preflightPending;
        private boolean currentClipboardLoadPending;
        private int activeIndex;
        private int reservedIndex;
        private int fillerIndex;
        private int reservedCount;
        private int processedSlices;
        private boolean layoutPending;
        private long lastProgressReportNanos;
        private World world;
        private File activeMarker;
        private boolean worldReady;

        private PlotEntry currentPlot;
        private com.sk89q.worldedit.extent.clipboard.Clipboard currentClipboard;
        private BlockVector3 currentSourceMin;
        private int currentBottomY;
        private List<ChunkSlice> currentSlices;
        private int currentSliceIndex;
        private List<Long> currentStripeChunks;
        private int currentStripeIndex;
        private List<Long> currentBorderChunks;
        private int currentBorderIndex;

        private ReservedEntry currentReserved;
        private final Slab lowerBorderSlab;

        private PlotworldBuild(CommandSender sender, List<File> files, Set<UUID> forceTeleportPlayers) {
            this.sender = sender;
            this.files = new ArrayList<>(files);
            this.forceTeleportPlayers = new LinkedHashSet<>(forceTeleportPlayers);
            this.lowerBorderSlab = (Slab) Bukkit.createBlockData(Material.RESIN_BRICK_SLAB);
            this.lowerBorderSlab.setType(Slab.Type.BOTTOM);
        }

        private void requestForceTeleport(Player player) {
            forceTeleportPlayers.add(player.getUniqueId());
            if (worldReady && world != null) {
                player.sendMessage("Plotworld: -f accepted; teleporting now while schematic placement continues.");
                teleport(player, world);
                forceTeleportPlayers.remove(player.getUniqueId());
            } else {
                player.sendMessage("Plotworld: -f request queued. You will be teleported as soon as the safe plotworld spawn is ready; placement can continue afterward.");
            }
        }

        private void teleportForceRequestedPlayers() {
            if (!worldReady || world == null || forceTeleportPlayers.isEmpty()) return;
            for (UUID playerId : new ArrayList<>(forceTeleportPlayers)) {
                Player player = Bukkit.getPlayer(playerId);
                if (player == null) continue;
                if (player.getWorld() != world) {
                    player.sendMessage("Plotworld: teleporting now while schematic placement continues.");
                    teleport(player, world);
                }
                forceTeleportPlayers.remove(playerId);
            }
        }

        @Override
        public void run() {
            if (!plugin.isEnabled()) {
                cancel();
                building = false;
                activePlotworldBuild = null;
                pendingForceTeleportPlayers.clear();
                return;
            }
            try {
                if (worldReady) teleportForceRequestedPlayers();
                reportProgressIfDue();
                if (!worldReady) {
                    if (!preflightPending && !layoutPending) startPreflightAsync();
                    return;
                }

                // The ordered asset/atom stream is fixed. Runtime budget only
                // partitions that stream across ticks; it never changes output.
                long deadline = System.nanoTime() + PLOTWORLD_TICK_BUDGET_NANOS;
                int atomsThisTick = 0;
                while (atomsThisTick < MAX_PLOTWORLD_ATOMS_PER_TICK
                        && (atomsThisTick == 0 || System.nanoTime() < deadline)) {
                    if (activeIndex < activePlots.size()) {
                        processActivePlot();
                        atomsThisTick++;
                        if (currentClipboardLoadPending) break;
                        continue;
                    }
                    if (reservedIndex < reservedPlots.size()) {
                        processReservedPlot();
                        atomsThisTick++;
                        continue;
                    }
                    if (fillerIndex < fillerChunkQueue.size()) {
                        processFillerChunk();
                        atomsThisTick++;
                        continue;
                    }
                    finish();
                    return;
                }
            } catch (Exception failure) {
                failBuild(failure);
            }
        }

        private void failBuild(Exception failure) {
            cancel();
            building = false;
            activePlotworldBuild = null;
            pendingForceTeleportPlayers.clear();
            String message = "Plotworld build stopped safely: " + failure.getMessage()
                    + ". The incomplete plotworld was not marked complete; no source schematics were changed.";
            sender.sendMessage(message);
            plugin.getLogger().severe(message);
            failure.printStackTrace();
            if (world != null) writeFailureMarker(world, failure);
        }

        private void reportProgressIfDue() {
            long now = System.nanoTime();
            if (lastProgressReportNanos != 0L
                    && now - lastProgressReportNanos < 10_000_000_000L) return;
            lastProgressReportNanos = now;

            String stage;
            if (!worldReady) {
                if (prepareIndex < files.size()) {
                    stage = "measuring schematic dimensions " + prepareIndex + "/" + files.size();
                } else if (layoutPending) {
                    stage = "packing chunk-aligned plot positions for " + prepared.size()
                            + " populated schematics and " + reservedCount + " empty plots (worker thread)";
                } else {
                    stage = "preparing layout";
                }
            } else if (activeIndex < activePlots.size()) {
                String current = currentPlot == null ? "loading next schematic"
                        : currentPlot.file.getName();
                int sliceDone = currentSlices == null ? 0 : currentSliceIndex;
                int sliceTotal = currentSlices == null ? 0 : currentSlices.size();
                stage = "placing populated plots " + activeIndex + "/" + activePlots.size()
                        + "; current=" + current + "; current 16-high paste atoms=" + sliceDone + "/" + sliceTotal
                        + "; total paste atoms completed=" + processedSlices;
            } else if (reservedIndex < reservedPlots.size()) {
                stage = "outlining empty plots " + reservedIndex + "/" + reservedPlots.size();
            } else if (fillerIndex < fillerChunkQueue.size()) {
                stage = "finishing stone-brick street chunks " + fillerIndex
                        + "/" + fillerChunkQueue.size();
            } else {
                stage = "finalizing completion marker and spawn";
            }

            String message = "Plotworld progress [" + PLOTWORLD_NAME + "]: " + stage + ".";
            plugin.getLogger().info(message);
            sender.sendMessage(message);
        }

        /**
         * Inspect the ordered asset catalogue off-thread. Only dimensions and
         * metadata are retained here; a full clipboard is loaded off-thread
         * again only when its deterministic paste position is ready.
         */
        private void startPreflightAsync() {
            if (preflightPending || layoutPending || worldReady) return;
            preflightPending = true;
            try {
                Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
                    try {
                        for (int i = 0; i < files.size(); i++) {
                            prepared.add(readPlotMetadata(files.get(i), i));
                            prepareIndex = i + 1;
                        }
                        Bukkit.getScheduler().runTask(plugin, () -> {
                            if (!plugin.isEnabled()) return;
                            preflightPending = false;
                            beginLayoutAsync();
                        });
                    } catch (Exception failure) {
                        Bukkit.getScheduler().runTask(plugin, () -> {
                            preflightPending = false;
                            failBuild(failure);
                        });
                    }
                });
            } catch (RuntimeException schedulingFailure) {
                preflightPending = false;
                throw schedulingFailure;
            }
        }

        private PlotEntry readPlotMetadata(File file, int catalogueOrder) throws Exception {
            File configFile = new File(file.getParentFile(), "CONFIG.json");
            SchematicConfig config = SchematicConfig.fromFile(configFile);
            if (config == null) throw new IOException("Missing or invalid CONFIG.json beside " + file.getName());
            ClipboardFormat format = ClipboardFormats.findByFile(file);
            if (format == null) throw new IOException("Unrecognised schematic format: " + file.getName());

            com.sk89q.worldedit.extent.clipboard.Clipboard clipboard =
                    FileClipboard.getCachedSchematic(file);
            if (clipboard == null) {
                try (ClipboardReader reader = format.getReader(new FileInputStream(file))) {
                    clipboard = reader.read();
                }
                FileClipboard.cacheSchematic(file, clipboard);
            }
            Region region = clipboard.getRegion();
            int width = region.getWidth();
            int height = region.getHeight();
            int length = region.getLength();
            ContextType primary = primaryContext(config);
            String variantKey = config.getVariantKey();
            if (variantKey == null || variantKey.isBlank()) variantKey = config.getBuildName();
            if (variantKey == null || variantKey.isBlank()) variantKey = file.getName();
            return new PlotEntry(file, config, configFile, width, height, length,
                    primary, variantKey, config.getSchematicType(), catalogueOrder);
        }

        private ContextType primaryContext(SchematicConfig config) {
            try {
                List<ContextType> contexts = config.getContext();
                if (contexts != null) {
                    for (ContextType context : contexts) {
                        if (context != null && context != ContextType.UNDEFINED
                                && context != ContextType.DENSERESIDENTIAL_PRIMARY) {
                            return context;
                        }
                    }
                }
            } catch (RuntimeException ignored) {
                // Missing context metadata is kept in a final UNDEFINED family.
            }
            return ContextType.UNDEFINED;
        }

        private void beginLayoutAsync() {
            layoutPending = true;
            List<PlotEntry> sourceSnapshot = List.copyOf(prepared);
            int requestedReservedCount = Math.max(48, Math.min(256, sourceSnapshot.size() * 2));
            reservedCount = requestedReservedCount;
            String queuedMessage = "Plotworld: measured " + sourceSnapshot.size()
                    + " schematic footprints; allocating BUILD, FILLER and other types into a blank rectangular chunk grid, plus "
                    + requestedReservedCount + " empty plots off-thread.";
            sender.sendMessage(queuedMessage);
            plugin.getLogger().info(queuedMessage);

            try {
                Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
                    try {
                        List<SchematicPlotLayout.Request> requests = new ArrayList<>();
                        Map<String, PlotEntry> activeByKey = new HashMap<>();
                        for (PlotEntry entry : sourceSnapshot) {
                            String key = entry.file.getCanonicalPath();
                            SchematicPlotLayout.Request request = new SchematicPlotLayout.Request(
                                    key, entry.variantKey, entry.context, entry.schematicType,
                                    entry.width, entry.height, entry.length, false, entry.catalogueOrder);
                            requests.add(request);
                            activeByKey.put(key, entry);
                        }

                        List<int[]> shapes = reservationShapes();
                        for (int i = 0; i < requestedReservedCount; i++) {
                            // Empty plots use chunk-sized shapes so the layout
                            // can fill under-height vacancies and row-end gaps.
                            int shapeIndex = i < shapes.size()
                                    ? i : 3 + ((i - shapes.size()) % 5);
                            int[] shape = shapes.get(shapeIndex);
                            String key = String.format(Locale.ROOT, "UNCLAIMED-%04d", i + 1);
                            requests.add(new SchematicPlotLayout.Request(
                                    key, "UNCLAIMED", null, shape[0] * 16, 1, shape[1] * 16, true));
                        }

                        List<SchematicPlotLayout.Slot> slots = new SchematicPlotLayout().pack(requests);
                        Map<String, PlotEntry> immutableActiveByKey = Map.copyOf(activeByKey);
                        Bukkit.getScheduler().runTask(plugin, () -> {
                            if (!plugin.isEnabled()) {
                                building = false;
                                activePlotworldBuild = null;
                                pendingForceTeleportPlayers.clear();
                                return;
                            }
                            try {
                                initializeWorldAndLayout(slots, immutableActiveByKey, requestedReservedCount);
                            } catch (Exception failure) {
                                failBuild(failure);
                            }
                        });
                    } catch (Exception failure) {
                        Bukkit.getScheduler().runTask(plugin, () -> failBuild(failure));
                    }
                });
            } catch (RuntimeException schedulingFailure) {
                failBuild(schedulingFailure);
            }
        }

        private void initializeWorldAndLayout(List<SchematicPlotLayout.Slot> slots,
                                              Map<String, PlotEntry> activeByKey,
                                              int requestedReservedCount) throws Exception {
            if (worldReady) return;
            if (slots.isEmpty()) throw new IOException("The plot layout produced no plots.");
            reservedCount = requestedReservedCount;

            int reserveNumber = 0;
            for (SchematicPlotLayout.Slot slot : slots) {
                if (slot.unclaimed) {
                    reservedPlots.add(new ReservedEntry(++reserveNumber, slot));
                } else {
                    PlotEntry entry = activeByKey.get(slot.request.stableKey);
                    if (entry == null) throw new IOException("Could not map a packed plot to its source schematic.");
                    entry.slot = slot;
                    activePlots.add(entry);
                    registerFloorFootprint(slot);
                }
                if (slot.unclaimed) {
                    registerFloorFootprint(slot);
                }
            }
            if (activePlots.isEmpty()) throw new IOException("No populated schematic plots were included in the layout.");
            if (reservedPlots.isEmpty()) throw new IOException("No empty reserved plots were included in the layout.");
            buildFillerChunkQueue();

            WorldCreator creator = new WorldCreator(PLOTWORLD_NAME);
            creator.environment(World.Environment.NORMAL);
            creator.generateStructures(false);
            creator.generator(new PlotworldChunkGenerator(plugin));
            world = Bukkit.createWorld(creator);
            if (world == null) throw new IOException("Paper could not create " + PLOTWORLD_NAME + ".");

            configureWorld(world);
            ReservedEntry spawnLot = reservedPlots.get(0);
            int spawnX = spawnLot.slot.x + spawnLot.slot.width / 2;
            int spawnZ = spawnLot.slot.z + spawnLot.slot.length / 2;
            int spawnY = Math.min(PluginConfig.getBuildHeight() + 1, world.getMaxHeight() - 1);
            world.setSpawnLocation(spawnX, spawnY, spawnZ);
            activeMarker = new File(world.getWorldFolder(), ACTIVE_MARKER);
            Files.writeString(activeMarker.toPath(),
                    "plotworld generation started\n",
                    StandardCharsets.UTF_8);
            this.worldReady = true;
            teleportForceRequestedPlayers();
            String message = "Building " + PLOTWORLD_NAME + ": " + activePlots.size()
                    + " source schematics, " + reservedPlots.size() + " unclaimed future-build plots, "
                    + fillerChunkQueue.size() + " separator chunks.";
            sender.sendMessage(message);
            plugin.getLogger().info(message);
            sender.sendMessage("Unused plot floors use green concrete with one-block white centre cross-stripes; streets remain stone bricks.");
            sender.sendMessage("Placement uses fixed 16-block-high paste atoms, batched within a 4 ms server-tick budget; file decoding runs off-thread and progress is logged every 10 seconds.");
        }

        /** Claim each plot footprint plus its one-block slab outline. */
        private void registerFloorFootprint(SchematicPlotLayout.Slot slot) {
            int minX = slot.x - 1;
            int maxX = slot.x + slot.width;
            int minZ = slot.z - 1;
            int maxZ = slot.z + slot.length;
            FloorRect rect = new FloorRect(minX, maxX, minZ, maxZ);
            int minChunkX = Math.floorDiv(minX, 16);
            int maxChunkX = Math.floorDiv(maxX, 16);
            int minChunkZ = Math.floorDiv(minZ, 16);
            int maxChunkZ = Math.floorDiv(maxZ, 16);
            minFootprintChunkX = Math.min(minFootprintChunkX, minChunkX);
            maxFootprintChunkX = Math.max(maxFootprintChunkX, maxChunkX);
            minFootprintChunkZ = Math.min(minFootprintChunkZ, minChunkZ);
            maxFootprintChunkZ = Math.max(maxFootprintChunkZ, maxChunkZ);
            for (int cx = minChunkX; cx <= maxChunkX; cx++) {
                for (int cz = minChunkZ; cz <= maxChunkZ; cz++) {
                    claimedFootprintsByChunk.computeIfAbsent(chunkKey(cx, cz), ignored -> new ArrayList<>())
                            .add(rect);
                }
            }
        }

        /**
         * Queue only chunks that contain at least one street/separator column.
         * Fully claimed chunks need no filler pass and are never loaded just
         * to discover that all 256 floor columns should be retained.
         */
        private void buildFillerChunkQueue() {
            if (minFootprintChunkX == Integer.MAX_VALUE) return;
            for (int cz = minFootprintChunkZ; cz <= maxFootprintChunkZ; cz++) {
                for (int cx = minFootprintChunkX; cx <= maxFootprintChunkX; cx++) {
                    if (hasUnretainedFloorColumn(cx, cz)) {
                        fillerChunkQueue.add(chunkKey(cx, cz));
                    }
                }
            }
        }

        private boolean hasUnretainedFloorColumn(int chunkX, int chunkZ) {
            for (boolean covered : retainedFloorMask(chunkX, chunkZ)) {
                if (!covered) return true;
            }
            return false;
        }

        private boolean[] retainedFloorMask(int chunkX, int chunkZ) {
            boolean[] retained = new boolean[256];
            List<FloorRect> rectangles = claimedFootprintsByChunk.get(chunkKey(chunkX, chunkZ));
            if (rectangles == null) return retained;

            int baseX = chunkX << 4;
            int baseZ = chunkZ << 4;
            for (FloorRect rect : rectangles) {
                int left = Math.max(baseX, rect.minX);
                int right = Math.min(baseX + 15, rect.maxX);
                int north = Math.max(baseZ, rect.minZ);
                int south = Math.min(baseZ + 15, rect.maxZ);
                for (int x = left; x <= right; x++) {
                    for (int z = north; z <= south; z++) {
                        retained[(x - baseX) * 16 + (z - baseZ)] = true;
                    }
                }
            }
            return retained;
        }

        /** One bounded street chunk is an atom; multiple atoms may fit per tick. */
        private void processFillerChunk() {
            long key = fillerChunkQueue.get(fillerIndex++);
            int chunkX = (int) (key >> 32);
            int chunkZ = (int) key;
            world.getChunkAt(chunkX, chunkZ);

            boolean[] retained = retainedFloorMask(chunkX, chunkZ);
            int y = Math.min(PluginConfig.getBuildHeight(), world.getMaxHeight() - 2);
            int baseX = chunkX << 4;
            int baseZ = chunkZ << 4;
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    if (!retained[x * 16 + z]) {
                        world.getBlockAt(baseX + x, y, baseZ + z).setType(Material.STONE_BRICKS, false);
                    }
                }
            }
            if (fillerIndex % 128 == 0 || fillerIndex == fillerChunkQueue.size()) {
                sender.sendMessage("Plotworld street floor: " + fillerIndex + "/" + fillerChunkQueue.size()
                        + " non-plot chunks painted stone bricks.");
            }
        }

        private List<int[]> reservationShapes() {
            // Sizes are expressed in whole chunks. Rotations are explicit so
            // narrow leftover spaces can be filled without turning every
            // reserved lot into a square.
            int[][] defaults = {
                    {1, 1}, {2, 1}, {1, 2}, {2, 2},
                    {3, 2}, {2, 3}, {3, 3}, {4, 4},
                    {6, 4}, {4, 6}, {8, 8}
            };
            List<int[]> result = new ArrayList<>();
            for (int[] shape : defaults) result.add(shape);
            result.sort(Comparator.comparingLong((int[] shape) -> (long) shape[0] * shape[1])
                    .thenComparingInt(shape -> shape[0]).thenComparingInt(shape -> shape[1]));
            return result;
        }

        private void processActivePlot() throws Exception {
            currentPlot = activePlots.get(activeIndex);
            if (currentClipboard == null) {
                loadCurrentPlotAsync(currentPlot);
                return;
            }
            if (currentSliceIndex < currentSlices.size()) {
                pasteSlice(currentSlices.get(currentSliceIndex++));
                processedSlices++;
                if (processedSlices % 128 == 0) {
                    sender.sendMessage("Plotworld placement queue: " + processedSlices + " fixed-size paste atoms completed.");
                }
                return;
            }
            if (currentBorderChunks == null) {
                currentBorderChunks = borderChunks(currentPlot.slot);
                currentBorderIndex = 0;
            }
            if (currentBorderIndex < currentBorderChunks.size()) {
                long key = currentBorderChunks.get(currentBorderIndex++);
                paintBorderChunk(currentPlot.slot, (int) (key >> 32), (int) key);
                return;
            }

            appendActivePlotIndex(currentPlot);
            String title = currentPlot.config.getBuildName();
            if (title == null || title.isBlank()) {
                String parent = currentPlot.file.getParentFile().getName();
                title = parent.substring(0, Math.min(8, parent.length()));
            }
            String type = currentPlot.config.getSchematicType() == null
                    ? "UNCATEGORIZED" : currentPlot.config.getSchematicType().name();
            createLabel(currentPlot.slot, activeIndex + 1, title, type,
                    contextLabel(currentPlot.config), currentPlot.width, currentPlot.height, currentPlot.length, false);
            activeIndex++;
            clearCurrentPlot();
            if (activeIndex % 10 == 0 || activeIndex == activePlots.size()) {
                sender.sendMessage("Plotworld schematic placement: " + activeIndex + "/" + activePlots.size()
                        + " source plots placed; " + reservedPlots.size() + " future lots remain.");
            }
        }

        private void loadCurrentPlotAsync(PlotEntry entry) {
            if (currentClipboardLoadPending) return;
            currentClipboardLoadPending = true;
            try {
                Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
                    try {
                        com.sk89q.worldedit.extent.clipboard.Clipboard cachedClipboard =
                                FileClipboard.getCachedSchematic(entry.file);
                        if (cachedClipboard == null) {
                            ClipboardFormat format = ClipboardFormats.findByFile(entry.file);
                            if (format == null) {
                                throw new IOException("Unrecognised schematic format: " + entry.file.getName());
                            }
                            try (ClipboardReader reader = format.getReader(new FileInputStream(entry.file))) {
                                cachedClipboard = reader.read();
                            }
                            FileClipboard.cacheSchematic(entry.file, cachedClipboard);
                        }
                        final com.sk89q.worldedit.extent.clipboard.Clipboard clipboard = cachedClipboard;
                        Region region = clipboard.getRegion();
                        if (region.getWidth() != entry.width || region.getHeight() != entry.height
                                || region.getLength() != entry.length) {
                            throw new IOException("Schematic dimensions changed after plotworld source preflight: "
                                    + entry.file.getName());
                        }
                        BlockVector3 sourceMin = region.getMinimumPoint();
                        int groundLevel = entry.config.getGroundLevelY();
                        if (groundLevel == 0) {
                            groundLevel = estimateGroundLevel(clipboard);
                            entry.config.setGroundLevelY(groundLevel);
                        }
                        int bottomY = PluginConfig.getBuildHeight() + 2 - groundLevel;
                        List<ChunkSlice> slices = buildChunkSlices(entry.slot, sourceMin,
                                entry.width, entry.height, entry.length, bottomY);
                        Bukkit.getScheduler().runTask(plugin, () -> {
                            if (!plugin.isEnabled()) return;
                            if (currentPlot != entry) {
                                currentClipboardLoadPending = false;
                                failBuild(new IllegalStateException(
                                        "Schematic load completed for a plot that is no longer current: "
                                                + entry.file.getName()));
                                return;
                            }
                            currentClipboard = clipboard;
                            currentSourceMin = sourceMin;
                            currentBottomY = bottomY;
                            currentSlices = slices;
                            currentSliceIndex = 0;
                            currentClipboardLoadPending = false;
                        });
                    } catch (Exception failure) {
                        Bukkit.getScheduler().runTask(plugin, () -> {
                            currentClipboardLoadPending = false;
                            failBuild(failure);
                        });
                    }
                });
            } catch (RuntimeException schedulingFailure) {
                currentClipboardLoadPending = false;
                throw schedulingFailure;
            }
        }

        private int estimateGroundLevel(com.sk89q.worldedit.extent.clipboard.Clipboard clipboard) {
            Region region = clipboard.getRegion();
            BlockVector3 min = region.getMinimumPoint();
            for (int y = region.getHeight() - 2; y >= 0; y--) {
                com.sk89q.worldedit.world.block.BlockType type = clipboard.getBlock(min.add(0, y, 0)).getBlockType();
                String id = type.id();
                if (!type.getMaterial().isAir() && !id.equals("minecraft:short_grass")
                        && !id.equals("minecraft:grass") && !id.equals("minecraft:dandelion")) {
                    return y + 1;
                }
            }
            return 1;
        }

        private List<ChunkSlice> buildChunkSlices(SchematicPlotLayout.Slot slot, BlockVector3 sourceMin,
                                                  int width, int height, int length, int bottomY) {
            List<ChunkSlice> slices = new ArrayList<>();
            int minChunkX = Math.floorDiv(slot.x, 16);
            int maxChunkX = Math.floorDiv(slot.x + width - 1, 16);
            int minChunkZ = Math.floorDiv(slot.z, 16);
            int maxChunkZ = Math.floorDiv(slot.z + length - 1, 16);
            for (int chunkZ = minChunkZ; chunkZ <= maxChunkZ; chunkZ++) {
                for (int chunkX = minChunkX; chunkX <= maxChunkX; chunkX++) {
                    int chunkBlockX = chunkX << 4;
                    int chunkBlockZ = chunkZ << 4;
                    int destMinX = Math.max(slot.x, chunkBlockX);
                    int destMaxX = Math.min(slot.x + width - 1, chunkBlockX + 15);
                    int destMinZ = Math.max(slot.z, chunkBlockZ);
                    int destMaxZ = Math.min(slot.z + length - 1, chunkBlockZ + 15);
                    // Each paste atom spans one destination chunk column and
                    // no more than 16 vertical blocks, in stable bottom-up order.
                    for (int yOffset = 0; yOffset < height; yOffset += PASTE_ATOM_HEIGHT) {
                        int sourceMinY = sourceMin.y() + yOffset;
                        int sourceMaxY = Math.min(sourceMin.y() + height - 1,
                                sourceMinY + PASTE_ATOM_HEIGHT - 1);
                        BlockVector3 srcMin = BlockVector3.at(
                                sourceMin.x() + destMinX - slot.x,
                                sourceMinY,
                                sourceMin.z() + destMinZ - slot.z);
                        BlockVector3 srcMax = BlockVector3.at(
                                sourceMin.x() + destMaxX - slot.x,
                                sourceMaxY,
                                sourceMin.z() + destMaxZ - slot.z);
                        BlockVector3 destinationMin = BlockVector3.at(
                                destMinX, bottomY + yOffset, destMinZ);
                        slices.add(new ChunkSlice(chunkX, chunkZ, srcMin, srcMax, destinationMin));
                    }
                }
            }
            return slices;
        }

        private void pasteSlice(ChunkSlice slice) throws Exception {
            // The destination chunk is fully generated before its bounded
            // schematic slice is applied. No operation spans another chunk.
            world.getChunkAt(slice.chunkX, slice.chunkZ);
            CuboidRegion sourceRegion = new CuboidRegion(slice.sourceMin, slice.sourceMax);
            try (EditSession session = WorldEdit.getInstance().newEditSession(BukkitAdapter.adapt(world))) {
                session.setSideEffectApplier(SideEffectSet.none()
                        .with(SideEffect.LIGHTING, SideEffect.State.ON)
                        .with(SideEffect.NETWORK, SideEffect.State.ON));
                session.setTrackingHistory(false);
                session.setReorderMode(EditSession.ReorderMode.NONE);
                ForwardExtentCopy copy = new ForwardExtentCopy(
                        currentClipboard, sourceRegion, slice.sourceMin, session, slice.destinationMin);
                copy.setCopyingEntities(false);
                copy.setCopyingBiomes(false);
                Operations.complete(copy);
            }
        }

        /**
         * Return only the chunks touched by the two one-block centre stripes.
         * The world generator supplies the green-concrete base; this bounded
         * queue writes the white markings without repainting whole plot floors.
         */
        private List<Long> centerStripeChunks(SchematicPlotLayout.Slot slot) {
            LinkedHashSet<Long> unique = new LinkedHashSet<>();
            int centerX = slot.x + slot.width / 2;
            int centerZ = slot.z + slot.length / 2;
            for (int z = slot.z; z < slot.z + slot.length; z++) {
                unique.add(chunkKey(Math.floorDiv(centerX, 16), Math.floorDiv(z, 16)));
            }
            for (int x = slot.x; x < slot.x + slot.width; x++) {
                unique.add(chunkKey(Math.floorDiv(x, 16), Math.floorDiv(centerZ, 16)));
            }
            List<Long> result = new ArrayList<>(unique);
            result.sort(Comparator.comparingInt((Long k) -> (int) (k >> 32))
                    .thenComparingInt(k -> (int) (long) k));
            return result;
        }

        private void paintCenterStripeChunk(SchematicPlotLayout.Slot slot, int chunkX, int chunkZ) {
            world.getChunkAt(chunkX, chunkZ);
            int floorY = Math.min(PluginConfig.getBuildHeight(), world.getMaxHeight() - 2);
            int centerX = slot.x + slot.width / 2;
            int centerZ = slot.z + slot.length / 2;

            if (Math.floorDiv(centerX, 16) == chunkX) {
                for (int z = slot.z; z < slot.z + slot.length; z++) {
                    if (Math.floorDiv(z, 16) == chunkZ) {
                        world.getBlockAt(centerX, floorY, z).setType(Material.WHITE_CONCRETE, false);
                    }
                }
            }
            if (Math.floorDiv(centerZ, 16) == chunkZ) {
                for (int x = slot.x; x < slot.x + slot.width; x++) {
                    if (Math.floorDiv(x, 16) == chunkX) {
                        world.getBlockAt(x, floorY, centerZ).setType(Material.WHITE_CONCRETE, false);
                    }
                }
            }
        }

        private List<Long> borderChunks(SchematicPlotLayout.Slot slot) {
            LinkedHashSet<Long> unique = new LinkedHashSet<>();
            int minX = slot.x - 1;
            int maxX = slot.x + slot.width;
            int minZ = slot.z - 1;
            int maxZ = slot.z + slot.length;
            for (int x = minX; x <= maxX; x++) {
                unique.add(chunkKey(Math.floorDiv(x, 16), Math.floorDiv(minZ, 16)));
                unique.add(chunkKey(Math.floorDiv(x, 16), Math.floorDiv(maxZ, 16)));
            }
            for (int z = minZ + 1; z < maxZ; z++) {
                unique.add(chunkKey(Math.floorDiv(minX, 16), Math.floorDiv(z, 16)));
                unique.add(chunkKey(Math.floorDiv(maxX, 16), Math.floorDiv(z, 16)));
            }
            List<Long> result = new ArrayList<>(unique);
            result.sort(Comparator.comparingInt((Long k) -> (int) (k >> 32))
                    .thenComparingInt(k -> (int) (long) k));
            return result;
        }

        private long chunkKey(int chunkX, int chunkZ) {
            return ((long) chunkX << 32) ^ (chunkZ & 0xffffffffL);
        }

        private void paintBorderChunk(SchematicPlotLayout.Slot slot, int chunkX, int chunkZ) {
            world.getChunkAt(chunkX, chunkZ);
            int minX = slot.x - 1;
            int maxX = slot.x + slot.width;
            int minZ = slot.z - 1;
            int maxZ = slot.z + slot.length;
            int borderY = PluginConfig.getBuildHeight() + 1;

            if (Math.floorDiv(minZ, 16) == chunkZ) {
                for (int x = minX; x <= maxX; x++) {
                    if (Math.floorDiv(x, 16) == chunkX) placeLowerSlab(x, borderY, minZ);
                }
            }
            if (Math.floorDiv(maxZ, 16) == chunkZ) {
                for (int x = minX; x <= maxX; x++) {
                    if (Math.floorDiv(x, 16) == chunkX) placeLowerSlab(x, borderY, maxZ);
                }
            }
            if (Math.floorDiv(minX, 16) == chunkX) {
                for (int z = minZ + 1; z < maxZ; z++) {
                    if (Math.floorDiv(z, 16) == chunkZ) placeLowerSlab(minX, borderY, z);
                }
            }
            if (Math.floorDiv(maxX, 16) == chunkX) {
                for (int z = minZ + 1; z < maxZ; z++) {
                    if (Math.floorDiv(z, 16) == chunkZ) placeLowerSlab(maxX, borderY, z);
                }
            }
        }

        private void placeLowerSlab(int x, int y, int z) {
            world.getBlockAt(x, y, z).setBlockData(lowerBorderSlab, false);
        }

        private void appendActivePlotIndex(PlotEntry entry) throws IOException {
            String originalFileName = plugin.getClipboardProvider() == null
                    ? null : plugin.getClipboardProvider().getOriginalSchematicName(entry.file);
            if (originalFileName == null || originalFileName.isBlank()) {
                List<String> configuredNames = entry.config.getSchematics().stream()
                        .filter(name -> name != null && !name.isBlank())
                        .map(name -> new File(name).getName()).toList();
                if (configuredNames.size() != 1) {
                    throw new IOException("Cannot map this plot to one original schematic filename; refusing to assign an incorrect default save name.");
                }
                originalFileName = configuredNames.get(0);
            }
            String sourceName = originalFileName.toLowerCase(Locale.ROOT).endsWith(".schem")
                    ? originalFileName.substring(0, originalFileName.length() - ".schem".length())
                    : originalFileName;
            PlotworldPlotIndex.append(world, new PlotworldPlotIndex.Plot(
                    sourceName, originalFileName, entry.configFile.getCanonicalPath(),
                    entry.slot.x, currentBottomY, entry.slot.z,
                    entry.width, entry.height, entry.length));
        }

        private void processReservedPlot() throws Exception {
            currentReserved = reservedPlots.get(reservedIndex);
            if (currentStripeChunks == null) {
                currentStripeChunks = centerStripeChunks(currentReserved.slot);
                currentStripeIndex = 0;
            }
            if (currentStripeIndex < currentStripeChunks.size()) {
                long key = currentStripeChunks.get(currentStripeIndex++);
                paintCenterStripeChunk(currentReserved.slot, (int) (key >> 32), (int) key);
                return;
            }

            if (currentBorderChunks == null) {
                currentBorderChunks = borderChunks(currentReserved.slot);
                currentBorderIndex = 0;
            }
            if (currentBorderIndex < currentBorderChunks.size()) {
                long key = currentBorderChunks.get(currentBorderIndex++);
                paintBorderChunk(currentReserved.slot, (int) (key >> 32), (int) key);
                return;
            }

            int minY = Math.min(PluginConfig.getBuildHeight() + 1, world.getMaxHeight() - 2);
            long footprintArea = (long) currentReserved.slot.width * currentReserved.slot.length;
            int selectionSafeHeight = (int) Math.max(1L, 16_000_000L / Math.max(1L, footprintArea));
            int height = Math.max(1, Math.min(world.getMaxHeight() - minY, selectionSafeHeight));
            PlotworldPlotIndex.appendUnclaimed(world, currentReserved.number,
                    currentReserved.slot.x, minY, currentReserved.slot.z,
                    currentReserved.slot.width, height, currentReserved.slot.length);
            createLabel(currentReserved.slot, currentReserved.number, "UNCLAIMED FUTURE LOT",
                    "RESERVED", currentReserved.slot.width / 16 + "×" + currentReserved.slot.length / 16
                            + " CHUNKS", currentReserved.slot.width, 1, currentReserved.slot.length, true);
            reservedIndex++;
            currentReserved = null;
            currentStripeChunks = null;
            currentStripeIndex = 0;
            currentBorderChunks = null;
            currentBorderIndex = 0;
            if (reservedIndex == reservedPlots.size()) {
                sender.sendMessage("Reserved " + reservedPlots.size()
                        + " empty future-build plots in mixed footprint sizes.");
            }
        }

        private void createLabel(SchematicPlotLayout.Slot slot, int ordinal, String title, String type,
                                 String contexts, int width, int height, int length, boolean unclaimed) {
            double y = PluginConfig.getBuildHeight() + 2.5;
            double z = slot.z - 3.0;
            TextDisplay display = world.spawn(new Location(world, slot.x + width / 2.0, y, z), TextDisplay.class);
            String prefix = unclaimed ? "OPEN LOT #" : "#";
            display.text(Component.text(String.format(Locale.ROOT, "%s%03d  %s\n%s | %s\n%s",
                    prefix, ordinal, title, type, contexts, width + "×" + height + "×" + length)));
            display.setAlignment(TextDisplay.TextAlignment.CENTER);
            display.setLineWidth(160);
            display.setDefaultBackground(true);
            display.setShadowed(true);
            display.setSeeThrough(true);
            display.setBillboard(Display.Billboard.CENTER);
            display.setInvulnerable(true);
            display.setGravity(false);
            display.setPersistent(true);
        }

        private String contextLabel(SchematicConfig config) {
            try {
                List<ContextType> contexts = config.getContext();
                if (contexts == null || contexts.isEmpty()) return "UNDEFINED";
                return String.join(",", contexts.stream().filter(value -> value != null)
                        .map(Enum::name).toList());
            } catch (RuntimeException missingContext) {
                return "UNDEFINED";
            }
        }

        private void clearCurrentPlot() {
            currentPlot = null;
            currentClipboard = null;
            currentSourceMin = null;
            currentSlices = null;
            currentSliceIndex = 0;
            currentClipboardLoadPending = false;
            currentBorderChunks = null;
            currentBorderIndex = 0;
        }

        private void finish() {
            cancel();
            building = false;
            try {
                // Keep players out until every queued schematic, border and filler
                // chunk has been placed. The first arrival is inside a reserved,
                // empty plot so it cannot land inside a building.
                ReservedEntry spawnLot = reservedPlots.get(0);
                int spawnX = spawnLot.slot.x + spawnLot.slot.width / 2;
                int spawnZ = spawnLot.slot.z + spawnLot.slot.length / 2;
                int spawnY = Math.min(PluginConfig.getBuildHeight() + 1, world.getMaxHeight() - 1);
                world.setSpawnLocation(spawnX, spawnY, spawnZ);

                Files.deleteIfExists(activeMarker.toPath());
                Files.writeString(new File(world.getWorldFolder(), COMPLETE_MARKER).toPath(),
                        "schematics=" + activePlots.size() + "\nunclaimed=" + reservedPlots.size() + "\n",
                        StandardCharsets.UTF_8);
            } catch (IOException e) {
                plugin.getLogger().severe("Could not mark plotworld complete: " + e.getMessage());
                sender.sendMessage("All placements finished, but the completion marker could not be saved. See the server log.");
                return;
            }
            sender.sendMessage("Plotworld complete: " + activePlots.size()
                    + " original schematics, " + reservedPlots.size() + " unclaimed plots and "
                    + fillerChunkQueue.size() + " stone-brick street chunks.");
            sender.sendMessage("The chunk-aligned plotworld is saved as " + PLOTWORLD_NAME
                    + ". Empty reserved plots can be selected and saved with /metroplot select and /metroplot save <name>.");
            teleport(sender, world);
            activePlotworldBuild = null;
            pendingForceTeleportPlayers.clear();
        }
    }


    private static final class FloorRect {
        final int minX;
        final int maxX;
        final int minZ;
        final int maxZ;

        FloorRect(int minX, int maxX, int minZ, int maxZ) {
            this.minX = minX;
            this.maxX = maxX;
            this.minZ = minZ;
            this.maxZ = maxZ;
        }
    }

    private static final class PlotEntry {
        final File file;
        final SchematicConfig config;
        final File configFile;
        final int width;
        final int height;
        final int length;
        final ContextType context;
        final String variantKey;
        final SchematicType schematicType;
        final int catalogueOrder;
        SchematicPlotLayout.Slot slot;

        PlotEntry(File file, SchematicConfig config, File configFile, int width, int height, int length,
                  ContextType context, String variantKey, SchematicType schematicType, int catalogueOrder) {
            this.file = file;
            this.config = config;
            this.configFile = configFile;
            this.width = width;
            this.height = height;
            this.length = length;
            this.context = context;
            this.variantKey = variantKey;
            this.schematicType = schematicType;
            this.catalogueOrder = catalogueOrder;
        }
    }

    private static final class ReservedEntry {
        final int number;
        final SchematicPlotLayout.Slot slot;

        ReservedEntry(int number, SchematicPlotLayout.Slot slot) {
            this.number = number;
            this.slot = slot;
        }
    }

    private static final class ChunkSlice {
        final int chunkX;
        final int chunkZ;
        final BlockVector3 sourceMin;
        final BlockVector3 sourceMax;
        final BlockVector3 destinationMin;

        ChunkSlice(int chunkX, int chunkZ, BlockVector3 sourceMin,
                   BlockVector3 sourceMax, BlockVector3 destinationMin) {
            this.chunkX = chunkX;
            this.chunkZ = chunkZ;
            this.sourceMin = sourceMin;
            this.sourceMax = sourceMax;
            this.destinationMin = destinationMin;
        }
    }

    private void writeFailureMarker(World world, Exception failure) {
        try {
            Files.writeString(new File(world.getWorldFolder(), ".metropolis-plotworld-failed").toPath(),
                    failure.toString() + System.lineSeparator(), StandardCharsets.UTF_8);
        } catch (IOException markerFailure) {
            plugin.getLogger().severe("Could not write plotworld failure marker: " + markerFailure.getMessage());
        }
    }
}
