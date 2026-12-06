package ch.k42.metropolis.commands;

import ch.k42.metropolis.plugin.MetropolisPlugin;
import ch.k42.metropolis.plugin.PluginConfig;
import com.plotsquared.core.PlotSquared;
import com.plotsquared.core.database.DBFunc;
import com.plotsquared.core.plot.Plot;
import com.plotsquared.core.plot.PlotArea;
import com.plotsquared.core.plot.PlotId;
import com.sk89q.worldedit.EditSession;
import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.WorldEditException;
import com.sk89q.worldedit.event.extent.EditSessionEvent;
import com.sk89q.worldedit.extent.AbstractDelegateExtent;
import com.sk89q.worldedit.extension.platform.Actor;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.util.eventbus.Subscribe;
import com.sk89q.worldedit.world.block.BlockStateHolder;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerQuitEvent;

/**
 * Non-operators must opt into PlotWorld editing and still pass PlotSquared's
 * owner/member/trusted check. Operators bypass plot ownership and edit mode,
 * but explicit one-chunk concrete separators remain protected until enabled.
 */
public final class PlotWorldEditProtection implements Listener {
    private static final String ROAD_DESTRUCTIBLE_KEY = "plotworld.road-destructible";
    private final MetropolisPlugin plugin;
    private final Set<UUID> editingPlayers = ConcurrentHashMap.newKeySet();
    private volatile boolean roadDestructible;
    private volatile PlotworldTerrainMask topology;
    private volatile boolean topologyLoadAttempted;

    public PlotWorldEditProtection(MetropolisPlugin plugin) {
        this.plugin = plugin;
        this.roadDestructible = plugin.getConfig().getBoolean(ROAD_DESTRUCTIBLE_KEY, false);
        if (!plugin.getConfig().contains(ROAD_DESTRUCTIBLE_KEY)) {
            plugin.getConfig().set(ROAD_DESTRUCTIBLE_KEY, false);
            plugin.saveConfig();
        }
        Bukkit.getPluginManager().registerEvents(this, plugin);
        WorldEdit.getInstance().getEventBus().register(this);
        plugin.getLogger().info("[PLOTWORLD-EDIT] Non-operators require edit mode and PlotSquared owner/member/trusted access; one-chunk concrete separators are protected by default.");
    }

    public boolean isEditingEnabled(Player player) {
        return player != null && editingPlayers.contains(player.getUniqueId());
    }

    public void setEditingEnabled(Player player, boolean enabled) {
        if (player == null) return;
        if (enabled) editingPlayers.add(player.getUniqueId());
        else editingPlayers.remove(player.getUniqueId());
    }

    public boolean isRoadDestructible() {
        return roadDestructible;
    }

    public void setRoadDestructible(boolean enabled) {
        roadDestructible = enabled;
        plugin.getConfig().set(ROAD_DESTRUCTIBLE_KEY, enabled);
        plugin.saveConfig();
    }

    /** PlotSquared's isAdded includes the owner, members and trusted players. */
    public boolean canEditPlot(Player player, Plot plot) {
        if (player == null || plot == null) return false;
        if (player.isOp()) return true;
        if (!isEditingEnabled(player)) return false;
        Plot base = plot.getBasePlot(false);
        if (base == null) base = plot;
        UUID owner = base.getOwner();
        return PlotWorldEditRules.mayEditPlot(false, true,
                base.isAdded(player.getUniqueId()),
                base.isDenied(player.getUniqueId()),
                DBFunc.SERVER.equals(owner));
    }

    private boolean canEditBlock(Player player, Block block) {
        return player != null && block != null
                && canEditPosition(player, block.getWorld(), block.getX(), block.getZ());
    }

    private boolean canEditPosition(Player player, World world, int x, int z) {
        if (player == null || world == null) return false;
        if (!CommandMetro.PLOTWORLD_NAME.equals(world.getName())) return true;
        PlotArea area;
        try {
            area = PlotSquared.get().getPlotAreaManager()
                    .getPlotArea(CommandMetro.PLOTWORLD_NAME, PlotSquaredPlotworld.AREA_ID);
        } catch (RuntimeException unavailable) {
            return false;
        }
        if (area == null || area.getRegion() == null) return false;
        PlotworldTerrainMask currentTopology = loadTopologyIfAvailable();
        // R74 cannot safely distinguish a server-owned schematic from a
        // concrete separator without the persisted role mask. Fail closed
        // rather than letting an operator accidentally bypass an unknown road.
        if (currentTopology == null) return false;
        if (currentTopology.isSeparatorCell(Math.floorDiv(x, 16), Math.floorDiv(z, 16))) {
            return PlotWorldEditRules.mayEditRoad(player.isOp(), roadDestructible);
        }
        int floorY = PluginConfig.getBuildHeight();
        BlockVector3 sample = BlockVector3.at(x, floorY, z);
        if (!area.getRegion().contains(sample)) return player.isOp();
        PlotId id = area.getPlotManager().getPlotId(x, floorY, z);
        if (id == null) return PlotWorldEditRules.mayEditRoad(player.isOp(), roadDestructible);
        return canEditPlot(player, area.getPlotAbs(id));
    }

    private PlotworldTerrainMask loadTopologyIfAvailable() {
        PlotworldTerrainMask current = topology;
        if (current != null || topologyLoadAttempted) return current;
        synchronized (this) {
            current = topology;
            if (current != null || topologyLoadAttempted) return current;
            topologyLoadAttempted = true;
            try {
                current = PlotworldTerrainMask.load(new java.io.File(
                        plugin.getDataFolder(), PlotworldTerrainMask.FILE_NAME));
                topology = current;
                if (current == null) {
                    plugin.getLogger().severe("[PLOTWORLD-EDIT] R74 topology mask is missing; PlotWorld editing is disabled fail-closed.");
                }
            } catch (java.io.IOException failure) {
                plugin.getLogger().severe("[PLOTWORLD-EDIT] Could not load the R74 topology mask; PlotWorld editing is disabled fail-closed: "
                        + failure.getMessage());
            }
            return topology;
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onBlockBreak(BlockBreakEvent event) {
        if (!canEditBlock(event.getPlayer(), event.getBlock())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onBlockPlace(BlockPlaceEvent event) {
        if (!canEditBlock(event.getPlayer(), event.getBlockPlaced())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onBucketEmpty(PlayerBucketEmptyEvent event) {
        Block target = event.getBlockClicked().getRelative(event.getBlockFace());
        if (!canEditBlock(event.getPlayer(), target)) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onBucketFill(PlayerBucketFillEvent event) {
        if (!canEditBlock(event.getPlayer(), event.getBlockClicked())) event.setCancelled(true);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        editingPlayers.remove(event.getPlayer().getUniqueId());
    }

    /** Intercept both rawSetBlock and normal setBlock WorldEdit paths. */
    @Subscribe
    public void onEditSession(EditSessionEvent event) {
        if (event.getWorld() == null
                || !CommandMetro.PLOTWORLD_NAME.equals(event.getWorld().getName())
                || (event.getStage() != EditSession.Stage.BEFORE_CHANGE
                    && event.getStage() != EditSession.Stage.BEFORE_HISTORY)) return;
        Actor actor = event.getActor();
        if (actor == null || !actor.isPlayer()) return; // plugin/console generation is not a player edit
        Player player = Bukkit.getPlayer(actor.getUniqueId());
        World world = Bukkit.getWorld(event.getWorld().getName());
        if (player == null || world == null) return;
        event.setExtent(new PlotWorldGuardExtent(event.getExtent(), world, player, this));
    }

    private static final class PlotWorldGuardExtent extends AbstractDelegateExtent {
        private final World world;
        private final Player player;
        private final PlotWorldEditProtection protection;
        private final Map<Long, Boolean> chunkPermission = new ConcurrentHashMap<>();

        private PlotWorldGuardExtent(com.sk89q.worldedit.extent.Extent extent,
                                     World world, Player player,
                                     PlotWorldEditProtection protection) {
            super(extent);
            this.world = world;
            this.player = player;
            this.protection = protection;
        }

        @Override
        public <T extends BlockStateHolder<T>> boolean setBlock(BlockVector3 location, T block)
                throws WorldEditException {
            int chunkX = Math.floorDiv(location.x(), 16);
            int chunkZ = Math.floorDiv(location.z(), 16);
            long key = ((long) chunkX << 32) | (chunkZ & 0xffffffffL);
            boolean permitted = chunkPermission.computeIfAbsent(key, ignored ->
                    protection.canEditPosition(player, world, (chunkX << 4) + 8, (chunkZ << 4) + 8));
            if (!permitted) return false;
            return super.setBlock(location, block);
        }
    }
}
