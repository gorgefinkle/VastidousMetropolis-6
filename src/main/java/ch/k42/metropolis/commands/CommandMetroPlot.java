package ch.k42.metropolis.commands;

import ch.k42.metropolis.grid.urbanGrid.enums.ContextType;
import ch.k42.metropolis.grid.urbanGrid.enums.RoadType;
import ch.k42.metropolis.grid.urbanGrid.enums.SchematicType;
import ch.k42.metropolis.minions.Nimmersatt;
import ch.k42.metropolis.plugin.MetropolisPlugin;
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
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import io.papermc.paper.event.player.AsyncChatEvent;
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
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final PlainTextComponentSerializer PLAIN = PlainTextComponentSerializer.plainText();

    private final MetropolisPlugin plugin;
    private final Map<UUID, SelectedPlot> selected = new ConcurrentHashMap<>();
    private final Map<UUID, PendingInput> pending = new ConcurrentHashMap<>();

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
            sender.sendMessage("Usage: /metroplot select | save [name] | tag <add|remove> [CONTEXT]");
            return true;
        }
        if ("select".equalsIgnoreCase(args[0]) && args.length == 1) {
            select(sender);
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
        sender.sendMessage("Usage: /metroplot select | save [name] | tag <add|remove> [CONTEXT]");
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) return matching(List.of("select", "save", "tag"), args[0]);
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
            player.sendMessage("The plotworld catalogue is not marked complete yet; plot selection is disabled until it finishes.");
            return;
        }

        try {
            PlotworldPlotIndex.Plot plot = PlotworldPlotIndex.at(player.getWorld(), player.getLocation());
            if (plot != null) {
                if (plot.unclaimed) {
                    BlockVector3 min = BlockVector3.at(plot.minX, plot.minY, plot.minZ);
                    BlockVector3 max = BlockVector3.at(plot.minX + plot.width - 1,
                            plot.minY + plot.height - 1, plot.minZ + plot.length - 1);
                    SelectedPlot selectedPlot = SelectedPlot.created(player.getWorld(), min, max);
                    setWorldEditSelection(player, selectedPlot.min, selectedPlot.max);
                    this.selected.put(player.getUniqueId(), selectedPlot);
                    player.sendMessage("Selected reserved future-build plot '" + plot.sourceName + "' ("
                            + plot.width + "×" + plot.length + " blocks, full build height).");
                    player.sendMessage("Build inside the selected bounds, then use /metroplot save <name> to save it as an unincorporated schematic.");
                    return;
                }
                SelectedPlot selectedPlot = SelectedPlot.original(player.getWorld(), plot);
                setWorldEditSelection(player, selectedPlot.min, selectedPlot.max);
                this.selected.put(player.getUniqueId(), selectedPlot);
                player.sendMessage("Selected original schematic plot '" + plot.sourceName + "' ("
                        + plot.width + "×" + plot.height + "×" + plot.length + " blocks).");
                player.sendMessage("Use /metroplot save to save under the original schematic name, or /metroplot save <name> for a renamed copy.");
                return;
            }
        } catch (IOException failure) {
            player.sendMessage("Could not read the plot index: " + failure.getMessage());
            return;
        }

        // An unindexed plot is selected with the player's existing WorldEdit cuboid.
        // This is the supported route for new plots that are not in the catalogue.
        try {
            Region region = currentWorldEditSelection(player);
            if (!(region instanceof CuboidRegion)) {
                player.sendMessage("No original plot is under you. Make a WorldEdit cuboid selection around the new plot, then run /metroplot select.");
                return;
            }
            validateRegion(player.getWorld(), region);
            SelectedPlot selectedPlot = SelectedPlot.created(player.getWorld(),
                    region.getMinimumPoint(), region.getMaximumPoint());
            this.selected.put(player.getUniqueId(), selectedPlot);
            player.sendMessage("Selected a new unincorporated plot ("
                    + region.getWidth() + "×" + region.getHeight() + "×" + region.getLength() + " blocks).");
            player.sendMessage("Save it with /metroplot save <name>; a new plot must have a name.");
        } catch (Exception failure) {
            player.sendMessage("No plot was selected. Stand inside an original catalogue plot, or make a WorldEdit cuboid selection first. "
                    + failure.getMessage());
        }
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
        try {
            ensureSelectionStillMatches(player, plot);
            String safeName = safeFileName(requestedName);
            Path folder = unincorporatedFolder();
            Files.createDirectories(folder);
            Path destination = folder.resolve(safeName + ".schem");
            if (Files.exists(destination)) {
                player.sendMessage("Not saved: " + destination.getFileName()
                        + " already exists in plugins/Metropolis/unincorporated-schematics. Choose another name; existing work is never overwritten.");
                return;
            }

            Region region = new CuboidRegion(plot.min, plot.max);
            Clipboard clipboard = new BlockArrayClipboard(region);
            clipboard.setOrigin(plot.min);
            ForwardExtentCopy copy = new ForwardExtentCopy(
                    BukkitAdapter.adapt(player.getWorld()), region, clipboard, plot.min);
            copy.setCopyingEntities(false);
            copy.setCopyingBiomes(false);
            Operations.complete(copy);

            ClipboardFormat format = ClipboardFormats.findByFile(destination.toFile());
            if (format == null) throw new IOException("WorldEdit cannot write Sponge .schem files on this server.");
            try (OutputStream output = Files.newOutputStream(destination,
                    StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
                 ClipboardWriter writer = format.getWriter(output)) {
                writer.write(clipboard);
            } catch (Exception failure) {
                Files.deleteIfExists(destination);
                throw failure;
            }

            plot.savedName = safeName;
            player.sendMessage("Saved " + destination.toAbsolutePath());
            player.sendMessage("The schematic is unincorporated and was not added to the active cache or import queue.");
        } catch (Exception failure) {
            player.sendMessage("Could not save the selected plot: " + failure.getMessage());
            plugin.getLogger().warning("Plot save failed for " + player.getName() + ": " + failure);
        }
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
            if (plot.original) {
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
            if (plot.original) syncMatchingCacheConfigs(plot.cacheConfigPath, configPath, root);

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
            if (plot.original) {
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

            if (plot.original) syncMatchingCacheConfigs(plot.cacheConfigPath, configPath, root);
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
        if (Files.exists(config)) {
            throw new IOException("A config already exists at " + config.getFileName() + "; it was not overwritten.");
        }

        JsonObject root = new JsonObject();
        root.addProperty("buildName", input.plot.savedName);
        JsonArray names = new JsonArray();
        names.add(schematic.getFileName().toString());
        root.add("schematics", names);
        root.addProperty("schematicType", input.schematicType.name());
        JsonArray contexts = new JsonArray();
        input.contexts.stream().sorted().forEach(contexts::add);
        root.add("context", contexts);
        root.addProperty("roadType", roadType.name());
        root.addProperty("Clear", input.clear);
        root.addProperty("groundLevelY", 0);
        root.addProperty("rotate", true);
        root.addProperty("roadFacing", true);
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

    private static final class SelectedPlot {
        final UUID worldId;
        final BlockVector3 min;
        final BlockVector3 max;
        final boolean original;
        final String sourceName;
        final String schematicFileName;
        final String cacheConfigPath;
        String savedName;

        private SelectedPlot(UUID worldId, BlockVector3 min, BlockVector3 max, boolean original,
                             String sourceName, String schematicFileName, String cacheConfigPath) {
            this.worldId = worldId;
            this.min = min;
            this.max = max;
            this.original = original;
            this.sourceName = sourceName;
            this.schematicFileName = schematicFileName;
            this.cacheConfigPath = cacheConfigPath;
            this.savedName = null;
        }

        static SelectedPlot original(World world, PlotworldPlotIndex.Plot plot) {
            BlockVector3 min = BlockVector3.at(plot.minX, plot.minY, plot.minZ);
            BlockVector3 max = BlockVector3.at(plot.minX + plot.width - 1,
                    plot.minY + plot.height - 1, plot.minZ + plot.length - 1);
            return new SelectedPlot(world.getUID(), min, max, true, plot.sourceName,
                    plot.schematicFileName, plot.cacheConfigPath);
        }

        static SelectedPlot created(World world, BlockVector3 min, BlockVector3 max) {
            return new SelectedPlot(world.getUID(), min, max, false, null, null, null);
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
