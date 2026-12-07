package ch.k42.metropolis.commands;

import ch.k42.metropolis.grid.urbanGrid.clipboard.ClipboardProvider;
import ch.k42.metropolis.grid.urbanGrid.clipboard.ClipboardImporter;
import ch.k42.metropolis.grid.urbanGrid.clipboard.FileClipboard;
import ch.k42.metropolis.grid.urbanGrid.clipboard.SchematicSource;
import ch.k42.metropolis.grid.urbanGrid.config.AbstractSchematicConfig;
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
import com.sk89q.worldedit.world.block.BlockType;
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
    public static final String PLOTWORLD_NAME = "PlotWorld";
    private static final String COMPLETE_MARKER = ".metropolis-plotworld-complete";

    static boolean hasCompletedWorkspaceMarker(File worldFolder) {
        return worldFolder != null && new File(worldFolder, COMPLETE_MARKER).isFile();
    }
    private static final String ACTIVE_MARKER = ".metropolis-plotworld-in-progress";
    // Deterministic asset order, fixed-size paste atoms, time-bounded tick batches.
    private static final long PLOTWORLD_TICK_BUDGET_NANOS = 4_000_000L;
    private static final int MAX_PLOTWORLD_ATOMS_PER_TICK = 48;
    private static final int PASTE_ATOM_HEIGHT = 16;
    // Keep Paper's asynchronous chunk pipeline busy without pinning thousands
    // of generated chunks in memory at once.
    private static final int MAX_ASYNC_GRID_CHUNKS = 8;

    private final MetropolisPlugin plugin;
    private final PlotworldSelectionMarkerService selectionMarkers;
    private boolean building;
    private PlotworldBuild activePlotworldBuild;
    private final Set<UUID> pendingForceTeleportPlayers = new LinkedHashSet<>();
    private final Map<UUID, Location> plotworldReturnLocations = new HashMap<>();

    public CommandMetro(MetropolisPlugin plugin) {
        this.plugin = plugin;
        this.selectionMarkers = new PlotworldSelectionMarkerService(plugin);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("metropolis.command")) {
            sender.sendMessage("You do not have permission to use /metro.");
            return true;
        }
        if (args.length < 1 || !"plotworld".equalsIgnoreCase(args[0])) {
            sender.sendMessage("Usage: /metro plotworld | /metro plotworld create [-f]");
            return true;
        }

        // The short form toggles between PlotWorld and the overworld. Creating
        // a new finite PlotSquared world remains explicit and cannot be triggered
        // by accidentally trying to revisit a world that already exists.
        if (args.length == 1) {
            if (sender instanceof Player player && isPlotWorld(player.getWorld())) {
                returnPlayerToOverworld(player);
                return true;
            }
            if (building) {
                if (activePlotworldBuild != null && activePlotworldBuild.gridReady
                        && activePlotworldBuild.world != null) {
                    teleportToPlotworld(sender, activePlotworldBuild.world, false);
                } else {
                    sender.sendMessage("PlotWorld is still being prepared. Use /metro plotworld create -f to request teleportation when its safe spawn is ready.");
                }
                return true;
            }
            teleportToPlotworld(sender, Bukkit.getWorld(PLOTWORLD_NAME), true);
            return true;
        }

        boolean create = "create".equalsIgnoreCase(args[1]);
        boolean forceTeleport = args.length == 3 && "-f".equalsIgnoreCase(args[2]);
        if (!create || (args.length != 2 && !forceTeleport)) {
            sender.sendMessage("Usage: /metro plotworld | /metro plotworld create [-f]");
            return true;
        }

        if (building) {
            if (forceTeleport) {
                requestForceTeleport(sender);
            } else {
                sender.sendMessage("The schematic plotworld is already being created. Use /metro plotworld create -f to request teleportation when its safe spawn is ready.");
            }
            return true;
        }
        startPlotworld(sender, forceTeleport);
        return true;
    }

    private void teleportToPlotworld(CommandSender sender, World world, boolean requireComplete) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Only a player can teleport to PlotWorld.");
            return;
        }
        if (world == null) {
            File folder = new File(Bukkit.getWorldContainer(), PLOTWORLD_NAME);
            if (!folder.isDirectory() || !hasCompletedWorkspaceMarker(folder)) {
                sender.sendMessage("PlotWorld has not been created and completed yet. Run /metro plotworld create first.");
                return;
            }
            File topology = new File(plugin.getDataFolder(), PlotworldTerrainMask.FILE_NAME);
            if (!topology.isFile()) {
                sender.sendMessage("PlotWorld exists, but its saved topology mask is missing. Metropolis will not load it with a replacement generator.");
                plugin.getLogger().severe("Cannot load completed PlotWorld: missing topology mask " + topology);
                return;
            }

            try {
                // Load the already-completed world from its existing folder.
                // The completion marker and topology mask are mandatory, so
                // this path cannot silently create a blank replacement world.
                world = Bukkit.createWorld(new WorldCreator(PLOTWORLD_NAME)
                        .generator(new PlotworldChunkGenerator(plugin)));
            } catch (RuntimeException loadFailure) {
                sender.sendMessage("PlotWorld could not be loaded safely: " + loadFailure.getMessage());
                plugin.getLogger().severe("Could not load existing completed PlotWorld: " + loadFailure);
                return;
            }
            if (world == null) {
                sender.sendMessage("PlotWorld exists on disk but Paper could not load it. No world data was changed.");
                return;
            }
        }

        File worldFolder = world.getWorldFolder();
        if (requireComplete && !new File(worldFolder, COMPLETE_MARKER).isFile()) {
            if (building && activePlotworldBuild != null && activePlotworldBuild.gridReady) {
                sender.sendMessage("PlotWorld's safe spawn is ready; schematic placement is still running.");
                teleportPlayerToPlotWorld(player, world);
            } else if (new File(worldFolder, ACTIVE_MARKER).isFile()) {
                sender.sendMessage("PlotWorld creation is not complete yet. Use /metro plotworld create -f to request teleportation when its safe spawn is ready.");
            } else {
                sender.sendMessage("PlotWorld exists but has no completion marker, so Metropolis will not treat it as a finished workspace.");
            }
            return;
        }

        teleportPlayerToPlotWorld(player, world);
        sender.sendMessage("Teleported to PlotWorld.");
    }

    private static boolean isPlotWorld(World world) {
        return world != null && PLOTWORLD_NAME.equalsIgnoreCase(world.getName());
    }

    private void teleportPlayerToPlotWorld(Player player, World plotWorld) {
        if (player == null || plotWorld == null || player.getWorld() == plotWorld) return;

        UUID playerId = player.getUniqueId();
        plotworldReturnLocations.remove(playerId);
        World currentWorld = player.getWorld();
        if (currentWorld.getEnvironment() == World.Environment.NORMAL) {
            plotworldReturnLocations.put(playerId, player.getLocation().clone());
        }
        player.teleport(plotWorld.getSpawnLocation());
    }

    private void returnPlayerToOverworld(Player player) {
        World overworld = Bukkit.getWorlds().stream()
                .filter(world -> world.getEnvironment() == World.Environment.NORMAL)
                .findFirst().orElse(null);
        if (overworld == null) {
            player.sendMessage("No loaded overworld was found, so you have not been teleported.");
            return;
        }

        Location destination = plotworldReturnLocations.remove(player.getUniqueId());
        if (destination == null || destination.getWorld() == null
                || destination.getWorld().getEnvironment() != World.Environment.NORMAL) {
            destination = overworld.getSpawnLocation();
        }
        if (player.teleport(destination)) {
            player.sendMessage("Returned to the overworld.");
        } else {
            player.sendMessage("Could not teleport you to the overworld.");
        }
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
        player.sendMessage("Plotworld: -f request queued. You will be teleported when the schematic footprints and safe-spawn plot are prepared; the remaining grid generates on demand.");
    }

    private void startPlotworld(CommandSender sender, boolean forceTeleport) {
        if (building) {
            sender.sendMessage("The schematic plotworld is already being built.");
            return;
        }

        try {
            PlotSquaredPlotworld.ensureFreshTargetAvailable();
        } catch (IOException notFresh) {
            String message = "Plotworld: " + notFresh.getMessage();
            sender.sendMessage(message);
            plugin.getLogger().warning(message);
            return;
        }

        this.building = true;
        pendingForceTeleportPlayers.clear();
        activePlotworldBuild = null;
        if (forceTeleport && sender instanceof Player player) {
            pendingForceTeleportPlayers.add(player.getUniqueId());
        }
        sender.sendMessage("Plotworld: scanning the completed import for original schematics and their source configs. Progress will be reported to chat and the server console.");
        plugin.getLogger().info("Plotworld: beginning original schematic source scan.");

        // Original-source enumeration and schematic metadata reads are filesystem work. Do
        // not hold the Paper main thread while scanning thousands of schematics.
        org.bukkit.scheduler.BukkitTask discoveryProgress = null;
        try {
            discoveryProgress = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
                String message = "Plotworld: still scanning original schematics and matching their source configs.";
                sender.sendMessage(message);
                plugin.getLogger().info(message);
            }, 100L, 200L);
            final org.bukkit.scheduler.BukkitTask progressTask = discoveryProgress;
            Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
                try {
                    ClipboardProvider provider = plugin.getClipboardProvider();
                    List<SchematicSource> schematics = provider == null ? List.of() : provider.getInitialSchematicSources();
                    validatePlotworldSources(schematics);
                    List<SchematicSource> discovered = List.copyOf(schematics);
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
    private static void validatePlotworldSources(List<SchematicSource> sources) throws IOException {
        if (sources == null || sources.isEmpty()) {
            throw new IOException("No original .schem sources were found under plugins/Metropolis/import.");
        }

        Set<String> seen = new HashSet<>();
        for (SchematicSource source : sources) {
            if (source == null) throw new IOException("The original schematic source list contains a null entry.");
            File schematic = source.schematicFile();
            File configFile = source.configFile();
            if (schematic == null || !schematic.isFile() || !schematic.canRead() || schematic.length() == 0L) {
                throw new IOException("Missing, unreadable, or empty original schematic: " + schematic);
            }
            if (configFile == null || !configFile.isFile() || !configFile.canRead()) {
                throw new IOException("Missing or unreadable original source CONFIG JSON for "
                        + schematic.getName() + ": " + configFile);
            }
            String stableKey = source.stableKey();
            if (!seen.add(stableKey)) {
                throw new IOException("The same original schematic was selected more than once in catalogue "
                        + source.catalogueKey() + ": " + stableKey);
            }
            if (ClipboardFormats.findByFile(schematic) == null) {
                throw new IOException("Unsupported original schematic format: " + schematic.getName());
            }
            if (SchematicConfig.fromFile(configFile) == null) {
                throw new IOException("Invalid original source config " + configFile + " for " + schematic.getName());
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
        // Do not force-generate chunk 0,0 here. The explicit preparation queue
        // includes it and will verify PlotSquared's augmenter exactly once;
        // generating it here would force an unnecessary manual re-augmentation.
    }

    private void teleport(CommandSender sender, World world) {
        if (sender instanceof Player player) {
            teleportPlayerToPlotWorld(player, world);
        }
    }

    private final class PlotworldBuild extends org.bukkit.scheduler.BukkitRunnable {
        private final CommandSender sender;
        private final List<SchematicSource> sources;
        private final Set<UUID> forceTeleportPlayers;
        private final List<PlotEntry> prepared = new ArrayList<>();
        private final List<PlotEntry> activePlots = new ArrayList<>();
        private List<Long> requiredPreparationChunks = List.of();
        private int preparationChunkIndex; // completed asynchronous requests
        private int preparationChunkScheduleIndex;
        private int preparationChunksInFlight;
        private volatile IOException preparationFailure;
        private long gridTotalChunks;

        private volatile int prepareIndex;
        private boolean preflightPending;
        private boolean currentClipboardLoadPending;
        private int activeIndex;
        private boolean plotSquaredGenerationVerified;
        private int reservedCount;
        private int processedSlices;
        private boolean layoutPending;
        private long lastProgressReportNanos;
        private World world;
        private PlotSquaredPlotworld.AreaHandle plotArea;
        private File activeMarker;
        private boolean worldReady;
        private boolean gridReady;

        private PlotEntry currentPlot;
        private com.sk89q.worldedit.extent.clipboard.Clipboard currentClipboard;
        private BlockVector3 currentSourceMin;
        private int currentBottomY;
        private List<ChunkSlice> currentSlices;
        private int currentSliceIndex;
        private List<Long> currentBorderChunks;
        private int currentBorderIndex;
        private final Set<String> reportedCutoutMarkerWarnings = new HashSet<>();

        private final Slab cutoutStartSlab;
        private final Slab cutoutMiddleSlab;
        private final Slab cutoutEndSlab;

        private PlotworldBuild(CommandSender sender, List<SchematicSource> sources, Set<UUID> forceTeleportPlayers) {
            this.sender = sender;
            this.sources = new ArrayList<>(sources);
            this.forceTeleportPlayers = new LinkedHashSet<>(forceTeleportPlayers);
            this.cutoutStartSlab = bottomSlab(Material.CRIMSON_SLAB);
            this.cutoutMiddleSlab = bottomSlab(Material.BIRCH_SLAB);
            this.cutoutEndSlab = bottomSlab(Material.WARPED_SLAB);
        }

        private void requestForceTeleport(Player player) {
            forceTeleportPlayers.add(player.getUniqueId());
            if (gridReady && world != null) {
                player.sendMessage("Plotworld: -f accepted; teleporting while schematic placement continues.");
                teleport(player, world);
                forceTeleportPlayers.remove(player.getUniqueId());
            } else {
                player.sendMessage("Plotworld: -f request queued. You will be teleported after the complete merged grid is generated and verified.");
            }
        }

        private void teleportForceRequestedPlayers() {
            if (!gridReady || world == null || forceTeleportPlayers.isEmpty()) return;
            for (UUID playerId : new ArrayList<>(forceTeleportPlayers)) {
                Player player = Bukkit.getPlayer(playerId);
                if (player == null) continue;
                if (player.getWorld() != world) {
                    player.sendMessage("Plotworld: asset footprints and safe spawn are ready; teleporting while schematic placement continues.");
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
                if (preparationFailure != null) throw preparationFailure;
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
                    // The allocation mask already includes each asset's
                    // rectangular merge topology. Generate the entire finite
                    // world directly into its final state before any pastes.
                    if (preparationChunkIndex < requiredPreparationChunks.size()) {
                        scheduleGridChunkBatch();
                        break;
                    }
                    if (!gridReady) {
                        throw new IOException("The complete finite PlotSquared grid finished without passing its final topology checks.");
                    }
                    if (activeIndex < activePlots.size()) {
                        processActivePlot();
                        atomsThisTick++;
                        if (currentClipboardLoadPending) break;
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
                if (prepareIndex < sources.size()) {
                    stage = "measuring schematic dimensions " + prepareIndex + "/" + sources.size();
                } else if (layoutPending) {
                    stage = "planning PlotSquared base plot cells for " + prepared.size()
                            + " schematic assets (worker thread)";
                } else {
                    stage = "preparing layout";
                }
            } else if (preparationChunkIndex < requiredPreparationChunks.size()) {
                stage = "generating the complete final merged PlotSquared grid "
                        + preparationChunkIndex + "/" + requiredPreparationChunks.size()
                        + " chunks completed; scheduled=" + preparationChunkScheduleIndex
                        + "; in-flight=" + preparationChunksInFlight
                        + "; no post-generation merge cleanup is required";
            } else if (activeIndex < activePlots.size()) {
                String current = currentPlot == null ? "loading next schematic"
                        : currentPlot.file.getName();
                int sliceDone = currentSlices == null ? 0 : currentSliceIndex;
                int sliceTotal = currentSlices == null ? 0 : currentSlices.size();
                stage = "placing bespoke asset plots " + activeIndex + "/" + activePlots.size()
                        + "; current=" + current + "; current 16-high paste atoms=" + sliceDone + "/" + sliceTotal
                        + "; total paste atoms completed=" + processedSlices;
            } else {
                stage = "finalizing PlotSquared claims, completion marker and spawn";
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
                        for (int i = 0; i < sources.size(); i++) {
                            prepared.add(readPlotMetadata(sources.get(i), i));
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

        private PlotEntry readPlotMetadata(SchematicSource source, int catalogueOrder) throws Exception {
            File file = source.schematicFile();
            File configFile = source.configFile();
            SchematicConfig config = SchematicConfig.fromFile(configFile);
            if (config == null) throw new IOException("Invalid original source config " + configFile
                    + " for " + file.getName());
            ClipboardFormat format = ClipboardFormats.findByFile(file);
            if (format == null) throw new IOException("Unrecognised original schematic format: " + file.getName());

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
            ContextType primary = PlotworldCatalogPolicy.preferredContext(
                    source.catalogueKey(), safeContexts(config));
            // Exact rotations/mirrors share the CONFIG content hash. A
            // deliberate variantGroup can additionally tie separately-authored
            // CONFIG files into one high-priority PlotWorld micro-cluster.
            // Do not fall back to buildName: unrelated assets and differently
            // sized buildings can legitimately reuse the same display name.
            String variantKey = config.getCloneRadiusVariantKey();
            if (variantKey == null || variantKey.isBlank()) variantKey = config.getVariantKey();
            if (variantKey == null || variantKey.isBlank()) variantKey = file.getName();
            return new PlotEntry(file, config, configFile, source.catalogueKey(), source.stableKey(),
                    file.getName(), width, height, length, primary, variantKey,
                    config.getSchematicType(), catalogueOrder, config.getDepthTier());
        }

        private List<ContextType> safeContexts(SchematicConfig config) {
            try {
                List<ContextType> contexts = config.getContext();
                return contexts == null ? List.of() : contexts.stream().filter(java.util.Objects::nonNull).toList();
            } catch (RuntimeException missingContext) {
                return List.of();
            }
        }

        private void beginLayoutAsync() {
            layoutPending = true;
            List<PlotEntry> sourceSnapshot = List.copyOf(prepared);
            String queuedMessage = "Plotworld: measured " + sourceSnapshot.size()
                    + " schematic footprints; assigning them to a finite PlotSquared grid. "
                    + "Unused base plots remain claimable in the same area.";
            sender.sendMessage(queuedMessage);
            plugin.getLogger().info(queuedMessage);

            try {
                Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
                    try {
                        List<SchematicPlotLayout.Request> requests = new ArrayList<>();
                        Map<String, PlotEntry> activeByKey = new HashMap<>();
                        for (PlotEntry entry : sourceSnapshot) {
                            String key = entry.stableKey;
                            requests.add(new SchematicPlotLayout.Request(
                                    key, entry.variantKey, entry.context, entry.schematicType,
                                    entry.width, entry.height, entry.length, false,
                                    entry.catalogueOrder, entry.depthTier));
                            activeByKey.put(key, entry);
                        }

                        SchematicPlotLayout.Plan plan = new SchematicPlotLayout().plan(requests);
                        Map<String, PlotEntry> immutableActiveByKey = Map.copyOf(activeByKey);
                        Bukkit.getScheduler().runTask(plugin, () -> {
                            if (!plugin.isEnabled()) {
                                building = false;
                                activePlotworldBuild = null;
                                pendingForceTeleportPlayers.clear();
                                return;
                            }
                            try {
                                initializeWorldAndLayout(plan, immutableActiveByKey);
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

        private void initializeWorldAndLayout(SchematicPlotLayout.Plan plan,
                                              Map<String, PlotEntry> activeByKey) throws Exception {
            if (worldReady) return;
            if (plan == null || plan.slots.isEmpty()) {
                throw new IOException("The PlotSquared plot plan contains no schematic plots.");
            }

            for (SchematicPlotLayout.Slot slot : plan.slots) {
                PlotEntry entry = activeByKey.get(slot.request.stableKey);
                if (entry == null) {
                    throw new IOException("Could not map a PlotSquared allocation to its source schematic.");
                }
                entry.slot = slot;
                activePlots.add(entry);
            }
            if (activePlots.isEmpty()) {
                throw new IOException("No schematic assets were assigned to the PlotSquared area.");
            }

            // PlotSquared creates and registers the finite PARTIAL area, merges
            // the reserved asset cells, and returns its own calculated regions.
            plotArea = PlotSquaredPlotworld.create(plugin, plan);
            world = plotArea.world;
            if (world == null) throw new IOException("PlotSquared created no Bukkit world.");
            PlotSquaredPlotworld.configureWorkspaceWorldBorder(plotArea, plan);

            reservedCount = plan.unclaimedPlotCells;
            prepareRequiredPreparationChunks();

            configureWorld(world);
            world.setSpawnLocation(plotArea.spawnLocation(PluginConfig.getBuildHeight()));
            activeMarker = new File(world.getWorldFolder(), ACTIVE_MARKER);
            Files.writeString(activeMarker.toPath(),
                    "PlotSquared 7.6.1 PARTIAL area generation started\n",
                    StandardCharsets.UTF_8);
            this.worldReady = true;
            teleportForceRequestedPlayers();

            String message = "Building " + PLOTWORLD_NAME + " with PlotSquared 7.6.1: "
                    + plan.widthPlots + "×" + plan.depthPlots + " one-chunk cells; "
                    + activePlots.size() + " server-reserved schematic footprints; "
                    + plan.separatorPlotCells + " server-reserved concrete separator chunks; "
                    + reservedCount + " ordinary claimable plots; "
                    + gridTotalChunks + " finite-area chunks will be generated before schematic placement. "
                    + "A world border encloses the complete grid; no flat terrain continues beyond it.";
            sender.sendMessage(message);
            plugin.getLogger().info(message);
            sender.sendMessage("R74 direct generation: exact chunk-rounded schematic claims; contiguous 2D context clusters with tighter CONFIG-variant micro-clusters; one full gray-concrete chunk between separate assets; grass claimable plots with 3 dirt layers and up to 32 stone layers; resin-brick schematic perimeter rows with integrated cutout markers.");
            sender.sendMessage("PlotSquared uses 16x16 cells and zero native road width. Metropolis reserves concrete separators as server plots before the first chunk is generated; no alternating road/intersection checkerboard or post-generation cleanup pass is used.");
            sender.sendMessage("Schematic pastes use fixed 16-block-high atoms within a 4 ms tick budget; clipboard decoding runs off-thread.");
        }

        /**
         * Queue every chunk in the finite PlotSquared rectangle. The immutable
         * topology mask is already saved, and all PlotSquared merge flags and
         * server reservations are registered before any chunk request occurs.
         */
        private void prepareRequiredPreparationChunks() throws IOException {
            long width = (long) plotArea.maxChunkX - plotArea.minChunkX + 1L;
            long depth = (long) plotArea.maxChunkZ - plotArea.minChunkZ + 1L;
            if (width < 1L || depth < 1L) {
                throw new IOException("The finite PlotSquared area has invalid chunk bounds.");
            }
            gridTotalChunks = Math.multiplyExact(width, depth);
            requiredPreparationChunks = PlotSquaredPlotworld.allGridChunks(plotArea);
            if (requiredPreparationChunks.isEmpty()
                    || requiredPreparationChunks.size() != gridTotalChunks) {
                throw new IOException("The direct generator did not enumerate the complete finite PlotSquared grid.");
            }
            preparationChunkIndex = 0;
            preparationChunkScheduleIndex = 0;
            preparationChunksInFlight = 0;
            preparationFailure = null;
            gridReady = false;
        }

        /**
         * Keep a bounded number of Paper asynchronous chunk requests in flight.
         * The chunk generator writes the final grass/road/wall/merge pattern
         * directly to ChunkData, so no main-thread BlockPopulator repaint is
         * needed after the future completes.
         */
        private void scheduleGridChunkBatch() {
            while (preparationChunksInFlight < MAX_ASYNC_GRID_CHUNKS
                    && preparationChunkScheduleIndex < requiredPreparationChunks.size()
                    && preparationFailure == null) {
                long key = requiredPreparationChunks.get(preparationChunkScheduleIndex++);
                int chunkX = (int) (key >> 32);
                int chunkZ = (int) key;
                preparationChunksInFlight++;
                try {
                    world.getChunkAtAsync(chunkX, chunkZ, true, false).whenComplete((chunk, failure) -> {
                        Runnable completion = () -> {
                            preparationChunksInFlight--;
                            if (failure != null) {
                                preparationFailure = new IOException("Paper could not generate PlotWorld chunk ["
                                        + chunkX + "," + chunkZ + "].", failure);
                                return;
                            }
                            preparationChunkIndex++;

                            if (!plotSquaredGenerationVerified && chunkX == 0 && chunkZ == 0) {
                                try {
                                    PlotSquaredPlotworld.verifyDirectGridChunk(plotArea);
                                    plotSquaredGenerationVerified = true;
                                    String verified = "R74 direct chunk-data grid verified: one-chunk gray-concrete separator and zero-width PlotSquared road grid are present; augmented repaint is disabled.";
                                    sender.sendMessage(verified);
                                    plugin.getLogger().info(verified);
                                } catch (IOException verificationFailure) {
                                    preparationFailure = verificationFailure;
                                    return;
                                }
                            }

                            if (preparationChunkIndex % 256 == 0
                                    || preparationChunkIndex == requiredPreparationChunks.size()) {
                                String progress = "R64 final-topology grid chunks generated: "
                                        + preparationChunkIndex + "/" + requiredPreparationChunks.size()
                                        + " (async in-flight=" + preparationChunksInFlight + ").";
                                sender.sendMessage(progress);
                                plugin.getLogger().info(progress);
                            }

                            if (preparationChunkIndex == requiredPreparationChunks.size() && !gridReady) {
                                try {
                                    if (!plotSquaredGenerationVerified) {
                                        throw new IOException("The central direct-grid verification chunk was not generated.");
                                    }
                                    PlotSquaredPlotworld.verifySelectiveSubstrate(plotArea, activePlots.get(0).slot);
                                    PlotSquaredPlotworld.verifyOuterBoundaryWrappers(plotArea);
                                    gridReady = true;
                                    String ready = "Complete one-chunk PlotSquared grid generated and verified. Exact schematic footprints, clustered variant/context placement, reserved concrete gutters and the uniform non-plot chunk surface are ready; beginning schematic placement.";
                                    sender.sendMessage(ready);
                                    plugin.getLogger().info(ready);
                                    teleportForceRequestedPlayers();
                                } catch (IOException verificationFailure) {
                                    preparationFailure = verificationFailure;
                                }
                            }
                        };

                        if (Bukkit.isPrimaryThread()) {
                            completion.run();
                        } else {
                            Bukkit.getScheduler().runTask(plugin, completion);
                        }
                    });
                } catch (RuntimeException schedulingFailure) {
                    preparationChunksInFlight--;
                    preparationFailure = new IOException("Could not schedule asynchronous PlotWorld chunk ["
                            + chunkX + "," + chunkZ + "].", schedulingFailure);
                }
            }
        }

        private void processActivePlot() throws Exception {
            currentPlot = activePlots.get(activeIndex);
            if (currentClipboard == null) {
                loadCurrentPlotAsync(currentPlot);
                return;
            }
            if (currentSliceIndex == 0 && currentPlot.sourceOccupancyAudit != null
                    && !currentPlot.sourceOccupancyAudit.reported) {
                currentPlot.sourceOccupancyAudit.reported = true;
                String message = "MegaMall source occupancy audit (" + currentPlot.file.getName() + "): "
                        + currentPlot.sourceOccupancyAudit.summary;
                sender.sendMessage(message);
                if (!currentPlot.sourceOccupancyAudit.emptyChunkColumns.isEmpty()) {
                    plugin.getLogger().warning(message);
                } else {
                    plugin.getLogger().info(message);
                }
            }
            if (currentSliceIndex < currentSlices.size()) {
                pasteSlice(currentSlices.get(currentSliceIndex++));
                processedSlices++;
                if (processedSlices % 128 == 0) {
                    sender.sendMessage("Plotworld placement queue: " + processedSlices
                            + " paste atoms applied and read-back verified.");
                }
                return;
            }
            if (currentPlot.verifiedSlices != currentSlices.size()) {
                throw new IOException("PlotWorld cannot accept " + currentPlot.file.getName()
                        + ": verified " + currentPlot.verifiedSlices + "/" + currentSlices.size()
                        + " chunk-height atoms.");
            }
            if (currentBorderChunks == null) {
                currentBorderChunks = borderChunks(currentPlot.slot);
                currentBorderIndex = 0;
            }
            if (currentBorderIndex < currentBorderChunks.size()) {
                long key = currentBorderChunks.get(currentBorderIndex++);
                int chunkX = (int) (key >> 32);
                int chunkZ = (int) key;
                // PlotSquared already generated the plot boundary; Metro overlays
                // only authored cutout indicators that are part of this asset's CONFIG.
                paintCutoutIndicators(currentPlot, chunkX, chunkZ);
                return;
            }

            appendActivePlotIndex(currentPlot);
            String title = currentPlot.config.getBuildName();
            if (title == null || title.isBlank()) {
                String fileName = currentPlot.file.getName();
                int extension = fileName.lastIndexOf('.');
                title = extension > 0 ? fileName.substring(0, extension) : fileName;
            }
            String type = currentPlot.config.getSchematicType() == null
                    ? "UNCATEGORIZED" : currentPlot.config.getSchematicType().name();
            createLabel(currentPlot.slot, activeIndex + 1, title, type,
                    contextLabel(currentPlot), currentPlot.width, currentPlot.height, currentPlot.length, false);
            activeIndex++;
            clearCurrentPlot();
            if (activeIndex % 10 == 0 || activeIndex == activePlots.size()) {
                sender.sendMessage("Plotworld schematic placement: " + activeIndex + "/" + activePlots.size()
                        + " schematics placed in PlotSquared-managed plots.");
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
                        if (groundLevel <= 0) {
                            // This is the pristine source clipboard, before any rotation.
                            // Measure its authored street-level anchor directly rather than
                            // requiring a cache CONFIG.json copy.
                            groundLevel = ClipboardImporter.estimateGroundLevelY(clipboard);
                        }
                        if (groundLevel <= 0) {
                            throw new IOException("Could not determine pre-rotation groundLevelY for "
                                    + entry.file.getName());
                        }
                        // The water surface occupies buildHeight. Boat schematics
                        // must sit one block lower than land assets so the hull meets it.
                        int groundAnchorOffset = SchematicPlotLayout.isWaterSlot(entry.slot.request) ? 1 : 2;
                        int bottomY = PluginConfig.getBuildHeight() + groundAnchorOffset - groundLevel;
                        List<ChunkSlice> slices = buildChunkSlices(entry.slot, sourceMin,
                                entry.width, entry.height, entry.length, bottomY);
                        SourceOccupancyAudit occupancyAudit = isMegaMall(entry)
                                ? auditSourceChunkOccupancy(clipboard, region, entry.slot, sourceMin)
                                : null;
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
                            currentPlot.sourceOccupancyAudit = occupancyAudit;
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

        private List<ChunkSlice> buildChunkSlices(SchematicPlotLayout.Slot slot, BlockVector3 sourceMin,
                                                  int width, int height, int length, int bottomY) throws IOException {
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
            validateChunkSliceCoverage(slot, sourceMin, width, height, length, bottomY, slices);
            return slices;
        }

        /**
         * Invariant: the destination partition must contain exactly one paste
         * atom for every (16x16 chunk column, 16-high vertical band). This
         * prevents a bounding-box off-by-one from silently leaving a complete
         * chunk column out of a large landmark.
         */
        private void validateChunkSliceCoverage(SchematicPlotLayout.Slot slot, BlockVector3 sourceMin,
                                                int width, int height, int length, int bottomY,
                                                List<ChunkSlice> slices) throws IOException {
            int minChunkX = Math.floorDiv(slot.x, 16);
            int maxChunkX = Math.floorDiv(slot.x + width - 1, 16);
            int minChunkZ = Math.floorDiv(slot.z, 16);
            int maxChunkZ = Math.floorDiv(slot.z + length - 1, 16);
            int columnsX = maxChunkX - minChunkX + 1;
            int columnsZ = maxChunkZ - minChunkZ + 1;
            int verticalLayers = (height + PASTE_ATOM_HEIGHT - 1) / PASTE_ATOM_HEIGHT;
            long expected = (long) columnsX * columnsZ * verticalLayers;
            if (expected != slices.size()) {
                throw new IOException("Schematic paste slicing omitted atoms for "
                        + slot.request.stableKey + ": expected " + expected + ", got " + slices.size());
            }

            boolean[] seen = new boolean[Math.toIntExact(expected)];
            for (ChunkSlice slice : slices) {
                int tileX = slice.chunkX - minChunkX;
                int tileZ = slice.chunkZ - minChunkZ;
                int yOffset = slice.destinationMin.y() - bottomY;
                if (tileX < 0 || tileX >= columnsX || tileZ < 0 || tileZ >= columnsZ
                        || yOffset < 0 || yOffset >= height || yOffset % PASTE_ATOM_HEIGHT != 0) {
                    throw new IOException("Schematic paste atom lies outside its expected chunk/height grid for "
                            + slot.request.stableKey + ".");
                }
                int layer = yOffset / PASTE_ATOM_HEIGHT;
                int index = (tileZ * columnsX + tileX) * verticalLayers + layer;
                if (seen[index]) {
                    throw new IOException("Duplicate schematic paste atom for " + slot.request.stableKey
                            + " at chunk [" + slice.chunkX + "," + slice.chunkZ + "] vertical layer " + layer + ".");
                }
                seen[index] = true;

                int destinationMaxX = slice.destinationMin.x()
                        + slice.sourceMax.x() - slice.sourceMin.x();
                int destinationMaxY = slice.destinationMin.y()
                        + slice.sourceMax.y() - slice.sourceMin.y();
                int destinationMaxZ = slice.destinationMin.z()
                        + slice.sourceMax.z() - slice.sourceMin.z();
                if (slice.destinationMin.x() < (slice.chunkX << 4)
                        || destinationMaxX > (slice.chunkX << 4) + 15
                        || slice.destinationMin.z() < (slice.chunkZ << 4)
                        || destinationMaxZ > (slice.chunkZ << 4) + 15
                        || destinationMaxY >= bottomY + height) {
                    throw new IOException("Schematic paste atom crosses its assigned chunk or schematic height bound for "
                            + slot.request.stableKey + ".");
                }
            }
            for (int index = 0; index < seen.length; index++) {
                if (!seen[index]) {
                    throw new IOException("Schematic paste slicing left a missing chunk-height atom for "
                            + slot.request.stableKey + " (atom index " + index + ").");
                }
            }
        }

        private boolean isMegaMall(PlotEntry entry) {
            String fileName = entry.file.getName().toLowerCase(Locale.ROOT);
            String buildName = entry.config.getBuildName();
            String normalizedBuildName = buildName == null ? ""
                    : buildName.toLowerCase(Locale.ROOT).replace(" ", "");
            return fileName.contains("megamall") || normalizedBuildName.contains("megamall");
        }

        /**
         * Inspect the original MegaMall clipboard before pasting. Completely
         * empty destination chunk columns are reported distinctly from chunks
         * that contain authored blocks, so an intentional source void cannot
         * be mistaken for a placement omission.
         */
        private SourceOccupancyAudit auditSourceChunkOccupancy(
                com.sk89q.worldedit.extent.clipboard.Clipboard clipboard,
                Region region,
                SchematicPlotLayout.Slot slot,
                BlockVector3 sourceMin) throws IOException {
            long volume = (long) region.getWidth() * region.getHeight() * region.getLength();
            if (volume > 60_000_000L) {
                return new SourceOccupancyAudit(-1L, List.of(),
                        "skipped: source volume " + volume + " exceeds the 60M-block audit limit");
            }

            int minChunkX = Math.floorDiv(slot.x, 16);
            int maxChunkX = Math.floorDiv(slot.x + slot.width - 1, 16);
            int minChunkZ = Math.floorDiv(slot.z, 16);
            int maxChunkZ = Math.floorDiv(slot.z + slot.length - 1, 16);
            int columnsX = maxChunkX - minChunkX + 1;
            int columnsZ = maxChunkZ - minChunkZ + 1;
            long[] occupiedBlocks = new long[Math.multiplyExact(columnsX, columnsZ)];
            long nonAirBlocks = 0L;

            for (BlockVector3 sourcePosition : region) {
                BlockType type = clipboard.getBlock(sourcePosition).getBlockType();
                String id = type.getId();
                if ("minecraft:air".equals(id) || "minecraft:cave_air".equals(id)
                        || "minecraft:void_air".equals(id)) {
                    continue;
                }
                int destinationX = slot.x + sourcePosition.x() - sourceMin.x();
                int destinationZ = slot.z + sourcePosition.z() - sourceMin.z();
                int tileX = Math.floorDiv(destinationX, 16) - minChunkX;
                int tileZ = Math.floorDiv(destinationZ, 16) - minChunkZ;
                if (tileX < 0 || tileX >= columnsX || tileZ < 0 || tileZ >= columnsZ) {
                    throw new IOException("MegaMall source block falls outside its calculated destination chunk grid.");
                }
                occupiedBlocks[tileZ * columnsX + tileX]++;
                nonAirBlocks++;
            }

            List<String> emptyColumns = new ArrayList<>();
            for (int tileZ = 0; tileZ < columnsZ; tileZ++) {
                for (int tileX = 0; tileX < columnsX; tileX++) {
                    if (occupiedBlocks[tileZ * columnsX + tileX] == 0L) {
                        emptyColumns.add("(" + tileX + "," + tileZ + ")");
                    }
                }
            }
            String summary = "nonAirBlocks=" + nonAirBlocks
                    + "; emptyDestinationChunkColumns=" + emptyColumns.size()
                    + "; chunkColumns=" + columnsX + "x" + columnsZ
                    + "; emptyTiles=" + (emptyColumns.isEmpty() ? "none" : String.join(" ", emptyColumns));
            return new SourceOccupancyAudit(nonAirBlocks, List.copyOf(emptyColumns), summary);
        }

        /**
         * Paste one chunk-local 16-high atom, flush it, then compare every
         * source block state with the destination world. A planned atom and a
         * successful WorldEdit operation are not proof that every block made
         * it into the chunk.
         *
         * This is intentionally generic: every schematic, not just MegaMall,
         * gets the same read-back verification. A failed comparison retries
         * the entire atom once; a second mismatch aborts the build and keeps
         * the world marked incomplete rather than accepting a smoothstone cap.
         */
        private void pasteSlice(ChunkSlice slice) throws Exception {
            world.getChunkAt(slice.chunkX, slice.chunkZ);
            CuboidRegion sourceRegion = new CuboidRegion(slice.sourceMin, slice.sourceMax);

            for (int attempt = 1; attempt <= 2; attempt++) {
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

                String mismatch = firstSliceMismatch(slice);
                if (mismatch == null) {
                    currentPlot.verifiedSlices++;
                    return;
                }
                if (attempt == 1) {
                    plugin.getLogger().warning("PlotWorld atom read-back mismatch; retrying once: "
                            + currentPlot.file.getName() + " " + mismatch);
                } else {
                    throw new IOException("PlotWorld schematic atom still differs from its source after retry: "
                            + currentPlot.file.getName() + " " + mismatch);
                }
            }
        }

        /** Returns the first source/destination state mismatch in one atom. */
        private String firstSliceMismatch(ChunkSlice slice) {
            // Each atom is contained by one chunk, so one immutable snapshot
            // gives fast, consistent read-back without repeated live-world
            // lookups or neighbour chunk access.
            var snapshot = world.getChunkAt(slice.chunkX, slice.chunkZ)
                    .getChunkSnapshot(false, false, false);
            for (int y = slice.sourceMin.y(); y <= slice.sourceMax.y(); y++) {
                for (int x = slice.sourceMin.x(); x <= slice.sourceMax.x(); x++) {
                    for (int z = slice.sourceMin.z(); z <= slice.sourceMax.z(); z++) {
                        BlockVector3 sourcePosition = BlockVector3.at(x, y, z);
                        int destinationX = slice.destinationMin.x() + x - slice.sourceMin.x();
                        int destinationY = slice.destinationMin.y() + y - slice.sourceMin.y();
                        int destinationZ = slice.destinationMin.z() + z - slice.sourceMin.z();
                        var expected = BukkitAdapter.adapt(currentClipboard.getBlock(sourcePosition));
                        var actual = snapshot.getBlockData(
                                Math.floorMod(destinationX, 16), destinationY, Math.floorMod(destinationZ, 16));
                        if (!expected.equals(actual)) {
                            return "source[" + x + "," + y + "," + z + "] -> destination["
                                    + destinationX + "," + destinationY + "," + destinationZ
                                    + "] expected=" + expected.getAsString()
                                    + " actual=" + actual.getAsString();
                        }
                    }
                }
            }
            return null;
        }

        private List<Long> borderChunks(SchematicPlotLayout.Slot slot) {
            LinkedHashSet<Long> unique = new LinkedHashSet<>();
            // Iterate the actual merged PlotSquared plot perimeter, not an
            // inset ring around the schematic paste coordinates.
            int minX = slot.plotMinX - 1;
            int maxX = slot.plotMinX + slot.plotWidthBlocks;
            int minZ = slot.plotMinZ - 1;
            int maxZ = slot.plotMinZ + slot.plotLengthBlocks;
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

                /**
         * Put cutout colours directly onto the existing outer plot-border row:
         * crimson at the CONFIG start, birch through the middle, warped at the
         * CONFIG end. These replace border slabs in-place; no inset/second line
         * is created. Ordinary NORTH/front cutouts and authored LANDMARK sides
         * share the exact same perimeter coordinates.
         */
        private void paintCutoutIndicators(PlotEntry entry, int chunkX, int chunkZ) {
            int y = PluginConfig.getBuildHeight() + 1;
            SchematicPlotLayout.Slot slot = entry.slot;
            Map<CutoutMarkerLayout.BlockPosition, CutoutMarkerLayout.MarkerType> markers = new HashMap<>();
            addCutoutIndicators(markers, CutoutMarkerLayout.Side.NORTH,
                    "cutouts", entry.config.getCutouts(), entry, slot);
            addCutoutIndicators(markers, CutoutMarkerLayout.Side.NORTH,
                    "cutoutN", entry.config.getCutoutN(), entry, slot);
            addCutoutIndicators(markers, CutoutMarkerLayout.Side.EAST,
                    "cutoutE", entry.config.getCutoutE(), entry, slot);
            addCutoutIndicators(markers, CutoutMarkerLayout.Side.SOUTH,
                    "cutoutS", entry.config.getCutoutS(), entry, slot);
            addCutoutIndicators(markers, CutoutMarkerLayout.Side.WEST,
                    "cutoutW", entry.config.getCutoutW(), entry, slot);

            for (Map.Entry<CutoutMarkerLayout.BlockPosition, CutoutMarkerLayout.MarkerType> marker : markers.entrySet()) {
                CutoutMarkerLayout.BlockPosition position = marker.getKey();
                if (Math.floorDiv(position.x(), 16) != chunkX
                        || Math.floorDiv(position.z(), 16) != chunkZ) continue;
                Slab slab = switch (marker.getValue()) {
                    case START -> cutoutStartSlab;
                    case MIDDLE -> cutoutMiddleSlab;
                    case END -> cutoutEndSlab;
                };
                world.getBlockAt(position.x(), y, position.z()).setBlockData(slab, false);
            }
        }

        private static Slab bottomSlab(Material material) {
            Slab slab = (Slab) Bukkit.createBlockData(material);
            slab.setType(Slab.Type.BOTTOM);
            return slab;
        }

        private void addCutoutIndicators(
                Map<CutoutMarkerLayout.BlockPosition, CutoutMarkerLayout.MarkerType> target,
                CutoutMarkerLayout.Side side,
                String configField,
                AbstractSchematicConfig.RoadCutout[] cutouts,
                PlotEntry entry,
                SchematicPlotLayout.Slot slot) {
            if (cutouts == null) return;
            for (AbstractSchematicConfig.RoadCutout cutout : cutouts) {
                if (cutout == null) continue;
                try {
                    for (CutoutMarkerLayout.Marker marker : CutoutMarkerLayout.markersOnBorder(side,
                            slot.x, slot.z,
                            slot.plotMinX, slot.plotMinZ,
                            slot.plotMinX + slot.plotWidthBlocks,
                            slot.plotMinZ + slot.plotLengthBlocks,
                            slot.width, slot.length,
                            cutout.startPoint, cutout.length)) {
                        target.merge(marker.position(), marker.type(), (existing, incoming) -> {
                            if (existing == CutoutMarkerLayout.MarkerType.MIDDLE) return incoming;
                            return existing;
                        });
                    }
                } catch (IllegalArgumentException invalidVisualSpan) {
                    String warningKey = entry.stableKey + "|" + configField + "|"
                            + side + "|" + cutout.startPoint + "|" + cutout.length;
                    if (reportedCutoutMarkerWarnings.add(warningKey)) {
                        int edgeLength = (side == CutoutMarkerLayout.Side.EAST
                                || side == CutoutMarkerLayout.Side.WEST)
                                ? entry.length : entry.width;
                        String message = "[Metropolis] PlotWorld skipped invalid cutout marker: asset="
                                + entry.originalFileName + ", config=" + entry.configFile.getPath()
                                + ", field=" + configField + ", side=" + side
                                + ", sourceSize=" + entry.width + "x" + entry.length
                                + ", edgeLength=" + edgeLength
                                + ", startPoint=" + cutout.startPoint
                                + ", length=" + cutout.length
                                + ". Schematic paste remains verified; source CONFIG was not changed. "
                                + invalidVisualSpan.getMessage();
                        plugin.getLogger().warning(message);
                        sender.sendMessage(message);
                    }
                }
            }
        }

        private void appendActivePlotIndex(PlotEntry entry) throws IOException {
            String originalFileName = entry.originalFileName;
            String sourceName = originalFileName.toLowerCase(Locale.ROOT).endsWith(".schem")
                    ? originalFileName.substring(0, originalFileName.length() - ".schem".length())
                    : originalFileName;
            PlotworldPlotIndex.Plot placedPlot = new PlotworldPlotIndex.Plot(
                    sourceName, originalFileName, entry.configFile.getCanonicalPath(),
                    entry.slot.x, currentBottomY, entry.slot.z,
                    entry.width, entry.height, entry.length);
            // Create the PlotWorld-only bounds from the actual placed
            // schematic dimensions. The entity markers are not source CONFIG
            // fields and never enter the clipboard or exported .schem.
            try {
                selectionMarkers.ensureForPlacedSchematic(world, placedPlot);
            } catch (RuntimeException markerFailure) {
                throw new IOException("Could not create POS1/POS2 PlotWorld markers for "
                        + originalFileName + ": " + markerFailure.getMessage(), markerFailure);
            }
            PlotworldPlotIndex.append(world, placedPlot);
        }

        private void createLabel(SchematicPlotLayout.Slot slot, int ordinal, String title, String type,
                                 String contexts, int width, int height, int length, boolean unclaimed) {
            double y = PluginConfig.getBuildHeight() + 2.5;
            double z = slot.z - 3.0;
            TextDisplay display = world.spawn(new Location(world, slot.x + width / 2.0, y, z), TextDisplay.class);
            String prefix = "#";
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

        private String contextLabel(PlotEntry entry) {
            return entry.context == null ? "UNDEFINED" : entry.context.name();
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
                world.setSpawnLocation(plotArea.spawnLocation(PluginConfig.getBuildHeight()));
                Files.deleteIfExists(activeMarker.toPath());
                Files.writeString(new File(world.getWorldFolder(), COMPLETE_MARKER).toPath(),
                        "plotsquared=7.6.1\nschematics=" + activePlots.size()
                                + "\nbasePlots=" + planCellCount()
                                + "\nclaimablePlots=" + reservedCount + "\n",
                        StandardCharsets.UTF_8);
            } catch (IOException e) {
                plugin.getLogger().severe("Could not mark PlotSquared plotworld complete: " + e.getMessage());
                sender.sendMessage("All schematic placements finished, but the completion marker could not be saved. See the server log.");
                return;
            }
            sender.sendMessage("PlotSquared plotworld complete: " + activePlots.size()
                    + " schematic assets placed; " + reservedCount + " ordinary vacant plots remain claimable.");
            sender.sendMessage("PlotSquared owns the plot grid, roads, floors, borders, merges and claims. "
                    + "Metro's /metroplot tools save schematic and cutout metadata.");
            teleport(sender, world);
            activePlotworldBuild = null;
            pendingForceTeleportPlayers.clear();
        }

        private long planCellCount() {
            return (long) plotArea.area.getMax().getX() * plotArea.area.getMax().getY();
        }
    }



    private static final class PlotEntry {
        final File file;
        final SchematicConfig config;
        final File configFile;
        final String catalogueKey;
        final String stableKey;
        final String originalFileName;
        final int width;
        final int height;
        final int length;
        final ContextType context;
        final String variantKey;
        final SchematicType schematicType;
        final int catalogueOrder;
        final String depthTier;
        SchematicPlotLayout.Slot slot;
        SourceOccupancyAudit sourceOccupancyAudit;
        int verifiedSlices;

        PlotEntry(File file, SchematicConfig config, File configFile,
                  String catalogueKey, String stableKey, String originalFileName,
                  int width, int height, int length, ContextType context,
                  String variantKey, SchematicType schematicType, int catalogueOrder, String depthTier) {
            this.file = file;
            this.config = config;
            this.configFile = configFile;
            this.catalogueKey = catalogueKey;
            this.stableKey = stableKey;
            this.originalFileName = originalFileName;
            this.width = width;
            this.height = height;
            this.length = length;
            this.context = context;
            this.variantKey = variantKey;
            this.schematicType = schematicType;
            this.catalogueOrder = catalogueOrder;
            this.depthTier = depthTier;
        }
    }

    private static final class SourceOccupancyAudit {
        final long nonAirBlocks;
        final List<String> emptyChunkColumns;
        final String summary;
        boolean reported;

        SourceOccupancyAudit(long nonAirBlocks, List<String> emptyChunkColumns, String summary) {
            this.nonAirBlocks = nonAirBlocks;
            this.emptyChunkColumns = emptyChunkColumns;
            this.summary = summary;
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
