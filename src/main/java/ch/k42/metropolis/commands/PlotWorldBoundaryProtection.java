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
 * PlotSquared remains the sole land-claim system and protects plots and
 * server-reserved concrete separator cells within its registered PARTIAL area.
 * This listener adds only the outer-world boundary rule: ordinary players cannot break
 * or place blocks in the PlotWorld beyond that finite PlotSquared region.
 * It does not replace, duplicate, or override PlotSquared claim checks.
 */
public final class PlotWorldBoundaryProtection implements Listener {
    private final Plugin plugin;

    public PlotWorldBoundaryProtection(Plugin plugin) {
        this.plugin = plugin;
        Bukkit.getPluginManager().registerEvents(this, plugin);
        plugin.getLogger().info("[PLOTWORLD-PROTECTION] PlotSquared owns plots/separators; Metropolis guards the finite grid boundary.");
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
        // PlotSquared expands PARTIAL area bounds by one block on all faces.
        // R74's real grid begins at block 0 and ends at width/depth*16-1.
        int x = block.getX();
        int z = block.getZ();
        return x < min.x() + 1 || x > max.x() - 1
                || z < min.z() + 1 || z > max.z() - 1;
    }
}
