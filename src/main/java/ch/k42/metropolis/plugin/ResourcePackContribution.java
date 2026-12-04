package ch.k42.metropolis.plugin;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.event.server.PluginEnableEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

/** Installs the ROAD/HIGHWAY physical sign-block models and registers them with ResourcePackManager when present. */
public final class ResourcePackContribution {
    private static final String PLUGIN_RELATIVE_PATH = "Metropolis/street-sign-pack";
    private static final String BOARD_MODEL_PATH = "assets/metropolis/models/item/street_sign_board.json";
    private static final String LEGACY_NOTE_BLOCK_PATH = "assets/minecraft/blockstates/note_block.json";
    private static final List<String> ASSETS = List.of(
            "pack.mcmeta",
            "assets/metropolis/items/street_sign_board.json",
            BOARD_MODEL_PATH,
            "assets/metropolis/items/road_sign.json",
            "assets/metropolis/items/highway_sign.json",
            "assets/metropolis/models/item/road_sign.json",
            "assets/metropolis/models/item/highway_sign.json",
            "assets/metropolis/models/block/road_sign.json",
            "assets/metropolis/models/block/highway_sign.json",
            "assets/minecraft/blockstates/crimson_wall_sign.json",
            "assets/minecraft/blockstates/warped_wall_sign.json",
            "assets/minecraft/items/crimson_sign.json",
            "assets/minecraft/items/warped_sign.json");

    // The exact previous plugin-owned model. Upgrade only an untouched copy so an administrator's
    // customized item model is never silently overwritten.
    private static final String LEGACY_ITEM_MODEL = """
            {
              "textures": {
                "plate": "minecraft:block/green_concrete",
                "edge": "minecraft:block/light_gray_concrete"
              },
              "elements": [
                {
                  "from": [0, 5, 7],
                  "to": [16, 11, 9],
                  "faces": {
                    "north": { "texture": "#plate", "uv": [0, 5, 16, 11] },
                    "south": { "texture": "#plate", "uv": [0, 5, 16, 11] },
                    "east": { "texture": "#edge" },
                    "west": { "texture": "#edge" },
                    "up": { "texture": "#edge" },
                    "down": { "texture": "#edge" }
                  }
                }
              ],
              "display": {
                "fixed": {
                  "translation": [0, 0, 0],
                  "scale": [1, 1, 1]
                }
              }
            }
            """;

    // Exact R41 built-in model. Upgrade this known default to the Blockbench model while leaving
    // administrator-edited models untouched.
    private static final String R41_DEFAULT_ITEM_MODEL = """
            {
              "textures": {
                "plate": "minecraft:block/green_concrete",
                "edge": "minecraft:block/light_gray_concrete"
              },
              "elements": [
                {
                  "from": [-16, 4, 7],
                  "to": [32, 12, 9],
                  "faces": {
                    "north": { "texture": "#plate", "uv": [0, 4, 16, 12] },
                    "south": { "texture": "#plate", "uv": [0, 4, 16, 12] },
                    "east": { "texture": "#edge" },
                    "west": { "texture": "#edge" },
                    "up": { "texture": "#edge" },
                    "down": { "texture": "#edge" }
                  }
                }
              ],
              "display": {
                "fixed": {
                  "translation": [0, 0, 0],
                  "scale": [1, 1, 1]
                }
              }
            }
            """;

    // Delete only the original plugin file. A combined/custom note-block definition is preserved.
    private static final String LEGACY_NOTE_BLOCK_BLOCKSTATE = """
            {
              "variants": {
                "instrument=harp,note=20,powered=false": {
                  "model": "metropolis:block/street_sign_board"
                },
                "instrument=harp,note=21,powered=false": {
                  "model": "metropolis:block/street_sign_board",
                  "y": 90
                },
                "": {
                  "model": "minecraft:block/note_block"
                }
              }
            }
            """;

    private static volatile boolean registered;
    private static volatile boolean sourceRegistered;
    private static volatile boolean enableHookRegistered;
    private static int registrationFailures;
    private static BukkitTask retryTask;

    private ResourcePackContribution() { }

    /** True only after the contribution has been merged successfully by ResourcePackManager. */
    public static boolean isRegistered() { return registered; }

    public static void install(MetropolisPlugin plugin) {
        registered = false;
        sourceRegistered = false;
        enableHookRegistered = false;
        registrationFailures = 0;
        if (retryTask != null) { retryTask.cancel(); retryTask = null; }
        Path root = plugin.getDataFolder().toPath().resolve("street-sign-pack");
        try {
            Files.deleteIfExists(root.resolve("assets/metropolis/items/street_sign_pole.json"));
            Files.deleteIfExists(root.resolve("assets/metropolis/models/item/street_sign_pole.json"));
            removeLegacyNoteBlockOverride(plugin, root.resolve(LEGACY_NOTE_BLOCK_PATH));
            for (String relative : ASSETS) installAsset(plugin, root, relative);
        } catch (IOException failure) {
            plugin.getLogger().severe("Could not install municipal street-sign resource-pack assets: " + failure.getMessage());
            return;
        }

        // Metropolis is a STARTUP plugin, while ResourcePackManager may be POSTWORLD.
        // A softdepend cannot make a STARTUP plugin wait for a later load phase. Listen
        // for the actual enable event and register after that plugin has completed onEnable.
        registerLateEnableHook(plugin);
        if (!attemptRegistration(plugin)) {
            if (Bukkit.getPluginManager().isPluginEnabled("ResourcePackManager")) {
                scheduleRetry(plugin);
            } else {
                plugin.getLogger().info("Municipal sign assets installed; ResourcePackManager is not enabled yet. "
                        + "Registration will be retried when ResourcePackManager enables.");
            }
        }
    }

    private static synchronized void registerLateEnableHook(MetropolisPlugin plugin) {
        if (enableHookRegistered) return;
        Bukkit.getPluginManager().registerEvents(new Listener() {
            @EventHandler
            public void onPluginEnable(PluginEnableEvent event) {
                if (!"ResourcePackManager".equalsIgnoreCase(event.getPlugin().getName())) return;
                // PluginEnableEvent fires after onEnable, but ResourcePackManager may
                // still be doing its own delayed initial pack merge/autohost. Let that
                // settle before asking it to merge Metropolis as a second source.
                Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    if (!attemptRegistration(plugin)) scheduleRetry(plugin);
                }, 100L);
            }

            @EventHandler
            public void onPluginDisable(PluginDisableEvent event) {
                if (!"ResourcePackManager".equalsIgnoreCase(event.getPlugin().getName())) return;
                registered = false;
                sourceRegistered = false;
            }
        }, plugin);
        enableHookRegistered = true;
    }

    private static synchronized boolean attemptRegistration(MetropolisPlugin plugin) {
        if (!plugin.isEnabled() || !Bukkit.getPluginManager().isPluginEnabled("ResourcePackManager")) {
            return false;
        }

        try {
            Plugin manager = Bukkit.getPluginManager().getPlugin("ResourcePackManager");
            if (manager == null) throw new IllegalStateException("ResourcePackManager was enabled but not found");
            Class<?> api = Class.forName("com.magmaguy.resourcepackmanager.api.ResourcePackManagerAPI",
                    true, manager.getClass().getClassLoader());

            if (!sourceRegistered) {
                Method register = api.getMethod("registerLocalResourcePack", String.class, String.class,
                        boolean.class, boolean.class, boolean.class, String.class);
                register.invoke(null, plugin.getName(), PLUGIN_RELATIVE_PATH, false, false, false,
                        "metropolis signs reload");
                sourceRegistered = true;
                plugin.getLogger().info("Registered Metropolis municipal sign item models with ResourcePackManager from "
                        + PLUGIN_RELATIVE_PATH);
            }

            if (!registered) {
                Method reload = api.getMethod("reloadResourcePack");
                reload.invoke(null);
                registered = true;
                registrationFailures = 0;
                plugin.getLogger().info("ResourcePackManager successfully merged/reloaded the Metropolis municipal sign models.");
            }
            return true;
        } catch (ReflectiveOperationException | RuntimeException failure) {
            registered = false;
            registrationFailures++;
            if (registrationFailures == 1 || registrationFailures % 30 == 0) {
                Throwable cause = failure.getCause() == null ? failure : failure.getCause();
                plugin.getLogger().warning("Municipal sign resource-pack registration/reload is not ready yet; "
                        + "will retry without suppressing physical sign posts (attempt " + registrationFailures + "): " + cause);
            }
            return false;
        }
    }

    private static synchronized void scheduleRetry(MetropolisPlugin plugin) {
        if (retryTask != null || !plugin.isEnabled()) return;
        final int[] attempts = {0};
        retryTask = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (!plugin.isEnabled() || registered) {
                retryTask.cancel();
                retryTask = null;
                return;
            }
            if (!Bukkit.getPluginManager().isPluginEnabled("ResourcePackManager")) return;
            attempts[0]++;
            if (attemptRegistration(plugin)) {
                retryTask.cancel();
                retryTask = null;
            } else if (attempts[0] >= 300) {
                plugin.getLogger().severe("Municipal sign resource-pack registration did not succeed after 5 minutes. "
                        + "Physical posts are still enabled; custom boards remain hidden until the pack can be merged.");
                retryTask.cancel();
                retryTask = null;
            }
        }, 20L, 20L);
    }

    private static void installAsset(MetropolisPlugin plugin, Path root, String relative) throws IOException {
        Path target = root.resolve(relative);
        if (Files.exists(target)) {
            if (relative.equals(BOARD_MODEL_PATH)) {
                String existing = compact(Files.readString(target, StandardCharsets.UTF_8));
                boolean knownPluginDefault = existing.equals(compact(LEGACY_ITEM_MODEL))
                        || existing.equals(compact(R41_DEFAULT_ITEM_MODEL));
                if (knownPluginDefault) copyBundled(plugin, relative, target, true);
            }
            return; // Preserve administrator-edited assets.
        }
        copyBundled(plugin, relative, target, false);
    }

    private static void removeLegacyNoteBlockOverride(MetropolisPlugin plugin, Path target) throws IOException {
        if (!Files.isRegularFile(target)) return;
        String existing = compact(Files.readString(target, StandardCharsets.UTF_8));
        if (existing.equals(compact(LEGACY_NOTE_BLOCK_BLOCKSTATE))) {
            Files.delete(target);
            plugin.getLogger().info("Removed the previous Metropolis note-block sign override.");
        } else {
            plugin.getLogger().warning("A customized note_block.json was left untouched; it is no longer used by Metropolis signs.");
        }
    }

    private static void copyBundled(MetropolisPlugin plugin, String relative, Path target, boolean replace) throws IOException {
        Files.createDirectories(target.getParent());
        try (InputStream input = plugin.getResource("street-sign-pack/" + relative)) {
            if (input == null) throw new IOException("Missing bundled resource: " + relative);
            if (replace) Files.copy(input, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            else Files.copy(input, target);
        }
    }

    private static String compact(String value) {
        return value.replaceAll("\\s+", "");
    }
}
