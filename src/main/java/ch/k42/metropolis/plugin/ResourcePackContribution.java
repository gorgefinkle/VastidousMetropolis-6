package ch.k42.metropolis.plugin;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.bukkit.Bukkit;

/** Installs Metropolis-owned models and registers their folder with ResourcePackManager when present. */
public final class ResourcePackContribution {
    private static final String PLUGIN_RELATIVE_PATH = "Metropolis/street-sign-pack";
    private static final List<String> ASSETS = List.of(
            "pack.mcmeta",
            "assets/metropolis/items/street_sign_board.json",
            "assets/metropolis/items/street_sign_pole.json",
            "assets/metropolis/models/item/street_sign_board.json",
            "assets/metropolis/models/item/street_sign_pole.json");

    private static volatile boolean registered;

    private ResourcePackContribution() { }

    public static boolean isRegistered() { return registered; }

    public static void install(MetropolisPlugin plugin) {
        Path root = plugin.getDataFolder().toPath().resolve("street-sign-pack");
        try {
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
            plugin.getLogger().warning("ResourcePackManager is not enabled; municipal signs will use the vanilla display fallback.");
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
            plugin.getLogger().info("Registered Metropolis municipal sign models with ResourcePackManager from " + PLUGIN_RELATIVE_PATH);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            registered = false;
            plugin.getLogger().warning("ResourcePackManager is present but its local-pack API could not be called; municipal signs will use the vanilla display fallback: "
                    + failure.getMessage());
        }
    }
}
