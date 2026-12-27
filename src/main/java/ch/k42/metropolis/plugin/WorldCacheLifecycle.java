package ch.k42.metropolis.plugin;

import ch.k42.metropolis.generator.ChunkyMemoryValve;
import ch.k42.metropolis.generator.DeferredFailureBackoff;
import ch.k42.metropolis.generator.LodCompletionSync;
import ch.k42.metropolis.generator.PlacementWorkQueue;
import ch.k42.metropolis.generator.PopulationFailureLog;
import ch.k42.metropolis.grid.urbanGrid.UrbanGrid;
import ch.k42.metropolis.grid.urbanGrid.clipboard.FileClipboard;
import ch.k42.metropolis.grid.urbanGrid.districts.BlockPlans;
import ch.k42.metropolis.grid.urbanGrid.farm.FarmCacheLifecycle;
import ch.k42.metropolis.grid.urbanGrid.forest.BiomeEcology;
import ch.k42.metropolis.grid.urbanGrid.forest.WildDecor;
import ch.k42.metropolis.grid.urbanGrid.wild.WildernessFeatures;
import ch.k42.metropolis.grid.urbanGrid.layout.WaterFields;
import ch.k42.metropolis.grid.urbanGrid.layout.WorldLayouts;
import ch.k42.metropolis.grid.urbanGrid.layout.CityLayouts;
import ch.k42.metropolis.grid.urbanGrid.highway.HighwayNetworks;
import ch.k42.metropolis.grid.urbanGrid.parcel.PlacedParcels;
import ch.k42.metropolis.grid.urbanGrid.signs.CityStreetRouteIndex;

/**
 * Releases static, seed-wide and per-world memory roots owned by Metropolis.
 *
 * This runs only after each generator has persisted its deferred-population
 * ledger. It deliberately does not evict WorldLayout domains while a world is
 * active: those domains are the canonical shared ownership graph for adjacent
 * tiles. Their lifetime is the plugin/world-plan session, not a tile lookup.
 */
public final class WorldCacheLifecycle {
    private WorldCacheLifecycle() { }

    public static void shutdownNow(MetropolisPlugin plugin) {
        if (plugin == null) return;

        // Stop schedulers before removing their coordinate payload indexes.
        PlacementWorkQueue.shutdownNow(plugin);
        PlacedParcels.shutdownNow(plugin);

        // Pending LOD notifications contain World references; controller and
        // retry counters contain world-name keys from this plugin session.
        LodCompletionSync.shutdownNow(plugin);
        ChunkyMemoryValve.shutdownNow();
        DeferredFailureBackoff.clearAll();
        PopulationFailureLog.clearOccurrenceCounts();

        // Drop seed/config plan graphs in owner-to-dependency order. The same
        // immutable plan is shared across every tile during the live session.
        WildernessFeatures.clearAll();
        CityStreetRouteIndex.clearCache();
        BlockPlans.clearCache();
        FarmCacheLifecycle.clearAll();
        WildDecor.clearCache();
        BiomeEcology.clearCaches();
        CityLayouts.clearAll();
        WorldLayouts.clearAll();
        HighwayNetworks.clearAll();
        WaterFields.clearAll();
        UrbanGrid.clearStaticProviders();

        // Clipboard objects are JVM-wide and may include deferred source wrappers.
        FileClipboard.clearCache();
    }
}
