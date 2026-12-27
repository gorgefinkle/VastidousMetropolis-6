package ch.k42.metropolis.plugin;

import ch.k42.metropolis.commands.CommandMetropolisLandmark;
import ch.k42.metropolis.commands.CommandMetropolisSign;
import ch.k42.metropolis.commands.CommandMetropolisBiome;
import ch.k42.metropolis.commands.CommandMetropolisFreder;
import ch.k42.metropolis.commands.CommandMetropolisGrot;
import ch.k42.metropolis.commands.CommandMetropolisMaria;
import ch.k42.metropolis.grid.urbanGrid.farm.FarmPainter;
import ch.k42.metropolis.generator.ChunkyMemoryValve;
import ch.k42.metropolis.generator.LodCompletionSync;
import ch.k42.metropolis.generator.MetropolisGenerator;
import ch.k42.metropolis.generator.PopulationFailureLog;
import ch.k42.metropolis.generator.PlacementWorkQueue;
import ch.k42.metropolis.generator.populators.PopulatorConfig;
import ch.k42.metropolis.grid.common.Factory;
import ch.k42.metropolis.grid.urbanGrid.clipboard.DeferredSchematicMetadata;
import ch.k42.metropolis.grid.urbanGrid.parcel.PlacedParcels;
import ch.k42.metropolis.grid.urbanGrid.parcel.SchematicOverflowDrain;
import ch.k42.metropolis.grid.urbanGrid.parcel.MetropolisBuildFlagExporter;
import ch.k42.metropolis.grid.urbanGrid.UrbanGrid;
import ch.k42.metropolis.grid.urbanGrid.signs.MunicipalSignPlacer;
import org.bukkit.Chunk;
import ch.k42.metropolis.grid.urbanGrid.provider.BranchGrowthDrain;
import ch.k42.metropolis.grid.urbanGrid.enums.ContextType;
import ch.k42.metropolis.grid.urbanGrid.clipboard.ClipboardProvider;
import ch.k42.metropolis.grid.urbanGrid.clipboard.ClipboardProviderDB;
import ch.k42.metropolis.grid.urbanGrid.context.ContextConfig;
import ch.k42.metropolis.minions.Minions;
import ch.k42.metropolis.minions.Nimmersatt;
import ch.k42.metropolis.minions.StrictMaterialAdapter;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.File;
import java.io.FileNotFoundException;
import java.nio.file.Files;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.WorldLoadEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.plugin.java.JavaPlugin;

public class MetropolisPlugin extends JavaPlugin {
   // R30ea field: registered at enable, flushed periodically and at shutdown.
   private CityNameExporter cityNameExporter;
   private MetropolisBuildFlagExporter buildFlagExporter;
   private MunicipalSignPlacer municipalSignPlacer;
   private PopulatorConfig populatorConfig = new PopulatorConfig();
   private ContextConfig contextConfig = new ContextConfig();
   private ClipboardProvider clipboardProvider;
   private ch.k42.metropolis.commands.PlotWorldEditProtection plotWorldEditProtection;

   private final List<MetropolisGenerator> generators = new CopyOnWriteArrayList<>();
   private final java.util.concurrent.ConcurrentMap<String, Long> placementRecoveryWarnings = new java.util.concurrent.ConcurrentHashMap<>();

   public void recordCityChunk(World world, int x, int z, ContextType type) {
      if (this.cityNameExporter != null) this.cityNameExporter.record(world, x, z, type);
   }

   public MunicipalSignPlacer getMunicipalSignPlacer() {
      return this.municipalSignPlacer;
   }

   public ClipboardProvider getClipboardProvider() {
      return this.clipboardProvider;
   }

   public MetropolisBuildFlagExporter getBuildFlagExporter() {
      return this.buildFlagExporter;
   }

   public MetropolisGenerator generatorForWorld(World world) {
      for (MetropolisGenerator generator : this.generators) {
         if (generator.getWorld() == world) return generator;
      }
      return null;
   }

   public ChunkGenerator getDefaultWorldGenerator(String worldName, String id) {
      // Only the exact, current PlotWorld name may use the R59 selective
      // substrate mask. The old R52/R55 names are quarantined from the normal
      // Metropolis city generator and retain their legacy full-substrate
      // behavior, so a stale PlotSquared world can never start generating a
      // city or consume a mask belonging to a different layout.
      if (ch.k42.metropolis.commands.CommandMetro.PLOTWORLD_NAME.equals(worldName)) {
         // Compatibility hook: LOSTLootz's metropolisOnly gate identifies city worlds by
         // the runtime generator class name. Keep PlotWorld's runtime type outside
         // the metropolis namespace so its vehicle module cannot mistake this world
         // for a generated city.
         return new ch.k42.plotworld.PlotworldChunkGenerator(this);
      }
      if ("plotworld".equalsIgnoreCase(worldName)
              || "plotworld-r55".equalsIgnoreCase(worldName)) {
         return new ch.k42.plotworld.PlotworldChunkGenerator(this, false);
      }
      MetropolisGenerator generator = new MetropolisGenerator(this, worldName, this.clipboardProvider);
      this.generators.add(generator);
      return generator;
   }

   public void onDisable() {
      // PlotSquared persists PARTIAL-area definitions in worlds.yml. Retire
      // only Metropolis-owned area entries before PlotSquared itself disables;
      // keep the registered area and all world/block data untouched while the
      // current server session is running.
      ch.k42.metropolis.commands.PlotSquaredPlotworld.removeMetropolisAutoloadConfigurations(this);
      CommandMetropolisLandmark.saveOnShutdown(this);
      BranchGrowthDrain.shutdownNow();
      SchematicOverflowDrain.shutdownNow();
      DeferredSchematicMetadata.shutdownNow();
      for (MetropolisGenerator generator : this.generators) {
         generator.saveDeferredQueue();
      }
      // Once durable population has been saved, release tile objects and all
      // plugin-session static plan/cache roots. The canonical shared domain
      // graph is retained during a live session, never evicted mid-generation.
      for (MetropolisGenerator generator : this.generators) {
         if (generator.getGridProvider() != null) {
            generator.getGridProvider().clearCachedGrids();
         }
      }
      WorldCacheLifecycle.shutdownNow(this);
      this.generators.clear();
      if (this.cityNameExporter != null) this.cityNameExporter.flush();
      if (this.buildFlagExporter != null) this.buildFlagExporter.close();
      super.onDisable();
   }

   private void loadJsonConfigs() {
      // Fresh Paper installations do not guarantee the plugin data directory
      // exists before onEnable(). Create it before writing either JSON file.
      File dataFolder = this.getDataFolder();
      if (!dataFolder.isDirectory() && !dataFolder.mkdirs() && !dataFolder.isDirectory()) {
         this.getLogger().severe("Cannot create plugin data folder: " + dataFolder.getAbsolutePath());
         return;
      }
      File contextsConfig = new File(this.getDataFolder().getPath() + "/contexts.json");
      File populatorsConfig = new File(this.getDataFolder().getPath() + "/populators.json");
      // Strict about materials (the ore list in populators.json): a bad name
      // is an error, never a silent null.
      Gson gson = new GsonBuilder().setPrettyPrinting().registerTypeAdapter(Material.class, new StrictMaterialAdapter()).create();

      try {
         if (!populatorsConfig.exists()) {
            String file = gson.toJson(this.populatorConfig);
            Files.write(populatorsConfig.toPath(), file.getBytes());
         } else {
            String json = new String(Files.readAllBytes(populatorsConfig.toPath()));
            json = Nimmersatt.friss(json);
            this.populatorConfig = gson.fromJson(json, PopulatorConfig.class);
         }

         if (!contextsConfig.exists()) {
            String file = gson.toJson(this.contextConfig);
            Files.write(contextsConfig.toPath(), file.getBytes());
         } else {
            String json = new String(Files.readAllBytes(contextsConfig.toPath()));
            json = Nimmersatt.friss(json);
            this.contextConfig = gson.fromJson(json, ContextConfig.class);
         }
      } catch (Exception e) {
         this.getLogger().severe("Could not read populators.json / contexts.json -- using the built-in defaults instead. " + e.getMessage());
      }
   }

   private void loadPluginConfig() {
      this.saveDefaultConfig();
      FileConfiguration configFile = this.getConfig();
      PluginConfig.loadFromFile(configFile);
      // Persist R118 config migrations, including the wider creek-origin
      // highway clearance, while preserving deliberate operator values.
      this.saveConfig();
   }

   private void loadClipboards() {
      try {
         this.clipboardProvider = Factory.getDefaultClipboardProvider();
         if (this.clipboardProvider == null) {
            System.out.println();
         }

         this.clipboardProvider.loadClips(this);
      } catch (ClipboardProviderDB.PluginNotFoundException e) {
         this.getLogger().throwing(this.getClass().getName(), "Failed to load clipboard provider: " + e.getMessage(), e);
         e.printStackTrace();
      } catch (FileNotFoundException e) {
         this.getLogger().throwing(this.getClass().getName(), "Failed to load clipboards: " + e.getMessage(), e);
         e.printStackTrace();
      }
   }

   public void onEnable() {
      LodCompletionSync.install(this);
      SchematicOverflowDrain.resume();
      this.loadJsonConfigs();
      this.loadPluginConfig();
      PopulationFailureLog.initialize(this);
      // Migrate persisted Metro PlotSquared areas from R52/R55/R57/R58. The
      // migration removes only Metro's worlds.yml autoload entries, never
      // world folders, chunks, or unrelated PlotSquared areas.
      ch.k42.metropolis.commands.PlotSquaredPlotworld.removeMetropolisAutoloadConfigurations(this);
      ch.k42.metropolis.commands.PlotSquaredPlotworld.warnAboutPlotWorldNameCollision(this);
      CraftEngineContribution.install(this);
      this.municipalSignPlacer = new MunicipalSignPlacer(this);
      new ch.k42.metropolis.commands.PlotWorldBoundaryProtection(this);
      this.plotWorldEditProtection = new ch.k42.metropolis.commands.PlotWorldEditProtection(this);
      this.cityNameExporter = new CityNameExporter(this.getLogger());
      this.buildFlagExporter = new MetropolisBuildFlagExporter(this.getDataFolder().toPath(), this.getLogger());
      this.getServer().getScheduler().runTaskTimer(this, () -> this.cityNameExporter.flush(), 200L, 200L);
      Minions.initBranchNodeLog(this.getDataFolder());
      this.loadClipboards();
      DeferredSchematicMetadata.resume(this);

      // Match R30ea's world-load resume hook for previously persisted schematics.
      this.getServer().getPluginManager().registerEvents(new Listener() {
         @EventHandler(priority = org.bukkit.event.EventPriority.MONITOR)
         public void onWorldLoad(WorldLoadEvent event) {
            // PlotSquared installs its PARTIAL-area augmenter during world load.
            // R64's own ChunkData generator already emits the complete merged
            // topology, so remove the expensive clear-and-repaint populator
            // before the first generated chunk can be populated.
            if (ch.k42.metropolis.commands.CommandMetro.PLOTWORLD_NAME.equals(event.getWorld().getName())) {
               ch.k42.metropolis.commands.PlotSquaredPlotworld.disableAugmentedGenerator(event.getWorld());
            }
            DeferredSchematicMetadata.resume(MetropolisPlugin.this);
            for (MetropolisGenerator generator : generators) {
               if (generator.getWorld() == event.getWorld()) generator.resumeDeferredQueue();
            }
         }
      }, this);

      // Match R30ea's chunk callbacks; only the generator for the same World receives a job.
      this.getServer().getPluginManager().registerEvents(new Listener() {
         @EventHandler public void onChunkLoad(ChunkLoadEvent event) {
            for (MetropolisGenerator generator : generators) {
               if (generator.getWorld() != event.getWorld()) continue;
               int x = event.getChunk().getX(), z = event.getChunk().getZ();
               PlacedParcels.of(generator).onChunkLoaded(x, z, generator);
               FarmPainter.reconnectFarmSeams(event.getChunk());
               break;
            }
         }

         // Bulk pre-generation must yield before a player can force a blocking
         // synchronous chunk load by moving into the ungenerated frontier.
         @EventHandler(priority = org.bukkit.event.EventPriority.MONITOR)
         public void onPlayerJoin(PlayerJoinEvent event) {
            ChunkyMemoryValve.tick();
         }

         @EventHandler(priority = org.bukkit.event.EventPriority.MONITOR)
         public void onPlayerChangedWorld(PlayerChangedWorldEvent event) {
            ChunkyMemoryValve.tick();
         }

         @EventHandler(priority = org.bukkit.event.EventPriority.MONITOR)
         public void onPlayerQuit(PlayerQuitEvent event) {
            getServer().getScheduler().runTaskLater(MetropolisPlugin.this, ChunkyMemoryValve::tick, 1L);
         }
      }, this);
      this.registerCommands();
      ChunkyMemoryValve.startFromPluginEnable();
      for (MetropolisGenerator generator : generators) generator.resumeDeferredQueue();

      // Independent watchdog: re-request both services every second. Drain
      // scheduling is idempotent per world, so this does not create duplicate
      // flush tasks; it only recovers from a rejected/lost scheduler submission.
      this.getServer().getScheduler().runTaskTimer(this, () -> {
         ChunkyMemoryValve.startFromPluginEnable();
         PlacementWorkQueue.ensureTickers(this);
         if (municipalSignPlacer != null) municipalSignPlacer.resumePendingPlacementWork();
         for (MetropolisGenerator generator : generators) {
            // Generators are registered before Paper assigns their World.
            // Never call a per-world queue adapter until that lifecycle step
            // has completed; one uninitialized world must not abort recovery
            // for every other world.
            World world = generator.getWorld();
            if (world == null) continue;
            try {
               generator.resumeDeferredQueue();
               PlacedParcels.of(generator).resumePendingPlacementWork(generator);
            } catch (RuntimeException failure) {
               long now = System.currentTimeMillis();
               Long previous = placementRecoveryWarnings.get(world.getName());
               if (previous == null || now - previous >= 60_000L) {
                  placementRecoveryWarnings.put(world.getName(), now);
                  getLogger().warning("Placement recovery failed for world " + world.getName()
                          + "; pending jobs remain registered for retry: " + failure);
               }
            }
         }
      }, 20L, 20L);
   }

   private void registerCommands() {
      PluginCommand cmd = this.getCommand("landmark");
      CommandMetropolisLandmark landmark = new CommandMetropolisLandmark(this);
      if (cmd != null) {
         cmd.setExecutor(landmark);
         cmd.setTabCompleter(landmark);
      }
      cmd = this.getCommand("metropolis");
      cmd.setExecutor(new CommandMetropolisMaria(this));
      cmd = this.getCommand("freder");
      cmd.setExecutor(new CommandMetropolisFreder(this));
      cmd = this.getCommand("grot");
      cmd.setExecutor(new CommandMetropolisGrot(this));
      cmd = this.getCommand("repopulate");
      cmd.setExecutor(new ch.k42.metropolis.commands.CommandMetropolisRepopulate(this));
      cmd = this.getCommand("creek");
      if (cmd != null) cmd.setExecutor(new ch.k42.metropolis.commands.CommandMetropolisCreek(this));
      cmd = this.getCommand("massif");
      if (cmd != null) {
         ch.k42.metropolis.commands.CommandMetropolisMassif massif = new ch.k42.metropolis.commands.CommandMetropolisMassif(this);
         cmd.setExecutor(massif);
         cmd.setTabCompleter(massif);
      }
      cmd = this.getCommand("windfarm");
      if (cmd != null) cmd.setExecutor(new ch.k42.metropolis.commands.CommandMetropolisWindFarm());
      cmd = this.getCommand("metrobiome");
      if (cmd != null) {
         CommandMetropolisBiome biome = new CommandMetropolisBiome(this);
         cmd.setExecutor(biome);
         cmd.setTabCompleter(biome);
      }
      cmd = this.getCommand("citynames");
      if (cmd != null) cmd.setExecutor((sender, command, label, args) -> {
         if (args.length < 1 || args.length > 2 || !"export".equalsIgnoreCase(args[0])) {
            sender.sendMessage("Usage: /citynames export [world]");
            return true;
         }
         World world = args.length == 2 ? getServer().getWorld(args[1])
               : (sender instanceof Player p ? p.getWorld() : null);
         if (world == null) {
            sender.sendMessage("Specify a loaded world: /citynames export <world>");
            return true;
         }
         if (cityNameExporter == null) {
            sender.sendMessage("City export module is unavailable.");
            return true;
         }
         cityNameExporter.exportExisting(this, world, sender);
         return true;
      });
      cmd = this.getCommand("metrosign");
      if (cmd != null) {
         CommandMetropolisSign sign = new CommandMetropolisSign(this);
         cmd.setExecutor(sign);
         cmd.setTabCompleter(sign);
      }
      cmd = this.getCommand("metro");
      if (cmd != null) cmd.setExecutor(new ch.k42.metropolis.commands.CommandMetro(this));
      cmd = this.getCommand("metroplot");
      if (cmd != null) {
         ch.k42.metropolis.commands.CommandMetroPlot metroPlot =
               new ch.k42.metropolis.commands.CommandMetroPlot(this, this.plotWorldEditProtection);
         cmd.setExecutor(metroPlot);
         cmd.setTabCompleter(metroPlot);
      }
      cmd = this.getCommand("port");
      if (cmd != null) {
         ch.k42.metropolis.commands.CommandMetropolisPort port = new ch.k42.metropolis.commands.CommandMetropolisPort(this);
         cmd.setExecutor(port);
         cmd.setTabCompleter(port);
      }
   }

   public PopulatorConfig getPopulatorConfig() {
      return this.populatorConfig;
   }

   public ContextConfig getContextConfig() {
      return this.contextConfig;
   }
}