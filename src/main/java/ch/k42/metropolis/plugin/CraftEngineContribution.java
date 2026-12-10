package ch.k42.metropolis.plugin;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

/**
 * Installs Metropolis-owned CraftEngine pack configuration without touching
 * any other CraftEngine pack, and asks CraftEngine to rebuild its merged pack.
 */
public final class CraftEngineContribution {
    private static final String CRAFT_ENGINE_PLUGIN = "CraftEngine";
    private static final String PACK_ROOT = "craftengine/metropolis_signs/";

    private static final List<String> PACK_FILES = List.of(
            "pack.yml",
            "configuration/blocks/municipal_signs.yml",
            "configuration/templates/municipal_sign_loot.yml",
            "resourcepack/assets/metropolis/models/item/road_sign.json",
            "resourcepack/assets/metropolis/models/item/highway_sign.json",
            "resourcepack/assets/metropolis/models/item/stop_sign.json",
            "resourcepack/assets/metropolis/textures/block/stop_sign_iron_bars.png",
            "resourcepack/assets/metropolis/textures/block/stop_sign_red_concrete_powder.png"
    );

    private CraftEngineContribution() {
    }

    public static void install(MetropolisPlugin plugin) {
        Plugin craftEngine = Bukkit.getPluginManager().getPlugin(CRAFT_ENGINE_PLUGIN);
        if (craftEngine == null || !craftEngine.isEnabled()) {
            plugin.getLogger().severe("CraftEngine is required for Metropolis municipal signs but was not found/enabled.");
            return;
        }

        Path targetRoot = craftEngine.getDataFolder().toPath().resolve("resources").resolve("metropolis_signs");
        try {
            Files.createDirectories(targetRoot);
            for (String relative : PACK_FILES) {
                copyPackFile(plugin, relative, targetRoot.resolve(relative));
            }
        } catch (IOException | IllegalStateException failure) {
            plugin.getLogger().severe("Could not install the Metropolis CraftEngine sign pack: " + failure.getMessage());
            return;
        }

        // The next tick ensures MunicipalSignPlacer has registered its
        // CraftEngineReloadEvent listener before this reload can complete.
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!plugin.isEnabled() || !craftEngine.isEnabled()) return;
            boolean dispatched = Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "ce reload all");
            if (dispatched) {
                plugin.getLogger().info("Installed CraftEngine pack 'metropolis_signs' (including resourcepack/assets); requested /ce reload all.");
            } else {
                plugin.getLogger().severe("CraftEngine pack files were installed, but /ce reload all could not be dispatched. Run it from console.");
            }
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (!plugin.isEnabled()) return;
                var signs = plugin.getMunicipalSignPlacer();
                if (signs == null || !signs.isReady()) {
                    plugin.getLogger().severe("[MUNICIPAL-SIGNS] CraftEngine sign definitions are still unavailable after the automatic reload: "
                            + (signs == null ? "sign placer was not initialized" : signs.readinessDiagnostic())
                            + ". The CraftEngine reload log must be checked for the registration error.");
                }
            }, 100L);
        }, 1L);
    }

    private static void copyPackFile(MetropolisPlugin plugin, String relative, Path destination) throws IOException {
        Files.createDirectories(destination.getParent());
        // Embedded files keep the repository's historical assets/ source path,
        // while CraftEngine's on-disk pack requires resourcepack/assets/.
        String sourceRelative = relative.startsWith("resourcepack/")
                ? relative.substring("resourcepack/".length()) : relative;
        String resourcePath = PACK_ROOT + sourceRelative;
        try (InputStream input = plugin.getResource(resourcePath)) {
            if (input == null) {
                throw new IllegalStateException("Missing embedded resource " + resourcePath);
            }
            Files.copy(input, destination, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
