package ch.k42.metropolis.plugin;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.bukkit.Bukkit;

/** Installs the hidden municipal sign item model and registers it with ResourcePackManager when present. */
public final class ResourcePackContribution {
    private static final String PLUGIN_RELATIVE_PATH = "Metropolis/street-sign-pack";
    private static final String BOARD_MODEL_PATH = "assets/metropolis/models/item/street_sign_board.json";
    private static final String LEGACY_NOTE_BLOCK_PATH = "assets/minecraft/blockstates/note_block.json";
    private static final List<String> ASSETS = List.of(
            "pack.mcmeta",
            "assets/metropolis/items/street_sign_board.json",
            BOARD_MODEL_PATH);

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

    private ResourcePackContribution() { }

    public static boolean isRegistered() { return registered; }

    public static void install(MetropolisPlugin plugin) {
        registered = false;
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

        if (!Bukkit.getPluginManager().isPluginEnabled("ResourcePackManager")) {
            plugin.getLogger().warning("ResourcePackManager is not enabled; municipal signs are withheld so players never see a fallback carrier item.");
            return;
        }

        try {
            var manager = Bukkit.getPluginManager().getPlugin("ResourcePackManager");
            if (manager == null) throw new IllegalStateException("ResourcePackManager was enabled but not found");
            Class<?> api = Class.forName("com.magmaguy.resourcepackmanager.api.ResourcePackManagerAPI",
                    true, manager.getClass().getClassLoader());
            Method register = api.getMethod("registerLocalResourcePack", String.class, String.class,
                    boolean.class, boolean.class, boolean.class, String.class);
            register.invoke(null, plugin.getName(), PLUGIN_RELATIVE_PATH, false, false, false, "metropolis signs reload");
            registered = true;

            try {
                Method reload = api.getMethod("reloadResourcePack");
                reload.invoke(null);
                plugin.getLogger().info("Registered and reloaded Metropolis municipal sign item models with ResourcePackManager from "
                        + PLUGIN_RELATIVE_PATH);
            } catch (ReflectiveOperationException | RuntimeException reloadFailure) {
                registered = false;
                plugin.getLogger().warning("Municipal sign pack was registered, but ResourcePackManager could not reload the merged pack automatically; "
                        + "municipal signs are withheld until /rspm reload succeeds: " + reloadFailure.getMessage());
            }
        } catch (ReflectiveOperationException | RuntimeException failure) {
            registered = false;
            plugin.getLogger().warning("ResourcePackManager is present but its local-pack API could not be called; municipal signs are withheld to avoid exposing their carrier item: "
                    + failure.getMessage());
        }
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
