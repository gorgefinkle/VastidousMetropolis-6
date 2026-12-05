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
            throw new IOException("No original .schem sources were found under plugins/Metropolis/done or import.");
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
            String canonical = schematic.getCanonicalPath();
            if (!seen.add(canonical)) {
                throw new IOException("The same original schematic was selected more than once: " + canonical);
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

    private static void teleport(CommandSender sender, World world) {
        if (sender instanceof Player player && player.getWorld() != world) {
            player.teleport(world.getSpawnLocation());
        }
    }

    private final class PlotworldBuild extends org.bukkit.scheduler.BukkitRunnable {
        private final CommandSender sender;
        private final List<SchematicSource> sources;
        private final Set<UUID> forceTeleportPlayers;
        private final List<PlotEntry> prepared = new ArrayList<>();
        private final List<PlotEntry> activePlots = new ArrayList<>();
        private List<Long> requiredPreparationChunks = List.of();
        private int preparationChunkIndex;
        private long gridTotalChunks;

        private volatile int prepareIndex;
        private boolean preflightPending;
        private boolean currentClipboardLoadPending;
        private int mergeCleanupIndex;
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

        private final Slab cutoutMarkerSlab;

        private PlotworldBuild(CommandSender sender, List<SchematicSource> sources, Set<UUID> forceTeleportPlayers) {
            this.sender = sender;
            this.sources = new ArrayList<>(sources);
            this.forceTeleportPlayers = new LinkedHashSet<>(forceTeleportPlayers);
            this.cutoutMarkerSlab = (Slab) Bukkit.createBlockData(Material.RESIN_BRICK_SLAB);
            this.cutoutMarkerSlab.setType(Slab.Type.BOTTOM);
        }

        private void requestForceTeleport(Player player) {
            forceTeleportPlayers.add(player.getUniqueId());
            if (gridReady && world != null) {
                player.sendMessage("Plotworld: -f accepted; teleporting now while schematic placement continues and remaining chunks generate on demand.");
                teleport(player, world);
                forceTeleportPlayers.remove(player.getUniqueId());
            } else {
                player.sendMessage("Plotworld: -f request queued. You will be teleported when the schematic footprints and safe-spawn plot are prepared; remaining plots and roads generate on demand.");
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
                    // The complete PlotSquared grid and asset merges already
                    // exist. Prepare only chunks needed for asset placement,
                    // full floor margins, the safe spawn and integrity checks.
                    if (preparationChunkIndex < requiredPreparationChunks.size()) {
                        processGridChunk();
                        atomsThisTick++;
                        continue;
                    }
                    // PlotSquared has populated every prepared asset/support
                    // chunk. Remove internal roads only within merged asset
                    // rectangles before allowing schematic pastes.
                    if (mergeCleanupIndex < activePlots.size()) {
                        processMergedRoadCleanup();
                        atomsThisTick++;
                        continue;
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
                stage = "preparing schematic/spawn support chunks "
                        + preparationChunkIndex + "/" + requiredPreparationChunks.size()
                        + " (" + gridTotalChunks + " finite-area chunks total; ordinary plots and roads remain on-demand)";
            } else if (mergeCleanupIndex < activePlots.size()) {
                stage = "removing PlotSquared road strips inside merged asset plots "
                        + mergeCleanupIndex + "/" + activePlots.size();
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
            ContextType primary = primaryContext(config);
            String variantKey = config.getVariantKey();
            if (variantKey == null || variantKey.isBlank()) variantKey = config.getBuildName();
            if (variantKey == null || variantKey.isBlank()) variantKey = file.getName();
            return new PlotEntry(file, config, configFile, file.getName(), width, height, length,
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
                            String key = entry.file.getCanonicalPath();
                            requests.add(new SchematicPlotLayout.Request(
                                    key, entry.variantKey, entry.context, entry.schematicType,
                                    entry.width, entry.height, entry.length, false, entry.catalogueOrder));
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
                    + plan.widthPlots + "×" + plan.depthPlots + " base plots; "
                    + activePlots.size() + " server-reserved schematic footprints; "
                    + reservedCount + " ordinary claimable plots; "
                    + gridTotalChunks + " chunks in the finite PlotSquared area; "
                    + requiredPreparationChunks.size() + " asset/spawn/support chunks will be prepared up front.";
            sender.sendMessage(message);
            plugin.getLogger().info(message);
            sender.sendMessage("PlotSquared retains the 50:50 green/lime plot-floor mix, stone-brick roads, smooth-stone slab outer wrappers, plot geometry, persistent merges and claims. Resin-brick slabs remain exclusive to authored cutout indicators.");
            sender.sendMessage("The complete PlotSquared grid and all asset merges are registered before generation. Only schematic footprints, their full floor margins, the spawn plot and boundary-verification chunks are prepared now; ordinary plots and roads generate normally on demand.");
            sender.sendMessage("Schematic pastes use fixed 16-block-high atoms within a 4 ms tick budget; clipboard decoding runs off-thread.");
        }

        /**
         * Count the complete finite PlotSquared rectangle for diagnostics, but
         * queue only chunks needed for the asset workspace and safe spawn.
         * Plot registration and all asset merging are complete before this
         * method runs. All other ordinary plots and roads stay on-demand.
         */
        private void prepareRequiredPreparationChunks() throws IOException {
            long width = (long) plotArea.maxChunkX - plotArea.minChunkX + 1L;
            long depth = (long) plotArea.maxChunkZ - plotArea.minChunkZ + 1L;
            if (width < 1L || depth < 1L) {
                throw new IOException("The finite PlotSquared area has invalid chunk bounds.");
            }
            gridTotalChunks = Math.multiplyExact(width, depth);
            List<SchematicPlotLayout.Slot> slots = activePlots.stream()
                    .map(entry -> entry.slot)
                    .toList();
            requiredPreparationChunks = PlotSquaredPlotworld.requiredPreparationChunks(plotArea, slots);
            if (requiredPreparationChunks.isEmpty()) {
                throw new IOException("PlotSquared returned no chunks for the asset and spawn preparation queue.");
            }
            preparationChunkIndex = 0;
        }

        /** Generate one required asset/spawn/support chunk; all other chunks stay on-demand. */
        private void processGridChunk() throws IOException {
            long key = requiredPreparationChunks.get(preparationChunkIndex);
            int chunkX = (int) (key >> 32);
            int chunkZ = (int) key;
            boolean chunkAlreadyGenerated = world.isChunkGenerated(chunkX, chunkZ);
            org.bukkit.Chunk generatedChunk = world.getChunkAt(chunkX, chunkZ);
            if (chunkAlreadyGenerated) {
                // Bukkit does not replay populators for chunks that were already
                // generated before the PlotSquared area was attached.
                PlotSquaredPlotworld.augmentPreviouslyGeneratedChunk(plotArea, generatedChunk);
            }
            // Chunk 0,0 contains the centre of PlotSquared's first base plot.
            // Verify the native P2 pattern before any schematic paste.
            if (!plotSquaredGenerationVerified && chunkX == 0 && chunkZ == 0) {
                PlotSquaredPlotworld.verifyAugmentedChunk(plotArea);
                plotSquaredGenerationVerified = true;
                String verified = "PlotSquared augmented generation verified in chunk 0,0.";
                sender.sendMessage(verified);
                plugin.getLogger().info(verified);
            }
            preparationChunkIndex++;

            if (preparationChunkIndex % 128 == 0
                    || preparationChunkIndex == requiredPreparationChunks.size()) {
                String progress = "PlotSquared asset/spawn support chunks prepared: "
                        + preparationChunkIndex + "/" + requiredPreparationChunks.size()
                        + " (ordinary plot and road chunks remain on-demand).";
                sender.sendMessage(progress);
                plugin.getLogger().info(progress);
            }
            if (preparationChunkIndex == requiredPreparationChunks.size()) {
                PlotSquaredPlotworld.verifySelectiveSubstrate(plotArea, activePlots.get(0).slot);
                String ready = "All required schematic footprints, full floor margins, spawn and boundary-verification chunks are generated. Ordinary-plot dirt/stone, road clearance and asset-footprint clearance checks passed. Removing internal roads from merged asset footprints.";
                sender.sendMessage(ready);
                plugin.getLogger().info(ready);
            }
        }

        private void processMergedRoadCleanup() throws IOException {
            PlotEntry entry = activePlots.get(mergeCleanupIndex);
            PlotSquaredPlotworld.removeInternalRoads(plotArea, entry.slot);
            mergeCleanupIndex++;
            if (mergeCleanupIndex % 25 == 0 || mergeCleanupIndex == activePlots.size()) {
                String progress = "PlotSquared merged-road cleanup: "
                        + mergeCleanupIndex + "/" + activePlots.size() + " asset footprints.";
                sender.sendMessage(progress);
                plugin.getLogger().info(progress);
            }
            if (!gridReady && mergeCleanupIndex == activePlots.size()) {
                PlotSquaredPlotworld.verifyOuterBoundaryWrappers(plotArea);
                gridReady = true;
                String ready = "PlotSquared asset footprints, full floor margins, safe spawn and outer smooth-stone wrappers are verified. Beginning schematic placement; remaining claimable plots and roads generate on demand.";
                sender.sendMessage(ready);
                plugin.getLogger().info(ready);
                teleportForceRequestedPlayers();
            }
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
                    contextLabel(currentPlot.config), currentPlot.width, currentPlot.height, currentPlot.length, false);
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

        /**
         * Overlay a resin-brick slab on every authored CONFIG cutout span.
         * PlotSquared supplies the smooth-stone perimeter wrapper everywhere else. Ordinary
         * cutouts map to the source NORTH/front edge; LANDMARK configs may
         * additionally define fixed NORTH/EAST/SOUTH/WEST spans.
         */
        private void paintCutoutIndicators(PlotEntry entry, int chunkX, int chunkZ) {
            int y = PluginConfig.getBuildHeight() + 1;
            SchematicPlotLayout.Slot slot = entry.slot;
            Set<CutoutMarkerLayout.BlockPosition> positions = new HashSet<>();
            addCutoutIndicators(positions, CutoutMarkerLayout.Side.NORTH,
                    entry.config.getCutouts(), slot);
            addCutoutIndicators(positions, CutoutMarkerLayout.Side.NORTH,
                    entry.config.getCutoutN(), slot);
            addCutoutIndicators(positions, CutoutMarkerLayout.Side.EAST,
                    entry.config.getCutoutE(), slot);
            addCutoutIndicators(positions, CutoutMarkerLayout.Side.SOUTH,
                    entry.config.getCutoutS(), slot);
            addCutoutIndicators(positions, CutoutMarkerLayout.Side.WEST,
                    entry.config.getCutoutW(), slot);

            for (CutoutMarkerLayout.BlockPosition position : positions) {
                if (Math.floorDiv(position.x(), 16) != chunkX
                        || Math.floorDiv(position.z(), 16) != chunkZ) continue;
                world.getBlockAt(position.x(), y, position.z())
                        .setBlockData(cutoutMarkerSlab, false);
            }
        }

        private void addCutoutIndicators(Set<CutoutMarkerLayout.BlockPosition> target,
                                         CutoutMarkerLayout.Side side,
                                         AbstractSchematicConfig.RoadCutout[] cutouts,
                                         SchematicPlotLayout.Slot slot) {
            if (cutouts == null) return;
            for (AbstractSchematicConfig.RoadCutout cutout : cutouts) {
                if (cutout == null) continue;
                target.addAll(CutoutMarkerLayout.blocks(side, slot.x, slot.z,
                        slot.width, slot.length, cutout.startPoint, cutout.length));
            }
        }

        private void appendActivePlotIndex(PlotEntry entry) throws IOException {
            String originalFileName = entry.originalFileName;
            String sourceName = originalFileName.toLowerCase(Locale.ROOT).endsWith(".schem")
                    ? originalFileName.substring(0, originalFileName.length() - ".schem".length())
                    : originalFileName;
            PlotworldPlotIndex.append(world, new PlotworldPlotIndex.Plot(
                    sourceName, originalFileName, entry.configFile.getCanonicalPath(),
                    entry.slot.x, currentBottomY, entry.slot.z,
                    entry.width, entry.height, entry.length));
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
        final String originalFileName;
        final int width;
        final int height;
        final int length;
        final ContextType context;
        final String variantKey;
        final SchematicType schematicType;
        final int catalogueOrder;
        SchematicPlotLayout.Slot slot;

        PlotEntry(File file, SchematicConfig config, File configFile, String originalFileName,
                  int width, int height, int length, ContextType context,
                  String variantKey, SchematicType schematicType, int catalogueOrder) {
            this.file = file;
            this.config = config;
            this.configFile = configFile;
            this.originalFileName = originalFileName;
            this.width = width;
            this.height = height;
            this.length = length;
            this.context = context;
            this.variantKey = variantKey;
            this.schematicType = schematicType;
            this.catalogueOrder = catalogueOrder;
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
