package ch.k42.metropolis.commands;

import ch.k42.metropolis.grid.urbanGrid.clipboard.ClipboardProvider;
import ch.k42.metropolis.grid.urbanGrid.config.SchematicConfig;
import ch.k42.metropolis.grid.urbanGrid.enums.ContextType;
import ch.k42.metropolis.plugin.MetropolisPlugin;
import com.sk89q.worldedit.EditSession;
import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardFormat;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardFormats;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardReader;
import com.sk89q.worldedit.function.operation.Operation;
import com.sk89q.worldedit.function.operation.Operations;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.regions.Region;
import com.sk89q.worldedit.util.SideEffect;
import com.sk89q.worldedit.util.SideEffectSet;
import com.sk89q.worldedit.session.ClipboardHolder;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.bukkit.Bukkit;
import org.bukkit.Difficulty;
import org.bukkit.GameRule;
import org.bukkit.Location;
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
    public static final String PLOTWORLD_NAME = "MetropolisPlotworld";
    private static final String COMPLETE_MARKER = ".metropolis-plotworld-complete";
    private static final String ACTIVE_MARKER = ".metropolis-plotworld-in-progress";

    private final MetropolisPlugin plugin;
    private boolean building;

    public CommandMetro(MetropolisPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("metropolis.command")) {
            sender.sendMessage("You do not have permission to use /metro.");
            return true;
        }
        if (args.length != 1 || !"plotworld".equalsIgnoreCase(args[0])) {
            sender.sendMessage("Usage: /metro plotworld");
            return true;
        }
        startPlotworld(sender);
        return true;
    }

    private void startPlotworld(CommandSender sender) {
        if (building) {
            sender.sendMessage("The schematic plotworld catalogue is already being built.");
            return;
        }

        File worldFolder = new File(Bukkit.getWorldContainer(), PLOTWORLD_NAME);
        World existing = Bukkit.getWorld(PLOTWORLD_NAME);
        File completeMarker = new File(worldFolder, COMPLETE_MARKER);
        if (existing != null || worldFolder.exists()) {
            if (completeMarker.isFile()) {
                // Bukkit does not necessarily preload plugin-created worlds on
                // restart. Reattach the same empty generator when opening the
                // saved catalogue; never regenerate its already-edited chunks.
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
                    saved.generator(new PlotworldChunkGenerator());
                    existing = Bukkit.createWorld(saved);
                }
                if (existing != null) {
                    sender.sendMessage("The schematic plotworld already exists. Existing edits were preserved.");
                    teleport(sender, existing);
                } else {
                    sender.sendMessage("The saved schematic plotworld exists, but Paper could not load it. Check the server log.");
                }
            } else {
                sender.sendMessage("A MetropolisPlotworld folder already exists but its catalogue is not marked complete. "
                        + "It was not overwritten, to protect any schematic edits. Back it up and remove that world folder before creating a fresh catalogue.");
            }
            return;
        }

        ClipboardProvider provider = plugin.getClipboardProvider();
        List<File> schematics;
        try {
            schematics = provider == null ? List.of() : provider.getInitialSchematicFiles();
            validateCatalogue(schematics);
        } catch (Exception failure) {
            sender.sendMessage("Plotworld catalogue preflight failed; no world was created: " + failure.getMessage());
            plugin.getLogger().severe("Plotworld catalogue preflight failed: " + failure);
            return;
        }

        WorldCreator creator = new WorldCreator(PLOTWORLD_NAME);
        creator.environment(World.Environment.NORMAL);
        creator.generateStructures(false);
        creator.generator(new PlotworldChunkGenerator());
        World world = Bukkit.createWorld(creator);
        if (world == null) {
            sender.sendMessage("Could not create " + PLOTWORLD_NAME + ". Check the server log.");
            return;
        }

        configureWorld(world);
        File active = new File(world.getWorldFolder(), ACTIVE_MARKER);
        try {
            Files.writeString(active.toPath(), "Metropolis schematic catalogue generation started\n", StandardCharsets.UTF_8);
        } catch (IOException e) {
            sender.sendMessage("Could not create the plotworld safety marker: " + e.getMessage());
            return;
        }

        this.building = true;
        sender.sendMessage("Creating " + PLOTWORLD_NAME + " with " + schematics.size()
                + " original schematics. Each schematic appears once, unrotated, with a 16-block clear gap.");
        sender.sendMessage("This is a flat editing workspace: no decay, no wilderness, and no procedural terrain features.");
        teleport(sender, world);
        new CatalogueBuild(sender, world, schematics, active).runTaskTimer(plugin, 1L, 1L);
    }

    /**
     * Validate the complete source inventory before creating the world. A
     * missing file, invalid config, duplicate source, or unsupported format
     * must not leave a half-built catalogue that needs manual folder removal.
     * Clipboard payloads are parsed immediately before their individual paste
     * so the full catalogue is never retained as a second in-memory copy.
     */
    private static void validateCatalogue(List<File> schematics) throws IOException {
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
        world.setSpawnLocation(8, 64, 8);
        world.getChunkAt(0, 0);
    }

    private static void teleport(CommandSender sender, World world) {
        if (sender instanceof Player player && player.getWorld() != world) {
            player.teleport(world.getSpawnLocation());
        }
    }

    private final class CatalogueBuild extends org.bukkit.scheduler.BukkitRunnable {
        private final CommandSender sender;
        private final World world;
        private final List<File> files;
        private final File activeMarker;
        private final SchematicPlotLayout layout = new SchematicPlotLayout();
        private int index;

        private CatalogueBuild(CommandSender sender, World world, List<File> files, File activeMarker) {
            this.sender = sender;
            this.world = world;
            this.files = new ArrayList<>(files);
            this.activeMarker = activeMarker;
        }

        @Override
        public void run() {
            if (index >= files.size()) {
                finish();
                return;
            }
            File schematicFile = files.get(index);
            try {
                pasteOne(schematicFile, index + 1);
                index++;
                if (index % 10 == 0 || index == files.size()) {
                    sender.sendMessage("Schematic catalogue: " + index + "/" + files.size() + " placed.");
                }
            } catch (Exception failure) {
                cancel();
                building = false;
                sender.sendMessage("Plotworld stopped at schematic " + (index + 1) + "/" + files.size()
                        + " (" + schematicFile.getName() + "). Nothing was deleted. See the server log for details.");
                plugin.getLogger().severe("Plotworld paste failed for " + schematicFile.getAbsolutePath() + ": " + failure);
                failure.printStackTrace();
                writeFailureMarker(world, failure);
            }
        }

        private void pasteOne(File file, int ordinal) throws Exception {
            File configFile = new File(file.getParentFile(), "CONFIG.json");
            SchematicConfig config = SchematicConfig.fromFile(configFile);
            if (config == null) {
                throw new IOException("Missing or invalid CONFIG.json beside " + file.getName());
            }
            ClipboardFormat format = ClipboardFormats.findByFile(file);
            if (format == null) {
                throw new IOException("Unrecognised schematic format: " + file.getName());
            }

            com.sk89q.worldedit.extent.clipboard.Clipboard clipboard;
            try (ClipboardReader reader = format.getReader(new FileInputStream(file))) {
                clipboard = reader.read();
            }
            Region region = clipboard.getRegion();
            int width = region.getWidth();
            int height = region.getHeight();
            int length = region.getLength();
            SchematicPlotLayout.Slot slot = layout.next(width, height, length);

            int groundLevel = config.getGroundLevelY();
            if (groundLevel == 0) {
                groundLevel = estimateGroundLevel(clipboard);
                config.setGroundLevelY(groundLevel);
            }
            int bottomY = 64 - groundLevel;
            BlockVector3 min = region.getMinimumPoint();
            BlockVector3 origin = clipboard.getOrigin();
            BlockVector3 destinationMin = BlockVector3.at(slot.x, bottomY, slot.z);
            BlockVector3 target = destinationMin.subtract(min.subtract(origin));

            // Direct WorldEdit paste: source block states and NBT are retained,
            // air is included to preserve the exact authored bounding volume,
            // and no Metropolis decay/population code is called.
            try (EditSession session = WorldEdit.getInstance().newEditSession(BukkitAdapter.adapt(world))) {
                session.setSideEffectApplier(SideEffectSet.none()
                        .with(SideEffect.LIGHTING, SideEffect.State.ON)
                        .with(SideEffect.NETWORK, SideEffect.State.ON));
                session.setTrackingHistory(false);
                session.setReorderMode(EditSession.ReorderMode.NONE);
                Operation operation = new ClipboardHolder(clipboard)
                        .createPaste(session)
                        .to(target)
                        .ignoreAirBlocks(false)
                        .build();
                Operations.complete(operation);
            }

            String originalFileName = plugin.getClipboardProvider() == null
                    ? null : plugin.getClipboardProvider().getOriginalSchematicName(file);
            if (originalFileName == null || originalFileName.isBlank()) {
                List<String> configuredNames = config.getSchematics().stream()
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
                    sourceName, originalFileName, configFile.getCanonicalPath(),
                    slot.x, bottomY, slot.z, width, height, length));

            String title = config.getBuildName();
            if (title == null || title.isBlank()) {
                title = file.getParentFile().getName().substring(0, Math.min(8, file.getParentFile().getName().length()));
            }
            String type = config.getSchematicType() == null ? "UNCATEGORIZED" : config.getSchematicType().name();
            String contexts = contextLabel(config);
            createLabel(slot, ordinal, title, type, contexts, width, height, length);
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

        private String contextLabel(SchematicConfig config) {
            try {
                List<ContextType> contexts = config.getContext();
                if (contexts == null || contexts.isEmpty()) return "none";
                return String.join(",", contexts.stream().map(Enum::name).toList());
            } catch (RuntimeException missingContext) {
                return "none";
            }
        }

        private void createLabel(SchematicPlotLayout.Slot slot, int ordinal, String title, String type,
                                 String contexts, int width, int height, int length) {
            Location at = new Location(world, slot.x + width / 2.0, 65.0, slot.z - 3.0);
            TextDisplay display = world.spawn(at, TextDisplay.class);
            display.text(Component.text(String.format(Locale.ROOT, "#%03d  %s\n%s | %s\n%s",
                    ordinal, title, type, contexts, width + "×" + height + "×" + length)));
            display.setAlignment(TextDisplay.TextAlignment.CENTER);
            display.setLineWidth(120);
            display.setDefaultBackground(true);
            display.setShadowed(true);
            display.setSeeThrough(true);
            display.setBillboard(Display.Billboard.CENTER);
            display.setInvulnerable(true);
            display.setGravity(false);
            display.setPersistent(true);
        }

        private void finish() {
            cancel();
            building = false;
            try {
                Files.deleteIfExists(activeMarker.toPath());
                Files.writeString(new File(world.getWorldFolder(), COMPLETE_MARKER).toPath(),
                        "schematics=" + files.size() + "\n", StandardCharsets.UTF_8);
            } catch (IOException e) {
                plugin.getLogger().severe("Could not mark plotworld catalogue complete: " + e.getMessage());
                sender.sendMessage("All schematics were placed, but the completion marker could not be saved. See the server log.");
                return;
            }
            sender.sendMessage("Schematic plotworld complete: " + files.size() + " original schematics placed once each.");
            sender.sendMessage("The world is saved as " + PLOTWORLD_NAME + ". Your edits will remain when you leave.");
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
