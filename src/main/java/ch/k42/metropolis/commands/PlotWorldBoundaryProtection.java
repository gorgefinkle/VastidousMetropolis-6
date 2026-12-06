package ch.k42.metropolis.commands;

import com.plotsquared.core.PlotSquared;
import com.plotsquared.core.plot.PlotArea;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.regions.CuboidRegion;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.plugin.Plugin;

/**
 * Small fail-closed boundary guard for the finite Metropolis PlotWorld.
 *
 * PlotSquared remains the sole land-claim system and protects plots, roads,
 * and unowned cells within its registered PARTIAL area. This listener adds
 * only the missing outer-world boundary rule: ordinary players cannot break
 * or place blocks in the PlotWorld beyond that finite PlotSquared region.
 * It does not replace, duplicate, or override PlotSquared claim checks.
 */
public final class PlotWorldBoundaryProtection implements Listener {
    private final Plugin plugin;

    public PlotWorldBoundaryProtection(Plugin plugin) {
        this.plugin = plugin;
        Bukkit.getPluginManager().registerEvents(this, plugin);
        plugin.getLogger().info("[PLOTWORLD-PROTECTION] PlotSquared owns plots/roads; Metropolis guards the outside area boundary.");
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        if (isOutsidePlotArea(event.getBlock(), event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        if (isOutsidePlotArea(event.getBlockPlaced(), event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    private boolean isOutsidePlotArea(Block block, Player player) {
        World world = block.getWorld();
        if (!CommandMetro.PLOTWORLD_NAME.equals(world.getName())) return false;
        if (player.hasPermission("metropolis.plotworld.boundary.bypass")) return false;

        PlotArea area;
        try {
            area = PlotSquared.get().getPlotAreaManager()
                    .getPlotArea(CommandMetro.PLOTWORLD_NAME, PlotSquaredPlotworld.AREA_ID);
        } catch (RuntimeException unavailable) {
            area = null;
        }

        // Fail closed if PlotSquared has not registered the finite area yet.
        // This protects a loaded PlotWorld rather than leaving an unguarded gap.
        if (area == null) return true;
        CuboidRegion region = area.getRegion();
        if (region == null) return true;

        BlockVector3 min = region.getMinimumPoint();
        BlockVector3 max = region.getMaximumPoint();
        int x = block.getX();
        int z = block.getZ();
        return x < min.x() || x > max.x() || z < min.z() || z > max.z();
    }
}
