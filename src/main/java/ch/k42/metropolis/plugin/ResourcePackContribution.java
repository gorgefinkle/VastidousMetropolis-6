package ch.k42.metropolis.plugin;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.bukkit.Bukkit;

/** Installs the municipal sign-board model and registers it with ResourcePackManager when present. */
public final class ResourcePackContribution {
    private static final String PLUGIN_RELATIVE_PATH = "Metropolis/street-sign-pack";
    private static final List<String> ASSETS = List.of(
            "pack.mcmeta",
            "assets/metropolis/items/street_sign_board.json",
            "assets/metropolis/models/item/street_sign_board.json",
            "assets/minecraft/blockstates/note_block.json",
            "assets/metropolis/models/block/street_sign_board.json");

    private static volatile boolean registered;

    private ResourcePackContribution() { }

    public static boolean isRegistered() { return registered; }

    public static void install(MetropolisPlugin plugin) {
        Path root = plugin.getDataFolder().toPath().resolve("street-sign-pack");
        try {
            // Remove the obsolete custom-pole item/model from installations upgraded from
            // the earlier proxy design. The post is now exclusively smooth stone + iron chain.
            Files.deleteIfExists(root.resolve("assets/metropolis/items/street_sign_pole.json"));
            Files.deleteIfExists(root.resolve("assets/metropolis/models/item/street_sign_pole.json"));
            for (String relative : ASSETS) {
                Path target = root.resolve(relative);
                if (Files.exists(target)) continue; // preserve administrator-edited model assets
                Files.createDirectories(target.getParent());
                try (InputStream input = plugin.getResource("street-sign-pack/" + relative)) {
                    if (input == null) throw new IOException("Missing bundled resource: " + relative);
                    Files.copy(input, target);
                }
            }
        } catch (IOException failure) {
            plugin.getLogger().severe("Could not install municipal street-sign resource-pack assets: " + failure.getMessage());
            return;
        }

        if (!Bukkit.getPluginManager().isPluginEnabled("ResourcePackManager")) {
            plugin.getLogger().warning("ResourcePackManager is not enabled; custom municipal sign boards cannot be placed until the sign resource pack is registered.");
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

            // Metropolis soft-depends on ResourcePackManager, so it normally
            // enables after the manager's first merge. Registration records
            // this contribution but does not rebuild or distribute the pack.
            // Reload once now so the note-block model is present before signs
            // are populated and players join.
            try {
                Method reload = api.getMethod("reloadResourcePack");
                reload.invoke(null);
                plugin.getLogger().info("Registered and reloaded Metropolis municipal sign models with ResourcePackManager from "
                        + PLUGIN_RELATIVE_PATH);
            } catch (NoSuchMethodException | ReflectiveOperationException | RuntimeException reloadFailure) {
                plugin.getLogger().warning("Municipal sign pack was registered, but ResourcePackManager could not reload the merged pack automatically; "
                        + "run /rspm reload before generating signs: " + reloadFailure.getMessage());
            }
        } catch (ReflectiveOperationException | RuntimeException failure) {
            registered = false;
            plugin.getLogger().warning("ResourcePackManager is present but its local-pack API could not be called; custom municipal sign boards are disabled: "
                    + failure.getMessage());
        }
    }
}
