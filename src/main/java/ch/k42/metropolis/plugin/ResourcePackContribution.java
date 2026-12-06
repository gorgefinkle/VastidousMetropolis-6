package ch.k42.metropolis.plugin;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import org.bukkit.Bukkit;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.server.PluginEnableEvent;
import org.bukkit.plugin.Plugin;

/**
 * Retires the old global sign item/block model overrides. Municipal signage now uses
 * only vanilla BlockDisplay/TextDisplay geometry, so these assets are no longer needed.
 */
public final class ResourcePackContribution {
    private ResourcePackContribution() { }

    public static void retire(MetropolisPlugin plugin) {
        Path root = plugin.getDataFolder().toPath().resolve("street-sign-pack");
        try {
            if (Files.exists(root)) {
                Path retired = root.resolveSibling("street-sign-pack-retired");
                int suffix = 2;
                while (Files.exists(retired)) {
                    retired = root.resolveSibling("street-sign-pack-retired-" + suffix++);
                }
                Files.move(root, retired);
                plugin.getLogger().info("Retired old municipal sign pack assets to " + retired.getFileName());
            }
            // Preserve a formerly registered source path as an empty directory so a
            // ResourcePackManager source persisted by an earlier version now contributes nothing.
            Files.createDirectories(root);
        } catch (IOException failure) {
            plugin.getLogger().warning("Could not retire old municipal sign pack assets: " + failure.getMessage());
        }

        Bukkit.getPluginManager().registerEvents(new Listener() {
            @EventHandler
            public void onResourcePackManagerEnable(PluginEnableEvent event) {
                if ("ResourcePackManager".equalsIgnoreCase(event.getPlugin().getName())) {
                    scheduleReload(plugin, event.getPlugin());
                }
            }
        }, plugin);

        Plugin manager = Bukkit.getPluginManager().getPlugin("ResourcePackManager");
        if (manager != null && manager.isEnabled()) scheduleReload(plugin, manager);
    }

    private static void scheduleReload(MetropolisPlugin plugin, Plugin manager) {
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!plugin.isEnabled() || !manager.isEnabled()) return;
            try {
                Class<?> api = Class.forName("com.magmaguy.resourcepackmanager.api.ResourcePackManagerAPI",
                        true, manager.getClass().getClassLoader());
                Method reload = api.getMethod("reloadResourcePack");
                reload.invoke(null);
                plugin.getLogger().info("Requested a merged resource-pack rebuild without the retired municipal sign models.");
            } catch (ReflectiveOperationException | RuntimeException failure) {
                plugin.getLogger().warning("Could not request municipal sign pack cleanup reload: " + failure.getMessage());
            }
        }, 100L);
    }
}
